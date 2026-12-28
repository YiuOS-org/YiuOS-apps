package org.yiuos.recorder

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.YiuTheme
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

class RecorderActivity : ComponentActivity(), Outside {
    private val app get() = application as RecorderApp
    private val model get() = app.model
    private val asked = mutableStateOf<String?>(null); private var front = "main"
    override var better by mutableStateOf(false); private set

    override fun onCreate(state: Bundle?) {
        enableEdgeToEdge(); super.onCreate(state); better = app.better.exists(); if (state == null) take(intent)
        setContent { YiuTheme { RecorderScreens(model, this, asked) { front = it } } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    @Suppress("DEPRECATION") private fun take(intent: Intent) {
        intent.getStringExtra("open")?.let { asked.value = it }
        if (intent.action == Intent.ACTION_SEND) { val sound = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM); val text = intent.getStringExtra(Intent.EXTRA_TEXT); if (sound != null) add(sound) else if (!text.isNullOrBlank()) asked.value = "say\n$text" }
        if (intent.action == Intent.ACTION_PROCESS_TEXT) intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.let { asked.value = "say\n$it" }
    }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if ((code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) && front == "record" && model.live != null && model.options.volume) { if (event.repeatCount == 0) model.markNow(); return true }
        return super.onKeyDown(code, event)
    }

    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (allowed(Manifest.permission.RECORD_AUDIO)) go() else { app.say("Recorder needs the microphone. Allow it in the settings of the app."); if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) } }
    private fun allowed(name: String) = checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
    private fun go() { if (model.start()) asked.value = "record" }
    override fun record() { if (allowed(Manifest.permission.RECORD_AUDIO)) go() else permission.launch(listOfNotNull(Manifest.permission.RECORD_AUDIO, if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null).toTypedArray()) }

    private fun open(intent: Intent) = try { startActivity(intent); true } catch (_: ActivityNotFoundException) { app.say("No app on this phone can do that"); false } catch (_: SecurityException) { false }
    override fun copy(text: String) { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Recorder", text)); if (Build.VERSION.SDK_INT < 33) app.say("Copied") }
    override fun shareText(text: String) { open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }
    override fun share(id: String, from: Long, quality: Quality?, marks: Boolean) {
        val tape = model.find(id) ?: return; app.say("Making the file")
        app.scope.launch {
            val file = withContext(Dispatchers.IO) { try { model.pack(id, from, quality) } catch (_: IOException) { null } } ?: return@launch app.say("There is no space for this file")
            val link = FileProvider.getUriForFile(this@RecorderActivity, "$packageName.files", file); val send = Intent(Intent.ACTION_SEND).setType(if (file.extension == "wav") "audio/x-wav" else "audio/mp4").putExtra(Intent.EXTRA_STREAM, link).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); send.clipData = ClipData.newRawUri(null, link)
            if (marks) send.putExtra(Intent.EXTRA_TEXT, tape.markText()); open(Intent.createChooser(send, null))
        }
    }

    private val folder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree -> if (tree != null) app.scope.launch {
        val all = model.shown(); app.say("Saving ${all.size} recordings"); val to = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val done = withContext(Dispatchers.IO) { all.count { tape -> try { val link = DocumentsContract.createDocument(contentResolver, to, if (tape.kind == "wav") "audio/x-wav" else if (tape.kind == "m4a") "audio/mp4" else "application/octet-stream", fileName(tape.name) + "." + tape.kind); if (link == null) false else { contentResolver.openOutputStream(link)!!.use { out -> model.shelf.sound(tape).inputStream().use { it.copyTo(out) } }; true } } catch (_: IOException) { false } catch (_: RuntimeException) { false } } }
        app.say(if (done == all.size) "All $done are saved" else "$done of ${all.size} are saved. Is the card full?")
    } }
    override fun saveAll() { try { folder.launch(null) } catch (_: ActivityNotFoundException) { app.say("No app on this phone can do that") } }

    private val sound = registerForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) add(it) }
    override fun bring() { try { sound.launch(arrayOf("audio/*", "application/ogg", "video/*")) } catch (_: ActivityNotFoundException) { app.say("No app on this phone can do that") } }
    private fun add(link: Uri) {
        // Only what other apps offer, never a file of Recorder itself.
        if (link.scheme != "content" || link.authority == "$packageName.files") return
        val name = try { contentResolver.query(link, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } catch (_: RuntimeException) { null }; val from = contentResolver
        model.bring(name.orEmpty(), from.getType(link).orEmpty()) { out -> try { (from.openInputStream(link) ?: throw FileNotFoundException()).use { it.copyTo(out) } } catch (e: SecurityException) { throw IOException(e) } }
    }

    private val file = registerForActivityResult(ActivityResultContracts.OpenDocument()) { link -> if (link != null) app.scope.launch {
        app.say("Checking the file"); val part = File(filesDir, "better.part")
        val right = withContext(Dispatchers.IO) { try { contentResolver.openInputStream(link)!!.use { from -> part.outputStream().use { from.copyTo(it) } }; (PhoneEar.sum(part) == PhoneEar.BETTER_SHA && part.renameTo(app.better)).also { part.delete() } } catch (_: IOException) { part.delete(); null } }
        better = app.better.exists(); app.say(when (right) { true -> "Recorder understands better now"; false -> "This is another file. Choose ggml-small-q5_1.bin"; null -> "The file could not be read, or the phone is full" })
    } }
    override fun getBetter() { open(Intent(Intent.ACTION_VIEW, Uri.parse(PhoneEar.BETTER)).addCategory(Intent.CATEGORY_BROWSABLE)) }
    override fun pickBetter() { try { file.launch(arrayOf("*/*")) } catch (_: ActivityNotFoundException) { app.say("No app on this phone can do that") } }
    override fun dropBetter() { app.better.delete(); better = false }
    override fun voices() { open(Intent("com.android.settings.TTS_SETTINGS")) }
    override fun store() { val store = packageManager.getLaunchIntentForPackage("org.yiuos.store"); if (store != null) open(store) else app.say("The YiuOS Store is not on this phone") }
}
