package org.yiuos.documents

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The pages of a PDF file, drawn by Android. */
class PdfLeaves(file: File) : Leaves {
    private val all = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)); private var closed = false; private val shapes = HashMap<Int, Float>(); override val count = all.pageCount
    @Synchronized override fun shape(number: Int) = shapes.getOrPut(number) { if (closed) 1.41f else all.openPage(number).use { (it.height.toFloat() / it.width).coerceIn(.1f, 10f) } }
    @Synchronized fun draw(number: Int, wide: Int): Bitmap? = if (closed) null else try { all.openPage(number).use { page -> Bitmap.createBitmap(wide, (wide.toLong() * page.height / page.width).toInt().coerceIn(1, wide * 4), Bitmap.Config.ARGB_8888).also { it.eraseColor(-1); page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) } } } catch (_: OutOfMemoryError) { null }
    override fun page(number: Int, wide: Int): ImageBitmap? = draw(number, wide)?.asImageBitmap()
    @Synchronized override fun close() { if (!closed) { closed = true; all.close() } }
}

/** Reads the words in a picture of a page, Greek and English. All of it happens on the phone. */
class Eyes(private val context: Context) {
    private val one = Mutex()
    private fun letters(): File { val home = File(context.noBackupFilesDir, "letters"); for (name in listOf("ell", "eng")) { val to = File(home, "tessdata/$name.traineddata"); if (to.exists()) continue; to.parentFile!!.mkdirs(); val half = File(home, name); context.assets.open("$name.traineddata").use { from -> half.outputStream().use { from.copyTo(it) } }; if (!half.renameTo(to)) throw IOException() }; return home }
    suspend fun read(file: File, page: Int, password: String?, pdf: Pdf): String? = one.withLock { withContext(Dispatchers.Default) {
        try { PdfLeaves(pdf.shown(file, password)).use { all ->
            // About 200 dots for each inch of an A4 page. More is slower and not better.
            val picture = all.draw(page, 1654) ?: return@use null; val reader = TessBaseAPI()
            try { if (!reader.init(letters().path, "ell+eng", TessBaseAPI.OEM_LSTM_ONLY)) return@use null; reader.setImage(picture); val text = reader.utF8Text.orEmpty().trim(); if (reader.meanConfidence() < 35) "" else text } finally { reader.recycle(); picture.recycle() }
        } } catch (_: IOException) { null } catch (_: SecurityException) { null } catch (_: IllegalArgumentException) { null } catch (_: IllegalStateException) { null } catch (_: OutOfMemoryError) { null }
    } }
}
