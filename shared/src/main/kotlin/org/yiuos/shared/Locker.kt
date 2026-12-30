package org.yiuos.shared

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** A file in the locker. [note] is whatever the app wants to remember, for example where it was. */
data class Kept(val id: String, val name: String, val size: Long, val at: Long, val note: String = "")

/** Files that open only with a PIN. Each is encrypted. The key is locked with the PIN, and that again with a key that never leaves this phone, so the PIN cannot be guessed on a computer. */
class Locker(private val folder: File, private val safe: Safe, private val now: () -> Long = System::currentTimeMillis) {
    private val lock = File(folder, "lock.json"); private val list = File(folder, "list")
    private var key: ByteArray? = null
    var all by mutableStateOf(emptyList<Kept>()); private set
    var open by mutableStateOf(false); private set
    /** There is a PIN already. */
    var ready by mutableStateOf(lock.exists()); private set

    private fun random(size: Int) = ByteArray(size).also(SecureRandom()::nextBytes)
    private fun text(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
    private fun bytes(text: String): ByteArray = Base64.getDecoder().decode(text)
    private fun stretch(pin: String, salt: ByteArray) = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, 20_000, 256)).encoded
    private fun state(): JSONObject = try { JSONObject(lock.readText()) } catch (_: IOException) { JSONObject() } catch (_: JSONException) { JSONObject() }
    /** Written next to the old one first, so it is never half. */
    private fun write(file: File, bytes: ByteArray) { folder.mkdirs(); val new = File(file.path + ".new"); new.writeBytes(bytes); if (!new.renameTo(file)) throw IOException("cannot save") }

    /** The first PIN, or another one while it is open. */
    fun pin(pin: String) {
        val now = key ?: if (ready) throw IOException("it is locked") else random(32); val salt = random(16); val iv = random(12)
        val shut = Cipher.getInstance(KIND).apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(stretch(pin, salt), "AES"), GCMParameterSpec(128, iv)) }.doFinal(now)
        write(lock, JSONObject().put("salt", text(salt)).put("key", safe.close(text(iv + shut))).toString().toByteArray()); key = now; ready = true; open = true
    }

    /** How long to wait after too many wrong ones, in milliseconds. */
    fun wait(): Long = (state().optLong("until") - now()).coerceIn(0, 3_600_000)

    fun open(pin: String): Boolean {
        val state = state(); if (wait() > 0) return false
        val right = try { val all = bytes(safe.open(state.getString("key")) ?: return false); Cipher.getInstance(KIND).apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(stretch(pin, bytes(state.getString("salt"))), "AES"), GCMParameterSpec(128, all, 0, 12)) }.doFinal(all, 12, all.size - 12) } catch (_: GeneralSecurityException) { null } catch (_: JSONException) { null } catch (_: IllegalArgumentException) { null }
        if (right == null) { val wrong = state.optInt("wrong") + 1; state.put("wrong", wrong); if (wrong >= 5) state.put("until", now() + minOf(30_000L shl minOf(wrong - 5, 7), 3_600_000L)); write(lock, state.toString().toByteArray()); return false }
        if (state.has("wrong")) { state.remove("wrong"); state.remove("until"); write(lock, state.toString().toByteArray()) }
        key = right; all = try { if (list.exists()) JSONArray(read(list).use { it.readBytes() }.decodeToString()).let { rows -> List(rows.length()) { i -> rows.getJSONObject(i).run { Kept(getString("id"), getString("name"), getLong("size"), getLong("at"), optString("note")) } } } else emptyList() } catch (_: IOException) { emptyList() } catch (_: JSONException) { emptyList() }
        open = true; return true
    }
    fun close() { key?.fill(0); key = null; open = false; all = emptyList() }

    private fun save(new: List<Kept>) { val out = ByteArrayOutputStream(); crypt(out).use { it.write(JSONArray(new.map { JSONObject().put("id", it.id).put("name", it.name).put("size", it.size).put("at", it.at).put("note", it.note) }).toString().toByteArray()) }; write(list, out.toByteArray()); all = new }
    /** Keeps a copy. It is read again before this returns, so the original may go. */
    fun add(name: String, at: Long, note: String = "", from: () -> InputStream): Kept {
        val file = File(folder.apply { mkdirs() }, text(random(12)).filter(Char::isLetterOrDigit)); var size = 0L
        try {
            val sum = java.util.zip.CRC32(); crypt(file.outputStream()).use { to -> from().use { pour(it) { part, count -> to.write(part, 0, count); sum.update(part, 0, count); size += count } } }
            val again = java.util.zip.CRC32(); read(file).use { pour(it) { part, count -> again.update(part, 0, count) } }; if (again.value != sum.value) throw IOException("the copy is not right")
            val kept = Kept(file.name, name, size, at, note); save(all + kept); return kept
        } catch (e: IOException) { file.delete(); throw e }
    }
    fun read(kept: Kept): InputStream = read(File(folder, kept.id))
    /** Another name or note for a file that is kept. */
    fun change(kept: Kept, name: String, note: String): Kept = kept.copy(name = name, note = note).also { new -> save(all.map { if (it.id == kept.id) new else it }) }
    fun remove(kept: Kept) { save(all.filter { it.id != kept.id }); File(folder, kept.id).delete() }
    /** Forgets everything, for someone who forgot the PIN. */
    fun forget() { close(); folder.deleteRecursively(); ready = false }

    private inline fun pour(from: InputStream, use: (ByteArray, Int) -> Unit) { val part = ByteArray(1 shl 16); while (true) { val count = from.read(part); if (count < 0) return; use(part, count) } }
    /** Every file has its own key, made of a random number at its start. */
    private fun fileKey(salt: ByteArray) = SecretKeySpec(Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key ?: throw IOException("it is locked"), "HmacSHA256")) }.doFinal(salt), "AES")
    private fun cipher(mode: Int, key: SecretKeySpec, place: Int, last: Boolean): Cipher = Cipher.getInstance(KIND).apply { init(mode, key, GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(place).put(if (last) 1 else 0).array())) }

    private fun crypt(to: OutputStream): OutputStream {
        val salt = random(16); val key = fileKey(salt); to.write(salt)
        return object : OutputStream() {
            private val piece = ByteArray(PIECE); private var have = 0; private var place = 0; private var closed = false
            private fun put(last: Boolean) { val out = cipher(Cipher.ENCRYPT_MODE, key, place++, last).doFinal(piece, 0, have); have = 0; to.write(ByteBuffer.allocate(5).putInt(out.size).put(if (last) 1 else 0).array()); to.write(out) }
            override fun write(byte: Int) = write(byteArrayOf(byte.toByte()), 0, 1)
            override fun write(from: ByteArray, off: Int, size: Int) { var at = off; while (at < off + size) { if (have == PIECE) put(false); val n = minOf(PIECE - have, off + size - at); from.copyInto(piece, have, at, at + n); have += n; at += n } }
            override fun close() { if (closed) return; closed = true; put(true); to.close() }
        }
    }
    private fun read(file: File): InputStream {
        val from = DataInputStream(file.inputStream().buffered(1 shl 16)); val key = try { fileKey(ByteArray(16).also(from::readFully)) } catch (e: IOException) { from.close(); throw e }
        return object : InputStream() {
            private var piece = ByteArray(0); private var at = 0; private var place = 0; private var last = false
            private fun fill(): Boolean {
                while (at == piece.size) {
                    if (last) return false
                    // A file that was cut short or changed is an error, never a shorter file.
                    try { val size = from.readInt(); last = from.readByte().toInt() == 1; if (size !in 16..PIECE + 16) throw IOException("damaged"); piece = cipher(Cipher.DECRYPT_MODE, key, place++, last).doFinal(ByteArray(size).also(from::readFully)); at = 0 } catch (_: GeneralSecurityException) { throw IOException("damaged") } catch (_: EOFException) { throw IOException("damaged") }
                }
                return true
            }
            override fun read(): Int = if (fill()) piece[at++].toInt() and 255 else -1
            override fun read(to: ByteArray, off: Int, size: Int): Int { if (size == 0) return 0; if (!fill()) return -1; val n = minOf(size, piece.size - at); piece.copyInto(to, off, at, at + n); at += n; return n }
            override fun close() = from.close()
        }
    }
    private companion object { const val KIND = "AES/GCM/NoPadding"; const val PIECE = 65_536 }
}

/** Asks for the PIN, or for a new one the first time. [what] is what it opens: "folder" or "album". */
@Composable
fun PinPad(locker: Locker, what: String, change: Boolean = false, forgot: (() -> Unit)? = null, done: () -> Unit = {}) {
    var typed by remember { mutableStateOf("") }; var first by remember { mutableStateOf<String?>(null) }; var told by remember { mutableStateOf<String?>(null) }; val new = !locker.ready || change
    fun put(key: String) {
        told = null; typed = if (key == "‹") typed.dropLast(1) else if (typed.length < 4) typed + key else key
        if (typed.length < 4) return
        val pin = typed; typed = ""
        if (new) { if (first == null) first = pin else if (first == pin) { try { locker.pin(pin); done() } catch (_: IOException) { told = "The phone is full" } } else { first = null; told = "Those were not the same. Try again" } }
        else if (locker.open(pin)) done() else { val wait = locker.wait() / 1000; told = if (wait > 0) "Too many wrong PINs. Wait ${if (wait < 90) "$wait seconds" else "${wait / 60 + 1} minutes"}" else "That is not the PIN" }
    }
    Column(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(Yiu.colors.control), Alignment.Center) { Symbol(Symbols.Lock, 30.dp) }
        Label(if (new) "Choose a PIN" else "Locked", Yiu.text(28, 34, 600), modifier = Modifier.padding(top = 16.dp).semantics { heading() })
        Label(told ?: if (!new) "Your PIN opens this $what" else if (first == null) "Four numbers that you will not forget" else "Type it once more", color = if (told != null) Yiu.colors.danger else Yiu.colors.muted, modifier = Modifier.padding(top = 2.dp, bottom = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, align = TextAlign.Center)
        Row(Modifier.clearAndSetSemantics { }, Arrangement.spacedBy(16.dp)) { repeat(4) { Box(Modifier.size(12.dp).clip(CircleShape).border(2.dp, Yiu.colors.ink, CircleShape).background(if (it < typed.length) Yiu.colors.ink else Color.Transparent)) } }
        Column(Modifier.padding(top = 28.dp), Arrangement.spacedBy(12.dp)) { for (row in listOf("123", "456", "789", " 0‹")) Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) { for (key in row) if (key == ' ') Spacer(Modifier.size(74.dp, 66.dp)) else Box(Modifier.size(74.dp, 66.dp).tapped(CircleShape, if (key == '‹') Color.Transparent else Yiu.colors.control) { put("$key") }.semantics { contentDescription = if (key == '‹') "Take out one number" else "$key" }, Alignment.Center) { if (key == '‹') Symbol(Symbols.DeleteLeft, 26.dp) else Label("$key", digits(28, 34)) } } }
        if (new) Label("Nobody can open this $what without the PIN, not even with a computer. If you forget it, what is inside is lost.", Yiu.second, Yiu.colors.muted, Modifier.padding(top = 22.dp, start = 16.dp, end = 16.dp), align = TextAlign.Center)
        else if (forgot != null) Box(Modifier.padding(top = 12.dp)) { TextButton("I forgot my PIN", onClick = forgot) }
    }
}
