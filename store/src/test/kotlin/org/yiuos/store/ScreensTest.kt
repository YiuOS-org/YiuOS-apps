package org.yiuos.store

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.yiuos.shared.YiuTheme
import org.yiuos.store.core.Catalog
import org.yiuos.store.core.FakeNet
import org.yiuos.store.core.KEY_A
import org.yiuos.store.core.Signer
import org.yiuos.store.core.Source
import org.yiuos.store.core.temp
import java.io.File

/** Uses the Store like a person would. The pictures in build/screens are for looking at. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class ScreensTest : Outside {
    @get:Rule val rule = createComposeRule()
    private val context: Context = RuntimeEnvironment.getApplication()
    private val net = FakeNet()
    private val platform = FakePlatform()
    private val source = Source("fdroid", "F-Droid", "https://one.example", Signer.key("right"))
    private val settings = Settings(context, FakeSafe())
    private var store = Store(platform, settings, Catalog(context, platform.phone, null), net, temp(), listOf(source), "client", Dispatchers.Unconfined)
    private val done = ArrayList<String>()

    override fun open(id: String) { done += "open $id" }
    override fun browse(link: String) { done += "browse $link" }
    override fun copy(text: String) { done += "copy $text" }
    override fun planDaily(on: Boolean) { done += "daily $on" }

    private fun start(dark: Boolean = false, vararg apps: Lists.Apk) {
        Lists(net).publish(source, 10, *apps)
        runBlocking { store.look() }
        rule.setContent { YiuTheme(dark) { StoreScreens(store, CoroutineScope(Dispatchers.Unconfined), this) } }
    }

    private fun button(text: String) = rule.onNode(hasText(text) and hasClickAction())
    private fun named(name: String) = rule.onNodeWithContentDescription(name)

    private fun shoot(name: String) {
        rule.waitForIdle()
        File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream()
            .use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val maps = Lists.Apk("org.maps", 3, asks = "android.permission.INTERNET,android.permission.ACCESS_FINE_LOCATION")

    @Test fun findsAndInstallsAnApp() {
        start(apps = arrayOf(maps, Lists.Apk("org.mail", 1)))
        named("Search").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("map")
        rule.onNodeWithText("Mail").assertDoesNotExist()
        named("Get Maps").performClick()
        assertEquals(listOf("org.maps|3|$KEY_A|${maps.asks}"), platform.installs)
        named("Open Maps").performClick()
        assertEquals(listOf("open org.maps"), done)
    }

    @Test fun showsWhatAnAppCanUseAndRemovesIt() {
        start(apps = arrayOf(maps))
        button("Browse").performClick()
        button("Maps").performClick()
        for (text in listOf("Version 1.3, from F-Droid", "Location", "Internet", "Who sees the download")) rule.onNodeWithText(text).performScrollTo().assertIsDisplayed()
        shoot("app")
        button("Download and Install").performScrollTo().performClick()
        button("Remove").performScrollTo().performClick()
        assertTrue(platform.apps.isEmpty())
        button("Download and Install").assertExists()
    }

    @Test fun updatesFromInstalled() {
        start(apps = arrayOf(maps))
        runBlocking { store.get("org.maps") }
        Lists(net).publish(source, 20, Lists.Apk("org.maps", 4, asks = maps.asks + ",android.permission.CAMERA"))
        runBlocking { store.look() }
        button("Installed").performClick()
        rule.onNodeWithText("1 update").assertIsDisplayed()
        rule.onNodeWithText("1.3 to 1.4").assertIsDisplayed()
        rule.onNodeWithText("Also asks for: camera.").assertIsDisplayed()
        shoot("installed")
        named("Update Maps").performClick()
        assertEquals(4L, platform.apps["org.maps"]!!.version)
        rule.onNodeWithText("Up to date").assertIsDisplayed()
        button("Update automatically").performClick()
        assertEquals(listOf("daily false"), done)
    }

    @Test fun turnsSourcesOff() {
        start(apps = arrayOf(maps))
        named("Store settings").performClick()
        shoot("settings")
        button("F-Droid").performClick()
        button("GitHub").performClick()
        button("Store").performScrollTo().performClick()
        button("Browse").performClick()
        rule.onNodeWithText("Maps").assertDoesNotExist()
        rule.onNodeWithText("GitHub").assertDoesNotExist()
    }

    @Test fun getsAnAppFromGitHub() {
        start(apps = arrayOf(maps))
        button("Browse").performClick()
        assertTrue("nothing is sent before it is opened", net.asked.none { "github" in it.url })
        button("GitHub").performClick()
        val api = "https://api.github.com/repos/owner/app"
        net.put(api, """{"name":"app","owner":{"login":"owner"},"description":"Does things"}""")
        net.put("$api/releases/latest", """{"id":1,"tag_name":"v2","assets":[{"name":"a.apk","browser_download_url":"https://github.com/owner/app/a.apk","size":${"org.git|1|$KEY_A|".length}}]}""")
        net.put("https://github.com/owner/app/a.apk", "org.git|1|$KEY_A|")
        rule.onNode(hasSetTextAction()).performTextInput("https://github.com/owner/app")
        rule.onNode(hasSetTextAction()).performImeAction()
        rule.waitUntil(5000) { runCatching { button("Download and Install").assertExists() }.isSuccess }
        rule.onNodeWithText("Nobody checked this app. Install it only if you trust its maker.").assertIsDisplayed()
        shoot("project")
        button("Download and Install").performClick()
        rule.waitUntil(5000) { "org.git" in platform.apps }
    }

    @Test fun showsTheDevelopersApps() {
        val repo = Own.all[1].repo
        val inside = "${Own.all[1].id}|8|${Own.all[1].signer}|"
        net.put("https://api.github.com/repos/${repo.path}/releases/latest", """{"id":1,"tag_name":"Android-v0.2.0","assets":[{"name":"a.apk","browser_download_url":"${repo.link}/a.apk","size":${inside.length}}]}""")
        net.put("${repo.link}/a.apk", inside)
        store = Store(platform, settings, Catalog(context, platform.phone, null), net, temp(), listOf(source), "client", Dispatchers.Unconfined, own = Own.all)
        start(apps = arrayOf(maps))
        rule.onNodeWithText("By the developer of YiuOS").assertIsDisplayed()
        rule.onNodeWithText("Yoinker").assertIsDisplayed()
        shoot("own")
        button("What-A-Browser").performClick()
        rule.waitUntil(5000) { runCatching { button("Download and Install").assertExists() }.isSuccess }
        shoot("own-app")
        button("Download and Install").performClick()
        assertTrue(Own.all[1].id in platform.apps)
    }

    @Test fun signsInToGitHub() {
        start(apps = arrayOf(maps))
        net.put("https://github.com/login/device/code", """{"device_code":"dev","user_code":"ABCD-1234","interval":5,"expires_in":900}""")
        net.put("https://github.com/login/oauth/access_token", """{"error":"authorization_pending"}""")
        named("Store settings").performClick()
        button("Sign in").performScrollTo().performClick()
        rule.waitUntil(5000) { runCatching { rule.onNodeWithText("ABCD-1234").assertExists() }.isSuccess }
        shoot("sign-in")
        button("Copy code and open GitHub").performClick()
        assertEquals(listOf("copy ABCD-1234", "browse https://github.com/login/device"), done)
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun darkAndSmall() {
        start(dark = true, maps)
        button("Browse").performClick()
        shoot("browse-dark")
        rule.onNodeWithText("Maps").assertIsDisplayed()
    }

    @Test @Config(fontScale = 2f) fun veryLargeText() {
        start(apps = arrayOf(maps))
        button("Browse").performClick()
        button("Maps").performScrollTo().performClick()
        shoot("large")
        button("Download and Install").performScrollTo().assertIsDisplayed()
    }
}
