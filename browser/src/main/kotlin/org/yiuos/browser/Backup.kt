package org.yiuos.browser

import org.json.JSONException
import org.json.JSONObject
import org.yiuos.shared.LockedFile
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Everything in one file that only the password opens. It holds no visits, cookies or pages. */
object Backup : LockedFile("YIUWEB1") {
    fun write(to: OutputStream, password: String, model: BrowserModel, vault: Vault?) = close(to, password).use { it.write(JSONObject().put("model", model.pack()).put("vault", vault?.pack() ?: JSONObject.NULL).toString().toByteArray()) }
    /** What the file holds. A wrong password throws an [IOException]. */
    fun read(from: InputStream, password: String): JSONObject = open(from, password).use { f -> try { JSONObject(f.readBytes().decodeToString()) } catch (e: JSONException) { throw IOException("damaged", e) } }
}
