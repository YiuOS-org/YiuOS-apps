package org.yiuos.store.core

import org.json.JSONArray
import org.json.JSONObject

/** One line in a list of apps. */
data class AppRow(
    val source: String, val id: String, val name: String, val summary: String,
    val icon: String?, val categories: List<String>, val updated: Long,
    /** Whether a version works on this phone. */
    val works: Boolean = true,
)

data class Version(
    val name: String, val code: Long, val file: String, val size: Long, val sha256: String,
    val signers: Set<String>, val minSdk: Int, val maxSdk: Int, val abis: Set<String>,
    val permissions: List<String>, val beta: Boolean, val warnings: Set<String>, val whatsNew: String,
)

data class App(
    val row: AppRow, val description: String, val screens: List<String>, val license: String,
    val sourceCode: String, val preferredSigner: String?, val versions: List<Version>,
) {
    companion object {
        /** Reads one app of an F-Droid list, in version 2 of its format. */
        fun parse(source: String, id: String, json: JSONObject): App {
            val meta = json.optJSONObject("metadata") ?: JSONObject()
            val versions = json.optJSONObject("versions") ?: JSONObject()
            return App(
                row(source, id, json),
                description = english(meta.opt("description")) as? String ?: "",
                screens = (english(meta.optJSONObject("screenshots")?.opt("phone")) as? JSONArray)
                    .objects().mapNotNull { it.text("name") },
                license = meta.text("license") ?: "",
                sourceCode = meta.text("sourceCode") ?: "",
                preferredSigner = meta.text("preferredSigner")?.lowercase(),
                versions = versions.keys().asSequence().mapNotNull { version(versions.optJSONObject(it)) }
                    .sortedByDescending { it.code }.toList(),
            )
        }

        fun row(source: String, id: String, json: JSONObject): AppRow {
            val meta = json.optJSONObject("metadata") ?: JSONObject()
            return AppRow(
                source, id,
                name = (english(meta.opt("name")) as? String)?.trim().orEmpty().ifEmpty { id },
                summary = (english(meta.opt("summary")) as? String)?.trim().orEmpty(),
                icon = (english(meta.opt("icon")) as? JSONObject)?.text("name"),
                categories = meta.optJSONArray("categories").strings(),
                updated = meta.optLong("lastUpdated"),
            )
        }

        /** Keeps only English, so that the lists stay small. Later changes still fit on top. */
        fun slim(json: JSONObject): JSONObject {
            json.optJSONObject("metadata")?.let { meta ->
                for (key in listOf("name", "summary", "description", "icon")) keepEnglish(meta.opt(key))
                for (key in listOf("featureGraphic", "promoGraphic", "tvBanner", "video")) meta.remove(key)
                meta.optJSONObject("screenshots")?.let { screens ->
                    for (key in screens.keys().asSequence().toList()) if (key != "phone") screens.remove(key)
                    keepEnglish(screens.opt("phone"))
                }
            }
            json.optJSONObject("versions")?.let { all ->
                for (key in all.keys()) all.optJSONObject(key)?.let { keepEnglish(it.opt("whatsNew")) }
            }
            return json
        }

        private fun keepEnglish(texts: Any?) {
            if (texts !is JSONObject) return
            for (key in texts.keys().asSequence().toList()) if (!isEnglish(key)) texts.remove(key)
        }

        private fun isEnglish(locale: String) = locale == "en" || locale.startsWith("en-") || locale.startsWith("en_")

        private fun english(texts: Any?): Any? {
            if (texts !is JSONObject) return null
            val key = listOf("en-US", "en").firstOrNull(texts::has) ?: texts.keys().asSequence().firstOrNull(::isEnglish)
            return key?.let(texts::opt)
        }

        private fun version(json: JSONObject?): Version? {
            val file = json?.optJSONObject("file") ?: return null
            val manifest = json.optJSONObject("manifest") ?: return null
            val name = file.text("name") ?: return null
            if (!Regex("/[A-Za-z0-9_.+-]+\\.apk").matches(name)) return null
            val hash = file.text("sha256")?.lowercase()?.takeIf { Regex("[0-9a-f]{64}").matches(it) } ?: return null
            val signers = manifest.optJSONObject("signer")?.optJSONArray("sha256").strings().map { it.lowercase() }.toSet()
            val permissions = manifest.optJSONArray("usesPermission").objects() + manifest.optJSONArray("usesPermissionSdk23").objects()
            return Version(
                name = manifest.optString("versionName"), code = manifest.optLong("versionCode"),
                file = name, size = file.optLong("size"), sha256 = hash, signers = signers,
                minSdk = manifest.optJSONObject("usesSdk")?.optInt("minSdkVersion", 1) ?: 1,
                maxSdk = manifest.optInt("maxSdkVersion", Int.MAX_VALUE).let { if (it <= 0) Int.MAX_VALUE else it },
                abis = manifest.optJSONArray("nativecode").strings().toSet(),
                permissions = permissions.mapNotNull { it.text("name") }.distinct(),
                beta = json.optJSONArray("releaseChannels").strings().isNotEmpty(),
                warnings = json.optJSONObject("antiFeatures")?.keys()?.asSequence()?.toSet().orEmpty(),
                whatsNew = (english(json.opt("whatsNew")) as? String).orEmpty().trim(),
            )
        }
    }
}

fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).ifEmpty { null }
fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map(::optString)
fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)

/** Applies a list of changes (RFC 7396): null removes, objects are merged, the rest is replaced. */
fun merge(into: JSONObject, change: JSONObject): JSONObject {
    for (key in change.keys()) {
        val new = change.get(key)
        when {
            new === JSONObject.NULL -> into.remove(key)
            new is JSONObject -> into.put(key, merge(into.optJSONObject(key) ?: JSONObject(), new))
            else -> into.put(key, new)
        }
    }
    return into
}
