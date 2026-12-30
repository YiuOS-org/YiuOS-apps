package org.yiuos.documents

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import com.tom_roush.pdfbox.contentstream.PDFStreamEngine
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.contentstream.operator.state.Concatenate
import com.tom_roush.pdfbox.contentstream.operator.state.Restore
import com.tom_roush.pdfbox.contentstream.operator.state.Save
import com.tom_roush.pdfbox.contentstream.operator.state.SetGraphicsStateParameters
import com.tom_roush.pdfbox.contentstream.operator.state.SetMatrix
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDChoice
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.io.IOException
import kotlin.math.abs
import org.yiuos.shared.Paper

/** The file has a password, or this is not it. */
class Shut : IOException("This document has a password")

class About(val pages: Int, val form: Boolean, val locked: Boolean)
/** A word and its place. Places are parts of the page as it is seen, from the left and the top. */
data class Spot(val text: String, val x: Float, val y: Float, val wide: Float, val high: Float)
enum class Pen { Marker, Line, Note }
/** Something put on a page by hand. A marker has two corners in each line, a note one point. */
data class Mark(val id: String, val page: Int, val pen: Pen, val color: Int, val lines: List<List<Pair<Float, Float>>>, val text: String = "")
enum class Ask { Text, Tick, Pick }
data class Blank(val name: String, val page: Int, val x: Float, val y: Float, val wide: Float, val high: Float, val ask: Ask, val value: String, /** What a tick is called when it is on, or what there is to pick from. */ val all: List<String> = emptyList(), val rows: Boolean = false, val most: Int = 0)
/** Words, a tick or a name written on a page. */
data class Stamp(val page: Int, val x: Float, val y: Float, val wide: Float, val high: Float, val text: String = "", val tick: Boolean = false, val lines: List<List<Pair<Float, Float>>> = emptyList())
/** A page of the old file, turned by so much. */
data class Leaf(val page: Int, val turn: Int = 0)

/** Everything that is done with PDF files. Slow, so never on the main thread. A change always goes into a new file. */
class Pdf(private val cache: File) {
    private fun load(file: File, password: String? = null): PDDocument = try { PDDocument.load(file, password.orEmpty(), MemoryUsageSetting.setupMixed(12_000_000).setTempDir(cache)) } catch (_: InvalidPasswordException) { throw Shut() } catch (e: IOException) { throw IOException("This document is damaged", e) } catch (e: RuntimeException) { throw IOException("This document is damaged", e) }
    private inline fun <T> with(file: File, password: String? = null, use: (PDDocument) -> T): T = load(file, password).use { all -> try { use(all) } catch (e: RuntimeException) { throw IOException("This document cannot be changed", e) } }
    private fun PDDocument.write(to: File) { try { save(to) } catch (e: IOException) { to.delete(); throw e } }

    /** The page as it is seen: turned, and counted from the top left. */
    private class View(page: PDPage) {
        private val box: PDRectangle = page.cropBox; val turn = ((page.rotation % 360) + 360) % 360; private val aside = turn == 90 || turn == 270
        val wide = if (aside) box.height else box.width; val high = if (aside) box.width else box.height
        fun put(x: Float, y: Float): Pair<Float, Float> { val a = x * wide; val b = y * high; return when (turn) { 90 -> box.lowerLeftX + b to box.lowerLeftY + a; 180 -> box.upperRightX - a to box.lowerLeftY + b; 270 -> box.upperRightX - b to box.upperRightY - a; else -> box.lowerLeftX + a to box.upperRightY - b } }
        fun seen(x: Float, y: Float): Pair<Float, Float> { val (a, b) = when (turn) { 90 -> y - box.lowerLeftY to x - box.lowerLeftX; 180 -> box.upperRightX - x to y - box.lowerLeftY; 270 -> box.upperRightY - y to box.upperRightX - x; else -> x - box.lowerLeftX to box.upperRightY - y }; return a / wide to b / high }
        fun seen(r: PDRectangle): FloatArray { val (a, b) = seen(r.lowerLeftX, r.lowerLeftY); val (c, d) = seen(r.upperRightX, r.upperRightY); return floatArrayOf(minOf(a, c), minOf(b, d), abs(a - c), abs(b - d)) }
        /** Things drawn on a turned page stand upright for who reads it. */
        fun upright(x: Float, y: Float): Matrix { val (a, b) = put(x, y); return Matrix.getRotateInstance(Math.toRadians(turn.toDouble()), a, b) }
    }

    fun look(file: File, password: String? = null): About = with(file, password) { all -> About(all.numberOfPages, all.documentCatalog.acroForm?.fieldTree?.any { it is PDTextField || it is PDCheckBox || it is PDRadioButton || it is PDChoice } == true, all.isEncrypted) }

    // Words

    /** Pages are divided by a form feed. */
    fun text(file: File, password: String? = null, most: Int = 1_500_000): String = with(file, password) { all -> val out = StringBuilder(); val reader = PDFTextStripper(); for (page in 1..all.numberOfPages) { reader.startPage = page; reader.endPage = page; if (page > 1) out.append('\u000C'); if (out.length < most) out.append(try { reader.getText(all).trim() } catch (_: RuntimeException) { "" }) }; out.toString() }

    fun spots(file: File, page: Int, password: String? = null): List<Spot> = with(file, password) { all ->
        val sheet = all.getPage(page); val view = View(sheet); val out = ArrayList<Spot>()
        val reader = object : PDFTextStripper() {
            override fun writeString(text: String, places: List<TextPosition>) {
                var from = -1
                fun flush(to: Int) { if (from < 0) return; val part = places.subList(from, to); from = -1; val size = part.maxOf { maxOf(it.fontSizeInPt, it.heightDir) }
                    // The matrix is the place in the file itself, before the page is turned.
                    val a = part.first().textMatrix; val z = part.last().textMatrix; val wide = part.last().run { widthDirAdj }; val long = Math.hypot(a.scaleX.toDouble(), a.shearY.toDouble()).toFloat().coerceAtLeast(.001f); val ux = a.scaleX / long; val uy = a.shearY / long
                    val corners = listOf(-.24f, .82f).flatMap { up -> listOf(a.translateX to a.translateY, z.translateX + ux * wide to z.translateY + uy * wide).map { (x, y) -> view.seen(x - uy * size * up, y + ux * size * up) } }
                    val x = corners.minOf { it.first }; val y = corners.minOf { it.second }; out += Spot(part.joinToString("") { it.unicode.orEmpty() }, x, y, corners.maxOf { it.first } - x, corners.maxOf { it.second } - y) }
                places.forEachIndexed { i, it -> if (it.unicode.isNullOrBlank()) flush(i) else if (from < 0) from = i }; flush(places.size)
            }
        }
        // Words along the page are then found as words, however it is turned.
        sheet.rotation = 0; reader.startPage = page + 1; reader.endPage = page + 1; reader.sortByPosition = false; reader.getText(all); out.filter { it.x < 1 && it.y < 1 && it.x + it.wide > 0 && it.y + it.high > 0 }
    }

    /** Where pictures are on a page. A picture that fills the page is a scan, and that is paper. */
    fun pictures(file: File, page: Int, password: String? = null): List<Spot> = with(file, password) { all ->
        val sheet = all.getPage(page); val view = View(sheet); val out = ArrayList<Spot>()
        val eye = object : PDFStreamEngine() {
            init { addOperator(Concatenate()); addOperator(Save()); addOperator(Restore()); addOperator(SetMatrix()); addOperator(SetGraphicsStateParameters()) }
            override fun processOperator(operator: Operator, operands: List<COSBase>) {
                if (operator.name != "Do") return super.processOperator(operator, operands); val name = operands.firstOrNull() as? COSName ?: return; val it = resources?.getXObject(name)
                if (it is PDFormXObject) showForm(it) else if (it is PDImageXObject && !it.isStencil) { val m = graphicsState.currentTransformationMatrix; val corners = listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f).map { (x, y) -> m.transformPoint(x, y).let { p -> view.seen(p.x, p.y) } }; val x = corners.minOf { p -> p.first }; val y = corners.minOf { p -> p.second }; val wide = corners.maxOf { p -> p.first } - x; val high = corners.maxOf { p -> p.second } - y; if (wide * high in .001f.. .75f) out += Spot("", x, y, wide, high) }
            }
        }
        eye.processPage(sheet); out
    }

    /** The words of all pages as a text that fits a phone. [read] gives the words of a page that is only a picture. */
    fun doc(file: File, password: String? = null, title: String = "", read: (Int) -> String? = { null }): Doc = flow(text(file, password).split('\u000C').mapIndexed { i, it -> it.ifBlank { read(i).orEmpty() } }, title)

    // Marks

    private fun color(value: Int) = PDColor(floatArrayOf((value shr 16 and 255) / 255f, (value shr 8 and 255) / 255f, (value and 255) / 255f), PDDeviceRGB.INSTANCE)
    private fun rgb(base: COSBase?) = (base as? COSArray)?.takeIf { it.size() == 3 }?.toFloatArray()?.fold(255) { sum, it -> (sum shl 8) or Math.round(it * 255) } ?: -0x1000000
    private fun PDAnnotation.isOurs() = annotationName?.startsWith(OURS) == true
    private val PDAnnotation.isShown get() = subtype != "Link" && subtype != "Popup" && !isHidden && !isNoView

    fun marks(file: File, password: String? = null): List<Mark> = with(file, password) { all -> all.pages.flatMapIndexed { number, page -> val view = View(page); page.annotations.filter { it.isOurs() }.mapNotNull { mark(it, number, view) } } }
    private fun mark(it: PDAnnotation, number: Int, view: View): Mark? {
        val raw = it.cosObject; fun pairs(base: COSBase?) = (base as? COSArray)?.toFloatArray()?.toList().orEmpty().chunked(2).filter { p -> p.size == 2 }.map { (x, y) -> view.seen(x, y) }
        return when (it.subtype) {
            "Highlight" -> Mark(it.annotationName, number, Pen.Marker, rgb(raw.getDictionaryObject(COSName.C)), pairs(raw.getDictionaryObject(COSName.QUADPOINTS)).chunked(4).filter { q -> q.size == 4 }.map { q -> listOf(q.minOf { p -> p.first } to q.minOf { p -> p.second }, q.maxOf { p -> p.first } to q.maxOf { p -> p.second }) })
            "Ink" -> Mark(it.annotationName, number, Pen.Line, rgb(raw.getDictionaryObject(COSName.C)), (raw.getDictionaryObject(COSName.INKLIST) as? COSArray)?.map { line -> pairs(line) }.orEmpty())
            "Text" -> Mark(it.annotationName, number, Pen.Note, rgb(raw.getDictionaryObject(COSName.C)), listOf(listOf(view.seen(it.rectangle.lowerLeftX, it.rectangle.upperRightY))), it.contents.orEmpty())
            else -> null
        }
    }
    /** Writes the marks into the file, in place of the ones this app wrote before. Every reader of PDF files can show them. */
    fun mark(file: File, to: File, marks: List<Mark>, password: String? = null) = with(file, password) { all ->
        all.pages.forEachIndexed { number, page -> val mine = marks.filter { it.page == number }; val old = page.annotations; if (mine.isEmpty() && old.none { it.isOurs() }) return@forEachIndexed; page.annotations = old.filterNot { it.isOurs() } + mine.map { annotation(all, page, it) } }
        all.keepLock(password); all.write(to)
    }
    private fun annotation(all: PDDocument, page: PDPage, mark: Mark): PDAnnotation {
        val view = View(page); val raw = COSDictionary(); raw.setItem(COSName.TYPE, COSName.ANNOT); raw.setItem(COSName.SUBTYPE, COSName.getPDFName(when (mark.pen) { Pen.Marker -> "Highlight"; Pen.Line -> "Ink"; Pen.Note -> "Text" })); val points = mark.lines.map { line -> line.map { (x, y) -> view.put(x, y) } }; val thick = view.wide * THICK
        fun list(numbers: List<Float>) = COSArray().apply { for (n in numbers) add(COSFloat(n)) }
        val flat = points.flatten(); val edge = if (mark.pen == Pen.Line) thick else 0f
        val rect = if (mark.pen == Pen.Note) PDRectangle(flat[0].first, flat[0].second - 20, 20f, 20f) else PDRectangle(flat.minOf { it.first } - edge, flat.minOf { it.second } - edge, flat.maxOf { it.first } - flat.minOf { it.first } + 2 * edge, flat.maxOf { it.second } - flat.minOf { it.second } + 2 * edge)
        when (mark.pen) {
            Pen.Marker -> raw.setItem(COSName.QUADPOINTS, list(points.flatMap { p -> val l = minOf(p[0].first, p[1].first); val r = maxOf(p[0].first, p[1].first); val b = minOf(p[0].second, p[1].second); val t = maxOf(p[0].second, p[1].second); listOf(l, t, r, t, l, b, r, b) }))
            Pen.Line -> { raw.setItem(COSName.INKLIST, COSArray().apply { for (line in points) add(list(line.flatMap { listOf(it.first, it.second) })) }); raw.setItem(COSName.BS, COSDictionary().apply { setItem(COSName.W, COSFloat(thick)) }) }
            Pen.Note -> raw.setItem(COSName.NAME, COSName.getPDFName("Comment"))
        }
        val it = PDAnnotation.createAnnotation(raw); it.rectangle = rect; it.annotationName = mark.id; it.color = color(mark.color); it.isPrinted = true; if (mark.text.isNotEmpty()) it.contents = mark.text; it.page = page
        val look = PDAppearanceStream(all); look.bBox = rect; look.resources = PDResources()
        PDPageContentStream(all, look).use { pen -> when (mark.pen) {
            Pen.Marker -> { pen.setGraphicsStateParameters(com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState().apply { blendMode = com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode.MULTIPLY }); pen.setNonStrokingColor(color(mark.color)); for (p in points) { pen.addRect(minOf(p[0].first, p[1].first), minOf(p[0].second, p[1].second), abs(p[0].first - p[1].first), abs(p[0].second - p[1].second)); pen.fill() } }
            Pen.Line -> { pen.setStrokingColor(color(mark.color)); pen.draw(points, thick) }
            Pen.Note -> { pen.setNonStrokingColor(color(mark.color)); pen.addRect(rect.lowerLeftX, rect.lowerLeftY, 20f, 20f); pen.fill(); pen.setStrokingColor(color(-0xE8E7E3)); pen.draw(listOf(5f, 10f, 15f).map { y -> listOf(rect.lowerLeftX + 4 to rect.lowerLeftY + y, rect.lowerLeftX + 16 to rect.lowerLeftY + y) }, 1.5f) }
        } }
        it.appearance = PDAppearanceDictionary().apply { setNormalAppearance(look) }; return it
    }
    private fun PDPageContentStream.draw(lines: List<List<Pair<Float, Float>>>, thick: Float) { setLineWidth(thick); setLineCapStyle(1); setLineJoinStyle(1); for (line in lines) { line.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x, y) else lineTo(x, y) }; if (line.size == 1) lineTo(line[0].first + .1f, line[0].second); stroke() } }

    /** What the screen shows. Android 10 opens no passwords and draws neither forms nor notes, so then there is a copy with all of it drawn in. The marks of this app are left out: the screen draws them itself. */
    fun shown(file: File, password: String?, own: Boolean = false): File = with(file, password) { all ->
        val form = all.documentCatalog.acroForm; if (!all.isEncrypted && all.pages.none { page -> page.annotations.any { it.isShown || it.isOurs() } }) return file
        if (form != null) try { if (form.needAppearances) form.refreshAppearances() } catch (_: IOException) { } catch (_: RuntimeException) { }
        for (page in all.pages) { val each = page.annotations; val seen = each.filter { it.isShown && (if (own) it.subtype != "Text" else !it.isOurs()) && it.normalAppearanceStream != null }
            if (seen.isNotEmpty()) PDPageContentStream(all, page, PDPageContentStream.AppendMode.APPEND, true, true).use { pen -> for (it in seen) try { val look = it.normalAppearanceStream; val box = look.bBox ?: continue; val rect = it.rectangle ?: continue; val inside = box.transform(look.matrix).run { android.graphics.RectF().also { r -> computeBounds(r, true) } }; if (inside.width() <= 0 || inside.height() <= 0) continue
                pen.saveGraphicsState(); pen.transform(Matrix.getTranslateInstance(rect.lowerLeftX, rect.lowerLeftY)); pen.transform(Matrix.getScaleInstance(rect.width / inside.width(), rect.height / inside.height())); pen.transform(Matrix.getTranslateInstance(-inside.left, -minOf(inside.top, inside.bottom))); pen.drawForm(PDFormXObject(look.cosObject)); pen.restoreGraphicsState() } catch (_: IOException) { } }
            page.annotations = emptyList() }
        all.documentCatalog.acroForm = null; if (all.isEncrypted) all.isAllSecurityToBeRemoved = true
        cache.mkdirs(); File.createTempFile("shown", ".pdf", cache).also { all.write(it) }
    }

    // Forms

    fun fields(file: File, password: String? = null): List<Blank> = with(file, password) { all ->
        val form = all.documentCatalog.acroForm ?: return emptyList(); val pages = all.pages.toList(); val views = HashMap<Int, View>()
        form.fieldTree.flatMap { field -> if (field.isReadOnly) emptyList() else field.widgets.mapNotNull { w ->
            val number = pages.indexOfFirst { p -> p.cosObject === w.cosObject.getDictionaryObject(COSName.P) || p.cosObject.getCOSArray(COSName.ANNOTS)?.any { a -> (a as? com.tom_roush.pdfbox.cos.COSObject)?.`object` === w.cosObject || a === w.cosObject } == true }; if (number < 0 || w.isHidden) return@mapNotNull null
            val at = views.getOrPut(number) { View(pages[number]) }.seen(w.rectangle ?: return@mapNotNull null); fun blank(ask: Ask, value: String, all: List<String> = emptyList(), rows: Boolean = false, most: Int = 0) = Blank(field.fullyQualifiedName, number, at[0], at[1], at[2], at[3], ask, value, all, rows, most)
            val on = w.appearance?.normalAppearance?.takeIf { it.isSubDictionary }?.subDictionary?.keys?.map { it.name }?.firstOrNull { it != "Off" }
            when (field) { is PDTextField -> if (field.isPassword) null else blank(Ask.Text, field.value.orEmpty(), rows = field.isMultiline, most = maxOf(field.maxLen, 0)); is PDCheckBox -> blank(Ask.Tick, field.value.orEmpty(), listOf(on ?: field.onValue)); is PDRadioButton -> blank(Ask.Tick, field.value.orEmpty(), listOf(on ?: return@mapNotNull null)); is PDChoice -> blank(Ask.Pick, field.value.joinToString(), field.optionsDisplayValues); else -> null }
        } }
    }
    /** Writes into the lines of a form, and puts stamps on the pages. */
    fun fill(file: File, to: File, values: Map<String, String>, stamps: List<Stamp>, password: String? = null) = with(file, password) { all ->
        val form = all.documentCatalog.acroForm; if (form != null) for (field in form.fieldTree) { val value = values[field.fullyQualifiedName] ?: continue
            when (field) { is PDTextField -> if (plain(value)) field.value = value else drawn(all, form, field, value); is PDButton -> field.setValue(value.ifEmpty { "Off" }); is PDChoice -> field.setValue(field.optionsDisplayValues.indexOf(value).let { field.optionsExportValues.getOrNull(it) ?: value }) } }
        for ((number, some) in stamps.groupBy { it.page }) { val page = all.getPage(number); val view = View(page)
            PDPageContentStream(all, page, PDPageContentStream.AppendMode.APPEND, true, true).use { pen -> for (stamp in some) {
                pen.setStrokingColor(color(INK)); pen.setNonStrokingColor(color(INK)); fun inside(x: Float, y: Float) = view.put(stamp.x + x * stamp.wide, stamp.y + y * stamp.high)
                when { stamp.tick -> pen.draw(listOf(listOf(inside(.1f, .55f), inside(.4f, .85f), inside(.9f, .15f))), stamp.high * view.high * .13f)
                    stamp.lines.isNotEmpty() -> pen.draw(stamp.lines.map { line -> line.map { (x, y) -> inside(x, y) } }, stamp.wide * view.wide / 90)
                    stamp.text.isNotEmpty() -> { val rows = stamp.text.split('\n'); val row = stamp.high * view.high / rows.size; val at = view.upright(stamp.x, stamp.y)
                        if (plain(stamp.text)) rows.forEachIndexed { i, it -> pen.beginText(); pen.setFont(PDType1Font.HELVETICA, row * .8f); pen.setTextMatrix(Matrix.concatenate(at, Matrix.getTranslateInstance(0f, -row * (i + .78f)))); pen.showText(it); pen.endText() }
                        else { val picture = letters(rows, (row * 5).toInt().coerceIn(40, 160)); val h = row * rows.size; val w = h * picture.width / picture.height; pen.saveGraphicsState(); pen.transform(at); pen.drawImage(LosslessFactory.createFromImage(all, picture), 0f, -h, w, h); pen.restoreGraphicsState() } } }
            } } }
        all.keepLock(password); all.write(to)
    }
    /** Letters that the usual writing of every PDF reader has. */
    private fun plain(text: String) = text.all { it in ' '..'~' || it in '\u00A1'..'\u00FF' || it == '€' || it == '\n' }
    /** Greek and other letters become a sharp picture, because their shapes are not in the file. */
    private fun letters(rows: List<String>, high: Int): Bitmap { val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK; textSize = high * .8f; typeface = Typeface.SANS_SERIF }; val wide = rows.maxOf { brush.measureText(it) }.toInt().coerceIn(1, 4000); return Bitmap.createBitmap(wide, high * rows.size, Bitmap.Config.ARGB_8888).also { map -> val c = Canvas(map); rows.forEachIndexed { i, it -> c.drawText(it, 0f, high * (i + .78f), brush) } } }
    private fun drawn(all: PDDocument, form: PDAcroForm, field: PDTextField, value: String) {
        field.cosObject.setString(COSName.V, value); for (w in field.widgets) { val rect = w.rectangle ?: continue; val rows = value.split('\n'); val row = if (field.isMultiline) minOf(15f, rect.height / rows.size) else minOf(rect.height, 18f); val picture = letters(rows, (row * 5).toInt().coerceIn(40, 160)); val look = PDAppearanceStream(all); look.bBox = PDRectangle(rect.width, rect.height); look.resources = PDResources(); val h = row * rows.size; val by = minOf(1f, (rect.width - 4) / (h * picture.width / picture.height))
            PDPageContentStream(all, look).use { it.drawImage(LosslessFactory.createFromImage(all, picture), 2f, if (field.isMultiline) rect.height - h * by else (rect.height - h * by) / 2, h * picture.width / picture.height * by, h * by) }; w.appearance = PDAppearanceDictionary().apply { setNormalAppearance(look) } }
        form.needAppearances = false
    }

    // Pages

    /** The new file has these pages, in this order. */
    fun arrange(file: File, to: File, leaves: List<Leaf>, password: String? = null) = with(file, password) { all ->
        if (leaves.isEmpty()) throw IOException("One page has to stay"); val pages = all.pages.toList(); val gone = pages.indices - leaves.map { it.page }.toSet()
        if (gone.isNotEmpty()) all.documentCatalog.acroForm?.let { form -> val away = gone.flatMap { pages[it].annotations }.map { it.cosObject }.toSet(); form.fields = form.fields.filter { f -> f.widgets.none { it.cosObject in away } } }
        for (page in pages) all.removePage(page); for (leaf in leaves) { val page = pages[leaf.page]; page.rotation = ((page.rotation + leaf.turn) % 360 + 360) % 360; all.addPage(page) }
        // What pointed to pages that are gone.
        if (gone.isNotEmpty()) { all.documentCatalog.documentOutline = null; all.documentCatalog.cosObject.removeItem(COSName.getPDFName("OpenAction")); all.documentCatalog.cosObject.removeItem(COSName.getPDFName("StructTreeRoot")) }
        all.keepLock(password); all.write(to)
    }
    /** PDF files and pictures become one, in this order. */
    fun together(files: List<File>, to: File, open: (File) -> String? = { null }) {
        val ready = ArrayList<File>(); val made = ArrayList<File>(); cache.mkdirs()
        try {
            for (file in files) { val head = ByteArray(5); file.inputStream().use { it.read(head) }; if (String(head, Charsets.ISO_8859_1).startsWith("%PDF")) { if (look(file, open(file)).locked) { val free = File.createTempFile("part", ".pdf", cache); made += free; unlock(file, free, open(file).orEmpty()); ready += free } else ready += file } else { val page = File.createTempFile("part", ".pdf", cache); made += page; picture(file, page); ready += page } }
            val all = PDFMergerUtility(); all.acroFormMergeMode = PDFMergerUtility.AcroFormMergeMode.PDFBOX_LEGACY_MODE; for (file in ready) all.addSource(file); all.destinationFileName = to.path; try { all.mergeDocuments(MemoryUsageSetting.setupMixed(12_000_000).setTempDir(cache)) } catch (e: RuntimeException) { throw IOException("These cannot be put together", e) }
        } catch (e: IOException) { to.delete(); throw e } finally { for (file in made) file.delete() }
    }
    private fun picture(file: File, to: File) {
        val map = try { android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(file)) { decoder, info, _ -> val by = maxOf(info.size.width, info.size.height) / 2600; if (by > 1) decoder.setTargetSampleSize(by); decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE } } catch (e: IOException) { throw IOException("This picture cannot be read", e) }
        val out = java.io.ByteArrayOutputStream(); val white = if (map.hasAlpha()) Bitmap.createBitmap(map.width, map.height, Bitmap.Config.ARGB_8888).also { it.eraseColor(-1); Canvas(it).drawBitmap(map, 0f, 0f, null) } else map; white.compress(Bitmap.CompressFormat.JPEG, 88, out); Paper(to.outputStream()).use { it.add(out.toByteArray(), white.width, white.height) }
    }

    /** Large pictures inside become as sharp as a letter needs. */
    fun smaller(file: File, to: File, password: String? = null) = with(file, password) { all ->
        val done = HashMap<COSBase, PDImageXObject?>()
        fun go(res: PDResources?, deep: Int) { if (res == null || deep > 4) return; for (name in res.xObjectNames.toList()) { val it = try { res.getXObject(name) } catch (_: IOException) { continue }
            if (it is PDFormXObject) go(it.resources, deep + 1) else if (it is PDImageXObject) { val new = done.getOrPut(it.cosObject) { shrink(all, it) }; if (new != null) res.put(name, new) } } }
        for (page in all.pages) go(page.resources, 0); all.keepLock(password); all.write(to)
    }
    private fun shrink(all: PDDocument, it: PDImageXObject): PDImageXObject? { if (it.isStencil || it.softMask != null || it.width.toLong() * it.height < 200_000 || it.width.toLong() * it.height > 40_000_000) return null
        val map = try { it.image } catch (_: IOException) { null } catch (_: OutOfMemoryError) { null } ?: return null; val by = 1500f / maxOf(map.width, map.height); val small = if (by < 1) Bitmap.createScaledBitmap(map, (map.width * by).toInt().coerceAtLeast(1), (map.height * by).toInt().coerceAtLeast(1), true) else map
        small.setHasAlpha(false); val new = JPEGFactory.createFromImage(all, small, .55f); if (small !== map) small.recycle(); map.recycle(); return new.takeIf { n -> n.cosObject.length < it.cosObject.length } }

    fun lock(file: File, to: File, password: String, old: String? = null) = with(file, old) { all -> if (all.isEncrypted) all.isAllSecurityToBeRemoved = true; all.protect(policy(password)); all.write(to) }
    private fun policy(password: String) = StandardProtectionPolicy(password, password, AccessPermission()).apply { encryptionKeyLength = 256; isPreferAES = true }
    /** A file with a password keeps it when something in it changes. */
    private fun PDDocument.keepLock(password: String?) { if (isEncrypted) { isAllSecurityToBeRemoved = true; if (!password.isNullOrEmpty()) protect(policy(password)) } }
    fun unlock(file: File, to: File, password: String) = with(file, password) { all -> all.isAllSecurityToBeRemoved = true; all.write(to) }
    /** Without who made it, when and with what. */
    fun bare(file: File, to: File, password: String? = null) = with(file, password) { all -> all.documentInformation = PDDocumentInformation(); all.documentCatalog.metadata = null; for (page in all.pages) page.cosObject.removeItem(COSName.METADATA); all.documentCatalog.cosObject.removeItem(COSName.getPDFName("PieceInfo")); all.keepLock(password); all.write(to) }

    companion object {
        /** The marks that belong to this app start like this. */ const val OURS = "yiu-"
        /** How thick a line is, as a part of the page. */ const val THICK = .004f
        const val INK = -0xE4D095 // dark blue, like a pen

        /** Joins the rows of pages to sentences. */
        fun flow(pages: List<String>, title: String = ""): Doc {
            val pieces = ArrayList<Piece>(); val starts = ArrayList<Int>()
            for (page in pages) { starts += pieces.size; val rows = page.lines().map { it.trim() }; val long = rows.map { it.length }.sorted().let { it.getOrElse(it.size * 9 / 10) { 0 } }; val now = StringBuilder(); fun flush() { if (now.isNotEmpty()) pieces += Words(now.toString()); now.setLength(0) }
                var before = 0; for (row in rows) { if (row.isEmpty()) { flush(); continue }
                    if (now.endsWith('-') && now.length > 1 && now[now.length - 2].isLetter() && row[0].isLowerCase()) now.setLength(now.length - 1) else if (now.isNotEmpty()) { if (row[0].isUpperCase() && (now.last() in ".:!?;" || before < long * .6f) || Regex("^([-•–*]|\\d+[.)])\\s").containsMatchIn(row) || before < long * .5f && now.last() in ".:!?") flush() else now.append(' ') }
                    now.append(row); before = row.length }
                flush() }
            return Doc(pieces, title, starts = starts)
        }
    }
}
