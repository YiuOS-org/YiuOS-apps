package org.yiuos.files

import android.app.Application
import android.graphics.Bitmap
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.yiuos.shared.Paper
import java.io.ByteArrayOutputStream

/** Paper is in the shared part. It is tested here because Files has a reader that somebody else wrote. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PaperTest {
    @Test fun anotherReaderCanReadIt() {
        val jpeg = ByteArrayOutputStream().also { Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray(); val out = ByteArrayOutputStream()
        Paper(out).use { it.add(jpeg, 400, 200); it.add(jpeg, 200, 400); it.add(jpeg, 400, 200, true) }
        PDDocument.load(out.toByteArray()).use { all -> assertEquals(3, all.numberOfPages); assertEquals(842f, all.getPage(0).mediaBox.width, .1f); assertEquals(595f, all.getPage(1).mediaBox.width, .1f); assertEquals(421f, all.getPage(2).mediaBox.height, .1f)
            val names = all.getPage(0).resources; val picture = names.getXObject(names.xObjectNames.first()) as PDImageXObject; assertEquals(400, picture.width); assertArrayEquals(jpeg, picture.cosObject.createRawInputStream().readBytes()) }
    }
}
