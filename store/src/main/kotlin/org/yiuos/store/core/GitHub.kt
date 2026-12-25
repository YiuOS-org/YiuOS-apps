package org.yiuos.store.core

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.text.DateFormat
import java.util.Date

data class Repo(val owner: String, val name: String, val description: String = "") {
    val path get() = "$owner/$name"
    val link get() = "https://github.com/$path"

    companion object {
        private const val PART = "[A-Za-z0-9_.-]{1,100}"
        private val LINK = Regex("(?:(?:https?://)?(?:www\\.)?github\\.com/)?($PART)/($PART?)(?:\\.git)?(?:[/?#].*)?")

        /** Understands a pasted link and "owner/name". Null if it is something to search for. */
        fun parse(text: String): Repo? {
            val (owner, name) = LINK.matchEntire(text.trim())?.destructured ?: return null
            if (owner.contains("github.com") || name.isEmpty() || name.all { it == '.' } || owner.all { it == '.' }) return null
            return Repo(owner, name)
        }
    }
}

class Asset(val name: String, val url: String, val size: Long, val sha256: String?)
class Release(val id: Long, val name: String, val notes: String, val asset: Asset)

/** Finds apps on GitHub. [token] is the optional sign-in. */
class GitHub(private val net: Net, private val abis: List<String>, private val token: () -> String?, private val signedOut: () -> Unit) {

    fun search(words: String): List<Repo> {
        val query = if (words.isBlank()) "topic:android-app" else "${words.trim()} android"
        return repos(ask("/search/repositories?per_page=30&q=" + URLEncoder.encode(query, "UTF-8") + if (words.isBlank()) "&sort=stars" else "") { JSONObject(it).getJSONArray("items") })
    }

    fun starred(): List<Repo> = repos(ask("/user/starred?per_page=50", ::JSONArray))

    fun repo(repo: Repo): Repo = repos(ask("/repos/${repo.path}") { JSONArray().put(JSONObject(it)) }).first()

    fun release(repo: Repo): Release {
        val json = ask("/repos/${repo.path}/releases/latest", ::JSONObject)
        val asset = pick(
            json.optJSONArray("assets").objects().map {
                Asset(it.optString("name"), it.optString("browser_download_url"), it.optLong("size"), it.text("digest")?.lowercase()?.removePrefix("sha256:"))
            },
        ) ?: throw StoreError(NO_APP)
        return Release(json.optLong("id"), json.text("tag_name") ?: "", json.text("body") ?: "", asset)
    }

    /** The file for this phone. Versions for Google Play come last: they often contain Google's services. */
    fun pick(assets: List<Asset>): Asset? = assets
        .filter { it.name.endsWith(".apk", true) && it.size > 0 && it.url.startsWith("https://github.com/") }
        .filter { it.sha256 == null || Regex("[0-9a-f]{64}").matches(it.sha256) }
        .mapNotNull { asset ->
            val name = asset.name.lowercase()
            val kinds = KINDS.filterValues { words -> words.containsMatchIn(name) }.keys
            val fit = when {
                kinds.isEmpty() || "universal" in name -> abis.size
                else -> kinds.minOf { abis.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }
            }
            if (fit == Int.MAX_VALUE || "debug" in name) null
            else asset to (if (Regex("play|google|gms").containsMatchIn(name)) 100 else 0) + fit
        }
        .minWithOrNull(compareBy({ it.second }, { it.first.name.length }, { it.first.name }))?.first

    private fun repos(items: JSONArray) = items.objects().mapNotNull {
        val owner = it.optJSONObject("owner")?.text("login") ?: return@mapNotNull null
        Repo(owner, it.text("name") ?: return@mapNotNull null, it.text("description") ?: "")
    }

    private fun <T> ask(path: String, read: (String) -> T): T {
        val sent = token()
        val headers = buildMap {
            put("Accept", "application/vnd.github+json")
            if (sent != null) put("Authorization", "Bearer $sent")
        }
        net.open(API + path, headers).use { answer ->
            when {
                answer.code == 200 -> Unit
                answer.code == 401 && sent != null -> {
                    signedOut()
                    throw StoreError("GitHub ended your sign-in. You can sign in again, or go on without it.")
                }
                answer.code == 429 || answer.code == 403 -> throw StoreError(limit(answer.header("x-ratelimit-reset")?.toLongOrNull(), sent != null))
                answer.code == 404 -> throw StoreError(if (path.endsWith("/latest")) NO_APP else "GitHub has no public project with this name.")
                else -> throw IOException("GitHub answered ${answer.code}")
            }
            return try {
                read(String(answer.body.readBytes()))
            } catch (e: JSONException) {
                throw IOException("GitHub sent something unexpected", e)
            }
        }
    }

    private fun limit(reset: Long?, signedIn: Boolean): String {
        val time = reset?.let { " Try again at ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it * 1000))}" } ?: " Try again later"
        return "GitHub allows no more searches right now.$time" + if (signedIn) "." else ", or sign in for more."
    }

    companion object {
        const val API = "https://api.github.com"
        const val NO_APP = "This project has no app for this phone."
        private val KINDS = mapOf(
            "arm64-v8a" to Regex("arm64|aarch64|armv8"),
            "armeabi-v7a" to Regex("armeabi|armv7|arm32|arm-v7"),
            "x86_64" to Regex("x86_64|x86-64|x64"),
            "x86" to Regex("x86(?![_-]64)|i686"),
        )
    }
}

/** GitHub's sign-in for devices: the person types a code on GitHub, so the Store never sees a password.
 * It asks for no permissions, so it can read only what is public. */
class SignIn(private val net: Net, private val clientId: String) {
    class Code(val text: String, internal val device: String, internal val interval: Long, internal val seconds: Long)

    val available get() = clientId.isNotEmpty()

    fun start(): Code {
        val json = post("https://github.com/login/device/code", "client_id=${encode(clientId)}")
        return Code(
            json.text("user_code") ?: throw IOException("GitHub gave no code"),
            json.text("device_code") ?: throw IOException("GitHub gave no code"),
            json.optLong("interval", 5).coerceIn(5, 60), json.optLong("expires_in", 900),
        )
    }

    /** Waits until the person has entered the code. [pause] waits a number of seconds. */
    suspend fun finish(code: Code, pause: suspend (Long) -> Unit): String {
        var interval = code.interval
        var waited = 0L
        while (waited < code.seconds) {
            pause(interval)
            waited += interval
            val json = try {
                post(
                    "https://github.com/login/oauth/access_token",
                    "client_id=${encode(clientId)}&device_code=${encode(code.device)}&grant_type=urn:ietf:params:oauth:grant-type:device_code",
                )
            } catch (_: IOException) {
                continue // the person is in the browser, and the connection may come and go
            }
            json.text("access_token")?.let { return it }
            when (json.text("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> interval = maxOf(interval + 5, json.optLong("interval"))
                "access_denied" -> throw StoreError("You cancelled the sign-in on GitHub.")
                "expired_token" -> break
                else -> throw StoreError("GitHub did not accept the sign-in.")
            }
        }
        throw StoreError("The code is too old. Ask for a new one.")
    }

    private fun post(url: String, body: String): JSONObject = net.open(url, mapOf("Accept" to "application/json"), body).use {
        try {
            JSONObject(String(it.body.readBytes()))
        } catch (e: JSONException) {
            throw IOException("GitHub answered ${it.code}", e)
        }
    }

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")
}
