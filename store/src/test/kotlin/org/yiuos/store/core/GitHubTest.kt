package org.yiuos.store.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GitHubTest {
    private val net = FakeNet()
    private var token: String? = null
    private val github = GitHub(net, listOf("arm64-v8a", "armeabi-v7a"), { token }, { token = null })
    private val latest = "https://api.github.com/repos/owner/app/releases/latest"

    @Test fun understandsLinks() {
        for (text in listOf("owner/app", "https://github.com/owner/app", "github.com/owner/app/", " https://www.github.com/owner/app/releases/tag/v1 ", "https://github.com/owner/app.git", "https://github.com/owner/app?tab=readme"))
            assertEquals(text, "owner/app", Repo.parse(text)?.path)
        for (text in listOf("maps", "offline maps", "https://example.org/owner/app", "https://github.com/owner", "../..", ""))
            assertNull(text, Repo.parse(text))
    }

    private fun pick(vararg names: String) = github.pick(names.map { Asset(it, "https://github.com/o/a/$it", 5, null) })?.name

    @Test fun choosesTheFileForThisPhone() {
        assertEquals("app-arm64-v8a-release.apk", pick("app-x86_64-release.apk", "app-armeabi-v7a-release.apk", "app-universal-release.apk", "app-arm64-v8a-release.apk"))
        assertEquals("app-armeabi-v7a.apk", pick("app-armeabi-v7a.apk", "app-x86.apk"))
        assertEquals("app.apk", pick("app.apk", "app-debug.apk", "app.apk.sha256", "source.zip"))
        assertEquals("app-foss.apk", pick("app-play.apk", "app-foss.apk"))
        assertNull(pick("app-x86.apk", "desktop.exe"))
        assertNull(github.pick(listOf(Asset("a.apk", "https://bad.example/a.apk", 5, null))))
    }

    @Test fun readsARelease() {
        net.put(latest, """{"id":7,"tag_name":"v2","body":"News","assets":[{"name":"a.apk","browser_download_url":"https://github.com/o/a.apk","size":9,"digest":"sha256:$KEY_A"}]}""")
        val release = github.release(Repo("owner", "app"))
        assertEquals(listOf(7L, "v2", "News", KEY_A), listOf(release.id, release.name, release.notes, release.asset.sha256))
        for (page in listOf("""{"id":7,"assets":[]}""" to 200, "{}" to 404)) {
            net.put(latest, page.first, page.second)
            assertEquals("This project has no app for this phone.", assertThrows(StoreError::class.java) { github.release(Repo("owner", "app")) }.message)
        }
    }

    @Test fun signInIsOptionalAndGoesOnlyToGitHub() {
        net.put(latest, "{}", 404)
        assertThrows(StoreError::class.java) { github.release(Repo("owner", "app")) }
        assertFalse("Authorization" in net.asked.last().headers)
        token = "secret"
        assertThrows(StoreError::class.java) { github.release(Repo("owner", "app")) }
        assertEquals("Bearer secret", net.asked.last().headers["Authorization"])
        assertTrue(net.asked.all { it.url.startsWith("https://api.github.com/") })
    }

    @Test fun explainsLimitsAndAnEndedSignIn() {
        net.put(latest, FakeNet.Page(403, "{}".toByteArray(), mapOf("x-ratelimit-reset" to "1800000000")))
        fun message() = assertThrows(StoreError::class.java) { github.release(Repo("owner", "app")) }.message!!
        assertTrue(message(), message().matches(Regex("GitHub allows no more searches right now\\. Try again at .+, or sign in for more\\.")))
        token = "secret"
        net.put(latest, "{}", 401)
        assertEquals("GitHub ended your sign-in. You can sign in again, or go on without it.", message())
        assertNull(token)
    }

    private val ask = "https://github.com/login/oauth/access_token"
    private fun answers(vararg text: String) {
        net.put("https://github.com/login/device/code", """{"device_code":"dev","user_code":"ABCD-1234","interval":5,"expires_in":60}""")
        net.put(ask, *text.map { FakeNet.Page(data = it.toByteArray()) }.toTypedArray())
    }

    private fun signIn(pauses: MutableList<Long> = ArrayList()) = SignIn(net, "client").let { s ->
        val code = s.start()
        assertEquals("ABCD-1234", code.text)
        runBlocking { s.finish(code) { pauses += it } }
    }

    @Test fun waitsForTheCode() {
        answers("""{"error":"authorization_pending"}""", """{"error":"slow_down","interval":10}""", """{"access_token":"gho_x"}""")
        val pauses = ArrayList<Long>()
        assertEquals("gho_x", signIn(pauses))
        assertEquals(listOf(5L, 5L, 10L), pauses)
        assertFalse("no permissions are asked for", net.asked.any { it.post.orEmpty().contains("scope") })
        assertFalse(SignIn(net, "").available)
    }

    @Test fun signInCanFail() {
        for ((answer, message) in listOf(
            "access_denied" to "You cancelled the sign-in on GitHub.",
            "expired_token" to "The code is too old. Ask for a new one.",
            "authorization_pending" to "The code is too old. Ask for a new one.",
            "other" to "GitHub did not accept the sign-in.",
        )) {
            answers("""{"error":"$answer"}""")
            assertEquals(message, assertThrows(StoreError::class.java) { signIn() }.message)
        }
    }
}
