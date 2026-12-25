package org.yiuos.store

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.yiuos.shared.YiuTheme
import org.yiuos.store.core.Catalog
import org.yiuos.store.core.HttpsNet
import org.yiuos.store.core.Sources
import org.yiuos.store.core.temp
import java.io.File
import java.security.Security

/** Uses the real lists. Only runs when asked: YIU_LIVE=1 ./gradlew :store:testDebugUnitTest --tests '*LiveTest' */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class LiveTest {
    @get:Rule val rule = createComposeRule()

    @Before fun asked() {
        assumeTrue(System.getenv("YIU_LIVE") == "1")
        // F-Droid still signs with SHA-1, which Java on a PC refuses and Android accepts.
        Security.setProperty("jdk.jar.disabledAlgorithms", "MD2, MD5")
    }

    private fun shoot(name: String, wait: Long = 5000) {
        rule.waitForIdle()
        // Pictures arrive in the background, some only after the text.
        repeat(5) { Thread.sleep(wait / 5); rule.waitForIdle() }
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun realLists() {
        val context: Context = RuntimeEnvironment.getApplication()
        val platform = FakePlatform()
        val folder = temp()
        val net = HttpsNet()
        val store = Store(platform, Settings(context, FakeSafe()), Catalog(context, platform.phone, null), net, folder, Sources.all(""), "x")
        val start = System.currentTimeMillis()
        runBlocking { store.look() }
        println("LIVE ${store.shelf.value.rows.size} apps in ${System.currentTimeMillis() - start} ms, ${store.shelf.value.rows.count { !it.works }} do not fit")
        assertNull(store.shelf.value.notice)
        assertTrue(store.shelf.value.rows.size > 4000)
        assertTrue(store.shelf.value.recommended.size == 4)
        val scope = CoroutineScope(Dispatchers.IO)
        val pictures = Pictures(net, File(folder, "p"), scope)
        val outside = object : Outside {
            override fun open(id: String) = Unit
            override fun browse(link: String) = Unit
            override fun copy(text: String) = Unit
            override fun planDaily(on: Boolean) = Unit
        }
        rule.setContent { YiuTheme(false) { CompositionLocalProvider(LocalPictures provides pictures) { StoreScreens(store, scope, outside) } } }
        shoot("live-home")
        rule.onNode(hasText("Shizuku") and hasClickAction()).performClick()
        shoot("live-app", 9000)
        rule.onNode(hasText("Store") and hasClickAction()).performClick()
        rule.onNode(hasText("Browse") and hasClickAction()).performClick()
        shoot("live-browse")
        rule.onNode(hasText("GitHub") and hasClickAction()).performClick()
        shoot("live-github")
    }
}
