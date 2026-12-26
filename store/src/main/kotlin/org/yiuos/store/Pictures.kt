package org.yiuos.store

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.yiuos.shared.IconShape
import org.yiuos.shared.Label
import org.yiuos.shared.Motion
import org.yiuos.shared.Yiu
import org.yiuos.store.core.Net
import org.yiuos.store.core.bytes
import org.yiuos.store.core.sha256
import java.io.File
import java.io.IOException

/** Fetches app icons and pictures, and keeps them for next time. */
class Pictures(private val net: Net, private val folder: File, scope: CoroutineScope) {
    private val ready = object : LruCache<String, ImageBitmap>(24_000) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }
    private val atOnce = Semaphore(4)

    init { scope.launch(Dispatchers.IO) { tidy() } }

    fun now(url: String): ImageBitmap? = ready[url]

    suspend fun get(url: String, width: Int): ImageBitmap? = now(url) ?: withContext(Dispatchers.IO) {
        atOnce.withPermit {
            try {
                val file = File(folder.apply { mkdirs() }, sha256(url.toByteArray()))
                val data = if (file.exists()) file.apply { setLastModified(System.currentTimeMillis()) }.readBytes()
                else net.bytes(url, 8_000_000).also(file::writeBytes)
                decode(data, width)?.also { ready.put(url, it) }
            } catch (_: IOException) {
                null
            }
        }
    }

    private fun decode(data: ByteArray, width: Int): ImageBitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, size)
        val options = BitmapFactory.Options().apply { inSampleSize = 1 }
        while (size.outWidth / (options.inSampleSize * 2) >= width) options.inSampleSize *= 2
        return BitmapFactory.decodeByteArray(data, 0, data.size, options)?.asImageBitmap()
    }

    /** Some icons are white with nothing behind them, and would vanish on a white card. */
    fun needsDark(icon: ImageBitmap): Boolean {
        val bitmap = icon.asAndroidBitmap()
        var seen = 0; var clear = 0; var light = 0
        for (y in 0 until bitmap.height step maxOf(1, bitmap.height / 24)) for (x in 0 until bitmap.width step maxOf(1, bitmap.width / 24)) {
            val pixel = bitmap.getPixel(x, y)
            seen++
            if (android.graphics.Color.alpha(pixel) < 128) clear++ else if (android.graphics.Color.luminance(pixel) > .75f) light++
        }
        return clear > seen / 3 && light > (seen - clear) * .8f
    }

    private fun tidy() {
        var total = 0L
        for (file in folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }) {
            total += file.length()
            if (total > 60_000_000) file.delete()
        }
    }
}

val LocalPictures = compositionLocalOf<Pictures?> { null }

private val letters = listOf(Color(0xFF22694F), Color(0xFF0A6DA6), Color(0xFF6047DC), Color(0xFFBD2757), Color(0xFFB3261E), Color(0xFF7A4B00))

/** An app's icon, or its first letter until there is one. */
@Composable
fun AppPicture(url: String?, name: String, size: Dp = 52.dp, own: Own? = null) {
    val pictures = LocalPictures.current
    val picture by produceState(url?.let { pictures?.now(it) }, url) { if (value == null && url != null) value = pictures?.get(url, 256) }
    val first = remember(url) { picture != null }
    Box(Modifier.size(size).clip(IconShape), contentAlignment = Alignment.Center) {
        val shown = picture
        if (own != null) Image(painterResource(own.picture), null, Modifier.matchParentSize())
        else if (shown != null) {
            val dark = remember(shown) { pictures?.needsDark(shown) == true }
            // A picture that comes from the internet fades in. One that is already here is simply there.
            val seen = remember { Animatable(if (first) 1f else 0f) }
            LaunchedEffect(Unit) { seen.animateTo(1f, tween(Motion.QUICK)) }
            Image(shown, null, Modifier.matchParentSize().graphicsLayer { alpha = seen.value }.then(if (dark) Modifier.background(Color(0xFF201C2B)) else Modifier), contentScale = ContentScale.Crop)
        }
        else Box(Modifier.matchParentSize().background(letters[Math.floorMod(name.hashCode(), letters.size)]), contentAlignment = Alignment.Center) {
            Label(name.take(1).uppercase(), Yiu.text((size.value * .42f).toInt(), (size.value * .5f).toInt(), 600), Color.White)
        }
    }
}

@Composable
fun rememberPicture(url: String, width: Int): ImageBitmap? {
    val pictures = LocalPictures.current
    val picture by produceState(pictures?.now(url), url) { if (value == null) value = pictures?.get(url, width) }
    return picture
}
