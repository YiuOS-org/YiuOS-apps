package org.yiuos.shared

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Locks a file with a password. It is locked in pieces, so that a big file needs little memory, and every piece knows its place and whether it is the last. */
open class LockedFile(start: String) {
    private val start = "$start\n".toByteArray()
    private fun key(password: String, salt: ByteArray) = SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, ROUNDS, 256)).encoded, "AES")
    private fun cipher(mode: Int, key: SecretKeySpec, place: Int, last: Boolean): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(place).put(if (last) 1 else 0).array())) }

    fun close(to: OutputStream, password: String): OutputStream {
        // A new key for every file, so counting the pieces is safe.
        val salt = ByteArray(16).also(SecureRandom()::nextBytes); val key = key(password, salt); to.write(start); to.write(salt)
        return object : OutputStream() {
            private val piece = ByteArrayOutputStream(PIECE); private var place = 0; private var closed = false
            private fun put(last: Boolean) { val out = cipher(Cipher.ENCRYPT_MODE, key, place++, last).doFinal(piece.toByteArray()); piece.reset(); to.write(ByteBuffer.allocate(5).putInt(out.size).put(if (last) 1 else 0).array()); to.write(out) }
            override fun write(byte: Int) = write(byteArrayOf(byte.toByte()), 0, 1)
            override fun write(from: ByteArray, off: Int, size: Int) { var at = off; while (at < off + size) { if (piece.size() == PIECE) put(false); val n = minOf(PIECE - piece.size(), off + size - at); piece.write(from, at, n); at += n } }
            override fun close() { if (closed) return; closed = true; put(true); to.close() }
        }
    }
    /** A wrong password, a damaged file and one that was cut off all throw an [IOException]. */
    fun open(from: InputStream, password: String): InputStream {
        val data = DataInputStream(from); val head = ByteArray(start.size); val salt = ByteArray(16)
        try { data.readFully(head); data.readFully(salt) } catch (_: EOFException) { throw IOException("no such file") }
        if (!head.contentEquals(start)) throw IOException("no such file")
        val key = key(password, salt)
        return object : InputStream() {
            private var piece = ByteArray(0); private var at = 0; private var place = 0; private var last = false
            private fun fill(): Boolean {
                while (at == piece.size) {
                    if (last) return false
                    val size = data.readInt(); last = data.readByte().toInt() == 1; if (size !in 16..PIECE + 16) throw IOException("damaged")
                    val locked = ByteArray(size); data.readFully(locked)
                    piece = try { cipher(Cipher.DECRYPT_MODE, key, place++, last).doFinal(locked) } catch (e: GeneralSecurityException) { throw IOException("wrong password or damaged", e) }; at = 0
                }
                return true
            }
            override fun read(): Int = if (fill()) piece[at++].toInt() and 255 else -1
            override fun read(to: ByteArray, off: Int, size: Int): Int { if (size == 0) return 0; if (!fill()) return -1; val n = minOf(size, piece.size - at); piece.copyInto(to, off, at, at + n); at += n; return n }
            override fun close() = from.close()
        }
    }
    private companion object { const val PIECE = 65_536; const val ROUNDS = 210_000 }
}
