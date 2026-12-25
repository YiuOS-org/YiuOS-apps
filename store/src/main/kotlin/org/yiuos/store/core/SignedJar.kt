package org.yiuos.store.core

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.jar.JarFile

fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
fun sha256(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).hex()

/** Reads one file from a signed jar, the way F-Droid signs its lists. */
object SignedJar {
    const val DAMAGED = "The app list could not be checked. Nothing was changed."

    fun read(jar: File, name: String, fingerprint: String): JSONObject = try {
        JarFile(jar, true).use { archive ->
            val entry = archive.getJarEntry(name) ?: throw StoreError(DAMAGED)
            // The signature is only checked once the whole entry has been read.
            val data = archive.getInputStream(entry).use { it.readBytes() }
            val signer = entry.codeSigners?.singleOrNull() ?: throw StoreError(DAMAGED)
            if (sha256(signer.signerCertPath.certificates[0].encoded) != fingerprint) throw StoreError(DAMAGED)
            JSONObject(String(data))
        }
    } catch (e: SecurityException) {
        throw StoreError(DAMAGED, e)
    } catch (e: JSONException) {
        throw StoreError(DAMAGED, e)
    } catch (e: java.io.IOException) {
        throw StoreError(DAMAGED, e)
    }
}
