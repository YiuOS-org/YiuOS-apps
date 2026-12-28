package org.yiuos.gallery

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Movie
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.yiuos.shared.Towns
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LogicTest {
    private val zone = ZoneId.of("Europe/Athens"); private val today = LocalDate.of(2026, 12, 27)
    private fun at(day: LocalDate, hour: Int = 9, minute: Int = 0) = day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    private fun photo(name: String, day: LocalDate = today, hour: Int = 9, folder: String = "DCIM/Camera", minute: Int = 0) = Photo("/sdcard/$folder/$name", at(day, hour, minute), 3_000_000, 4000, 3000)

    @Test fun sortsIntoDays() {
        val a = photo("a.jpg"); val b = photo("b.jpg", hour = 8); val c = photo("c.jpg", today.minusDays(1)); val d = photo("d.jpg", LocalDate.of(2025, 3, 1))
        val seen = mapOf(a.path to Seen(town = "Athens"), b.path to Seen(town = "Athens"), c.path to Seen(town = "Naxos")); val days = Sort.days(listOf(c, a, d, b), seen, zone)
        assertEquals(listOf(listOf(a, b), listOf(c), listOf(d)), days.map { it.photos }); assertEquals(listOf("Athens", "Naxos", ""), days.map { it.town }); assertEquals(listOf("Today", "Yesterday", "Saturday 1 March 2025"), days.map { Sort.say(it.date, today) }); assertEquals("Friday 25 December", Sort.say(LocalDate.of(2026, 12, 25), today))
    }

    @Test fun remembers() {
        val old = List(4) { photo("o$it.jpg", LocalDate.of(2025, 12, 27), it + 8) }; val new = List(9) { photo("n$it.jpg", today.minusDays(it.toLong())) }; val trip = List(12) { photo("t$it.jpg", LocalDate.of(2026, 11, 7), it + 8) }
        val seen = trip.associate { it.path to Seen(town = "Naxos", hash = it.at) } + new.associate { it.path to Seen(town = "Athens", hash = it.at * 31) } + List(30) { photo("h$it.jpg", LocalDate.of(2026, 5, 7), it % 20) }.associate { it.path to Seen(town = "Athens") }
        val all = Sort.memories(old + new + trip, seen, setOf(new[3].path), today, zone)
        assertEquals(listOf("One year ago", "Best of December", "Naxos"), all.map { it.name }); assertEquals(4, all[0].photos.size); assertEquals("favourites come first", new[3], all[1].photos[0]); assertEquals(emptyList<Memory>(), Sort.memories(new.take(2), emptyMap(), emptySet(), today, zone))
    }

    @Test fun findsByWords() {
        val a = photo("a.jpg"); val b = photo("b.jpg", LocalDate.of(2026, 8, 3), folder = "Pictures/Summer in Naxos"); val c = photo("c.mp4").copy(video = true)
        val seen = mapOf(a.path to Seen(town = "Athens", color = "Blue", things = listOf("Sea")), b.path to Seen(town = "Náxos", things = listOf("Dog")), c.path to Seen()); val names = mapOf(b.path to listOf("Μαρία"))
        fun find(words: String, color: String = "") = Sort.find(listOf(a, b, c), words, color, seen, setOf(a.path), names, zone).map { it.name }
        assertEquals(listOf("b.jpg"), find("naxos august")); assertEquals(listOf("a.jpg"), find("sea")); assertEquals(listOf("a.jpg"), find("", "Blue")); assertEquals(listOf("c.mp4"), find("video")); assertEquals(listOf("b.jpg"), find("μαρια")); assertEquals(listOf("a.jpg"), find("favourite athens")); assertEquals(emptyList<String>(), find("sea august")); assertEquals(listOf("a.jpg", "c.mp4"), find("2026 december"))
        assertEquals(listOf("b.jpg"), find("dogs"))
    }

    private fun pixels(w: Int, h: Int, color: (Int, Int) -> Int) = IntArray(w * h) { color(it % w, it / w) }
    @Test fun looksAtAPhoto() {
        assertEquals("Blue", Look.color(pixels(32, 32) { x, _ -> Color.rgb(20, 90, 150 + x) })); assertEquals("Orange", Look.color(pixels(32, 32) { _, y -> Color.rgb(230, 120 + y, 50) })); assertEquals("Green", Look.color(pixels(32, 32) { _, _ -> Color.rgb(60, 140, 90) })); assertEquals("", Look.color(pixels(32, 32) { x, _ -> Color.rgb(x * 7, x * 7, x * 7) }))
        val edges = pixels(256, 256) { x, y -> if ((x / 9 + y / 9) % 2 == 0) Color.WHITE else Color.BLACK }; val soft = pixels(256, 256) { x, y -> val v = (128 + 60 * sin(x / 40.0) * cos(y / 40.0)).toInt(); Color.rgb(v, v, v) }
        assertTrue(Look.sharp(edges, 256, 256) > Look.SOFT); assertTrue(Look.sharp(soft, 256, 256) < Look.SOFT); assertTrue(Look.dark(pixels(8, 8) { _, _ -> Color.rgb(20, 20, 40) })); assertFalse(Look.dark(edges))
        val one = Look.hash(soft, 256, 256); val lighter = Look.hash(pixels(256, 256) { x, y -> val v = (140 + 60 * sin(x / 40.0) * cos(y / 40.0)).toInt(); Color.rgb(v, v, v) }, 256, 256); assertTrue(java.lang.Long.bitCount(one xor lighter) <= 4); assertTrue(java.lang.Long.bitCount(one xor Look.hash(pixels(256, 256) { x, y -> val v = (128 + 60 * cos(x / 17.0) * sin(y / 23.0)).toInt(); Color.rgb(v, v, v) }, 256, 256)) > 12)
    }

    @Test fun findsWhatCanGo() {
        val a = photo("a.jpg"); val b = photo("b.jpg", minute = 1); val c = photo("c.jpg", minute = 2); val far = photo("far.jpg", today.minusDays(200)); val soft = photo("soft.jpg", hour = 12); val big = photo("big.mp4").copy(video = true, size = 300_000_000); val shot = photo("Screenshot_1.png", today.minusDays(60), folder = "Pictures/Screenshots"); val new = photo("Screenshot_2.png", folder = "Pictures/Screenshots")
        val seen = mapOf(a.path to Seen(hash = 0b1111, sharp = 100f), b.path to Seen(hash = 0b1110, sharp = 300f), c.path to Seen(hash = 0b0111, sharp = 200f), far.path to Seen(hash = 0b11111, sharp = 100f), soft.path to Seen(hash = -1L, sharp = 1f), shot.path to Seen(hash = 0xF0F0F0F0F0, sharp = 1f))
        val mess = Sort.mess(listOf(a, b, c, far, soft, big, shot, new), seen, setOf(c.path), at(today, 13)); assertEquals("the sharpest and the favourites stay, and so does the one from another day", listOf(a), mess[Mess.Same]); assertEquals(listOf(soft), mess[Mess.Soft]); assertEquals(listOf(big), mess[Mess.Big]); assertEquals(listOf(shot), mess[Mess.Shots])
    }

    private fun face(photo: String, angle: Double, vararg other: Pair<Int, Double>) = FloatArray(128).also { it[0] = cos(angle).toFloat(); it[1] = sin(angle).toFloat(); for ((at, v) in other) it[at] = v.toFloat(); val long = sqrt(it.sumOf { v -> (v * v).toDouble() }).toFloat(); for (i in it.indices) it[i] /= long }.let { Face(photo = photo, box = Box(0f, 0f, .2f, .2f), sign = it) }
    @Test fun knowsPeopleAgain() {
        val people = People(); val maria = List(4) { people.add(face("m$it", .1 * it)) }; val nikos = List(3) { people.add(face("n$it", 0.0, 0 to 0.0, 1 to 0.0, 5 to 1.0, 6 to .1 * it)) }
        assertEquals(1, maria.map { it.person }.toSet().size); assertEquals(1, nikos.map { it.person }.toSet().size); assertNotEquals(maria[0].person, nikos[0].person); assertEquals(listOf(4, 3), people.all().map { it.second.size })
        people.name(maria[0].person, "Maria", "content://contacts/7"); assertEquals("Maria", people.all()[0].first.name)
        people.not(maria[3]); assertNotEquals(maria[0].person, maria[3].person); val more = people.add(face("m9", .05)); assertEquals("stays with Maria", maria[0].person, more.person)
        people.join(maria[3].person, nikos[0].person); assertEquals(maria[3].person, nikos[1].person); assertEquals(2, people.all().size)
        people.gone(setOf("n0", "n1", "n2", "m3")); assertEquals(listOf("Maria"), people.all().map { it.first.name })
        val again = People.from(people.json(), people.faces); assertEquals("Maria", again.all()[0].first.name); assertEquals("content://contacts/7", again.all()[0].first.link); assertEquals(maria[0].person, again.add(face("m10", .15)).person); assertEquals("a new one gets a new number", again.add(face("x", 0.0, 0 to 0.0, 9 to 1.0)).person, (again.people.keys.maxOrNull()))
    }

    @Test fun readsWhereFacesAre() {
        val out = Faces.STEPS.associateWith { step -> val n = (640 / step) * (640 / step); listOf(FloatArray(n), FloatArray(n), FloatArray(n * 4), FloatArray(n * 10)) }
        val (score, sure, box, points) = out.getValue(16); val at = 10 * 40 + 20; score[at] = .9f; sure[at] = .95f; box[at * 4] = .5f; box[at * 4 + 1] = .5f; box[at * 4 + 2] = Math.log(10.0).toFloat(); box[at * 4 + 3] = Math.log(12.0).toFloat(); for (i in 0..9) points[at * 10 + i] = .25f * i
        score[at + 1] = .8f; sure[at + 1] = .8f; box[(at + 1) * 4] = -.5f; box[(at + 1) * 4 + 1] = .5f; box[(at + 1) * 4 + 2] = Math.log(10.0).toFloat(); box[(at + 1) * 4 + 3] = Math.log(12.0).toFloat()
        val found = Faces.read(out).single(); assertEquals("the same face is not counted twice", listOf(20.5f * 16 - 80, 10.5f * 16 - 96, 160f, 192f), found.box.toList()); assertEquals(20f * 16, found.points[0], .01f); assertEquals(10.25f * 16, found.points[1], .01f)
        val turned = FloatArray(10); for (i in 0..4) { val x = Faces.GOAL[i * 2]; val y = Faces.GOAL[i * 2 + 1]; turned[i * 2] = 3 * y + 5; turned[i * 2 + 1] = -3 * x + 9 }
        val m = Faces.straight(turned); for (i in 0..4) { val x = turned[i * 2]; val y = turned[i * 2 + 1]; assertEquals(Faces.GOAL[i * 2], m[0] * x - m[1] * y + m[2], .01f); assertEquals(Faces.GOAL[i * 2 + 1], m[1] * x + m[0] * y + m[3], .01f) }
    }

    @Test fun knowsPlaces() {
        val towns = Towns { File("../shared/towns/towns.bin").inputStream() }; assertEquals("Naxos", towns.near(37.103, 25.377)); assertEquals("Athens", towns.near(37.976, 23.726)); assertEquals("Paris", towns.near(48.858, 2.295)); assertEquals("nothing is near in the sea", "", towns.near(34.0, 19.0)); assertEquals("", towns.near(0.0, 0.0))
    }

    @Test fun givesOnlyWhatIsAskedFor() {
        fun fits(kind: String, vararg types: String) = Sort.fits(types.toList(), kind, kind.startsWith("video"))
        assertTrue(fits("image/jpeg", "image/*")); assertFalse(fits("video/mp4", "image/*")); assertFalse(fits("image/png", "image/jpeg")); assertTrue(fits("video/mp4", "image/*", "video/*")); assertTrue(fits("video/mp4", "*/*")); assertTrue(fits("video/mp4"))
        assertTrue(fits("image/png", "vnd.android.cursor.dir/image")); assertFalse(fits("image/png", "vnd.android.cursor.dir/video"))
    }
    private fun picture(w: Int, h: Int, color: (Int, Int) -> Int) = Bitmap.createBitmap(pixels(w, h, color), w, h, Bitmap.Config.ARGB_8888)
    private fun near(a: Int, b: Int) = abs(Color.red(a) - Color.red(b)) < 6 && abs(Color.green(a) - Color.green(b)) < 6 && abs(Color.blue(a) - Color.blue(b)) < 6
    @Test fun changesTheLight() {
        val gray = pixels(4, 4) { _, _ -> Color.rgb(100, 100, 100) }; assertArrayEquals("nothing changed, nothing touched", gray, Edit.light(gray.copyOf(), 4, 4, Recipe()))
        fun one(name: String, value: Int, color: Int = Color.rgb(100, 100, 100)) = Edit.light(IntArray(16) { color }, 4, 4, Recipe(light = mapOf(name to value)))[5]
        assertTrue(Color.red(one("Brightness", 30)) > 110); assertTrue(Color.red(one("Contrast", 40)) < 100); assertTrue(Color.red(one("Shadows", 50, Color.rgb(30, 30, 30))) > 40); assertTrue(abs(Color.red(one("Shadows", 50, Color.rgb(240, 240, 240))) - 240) < 5)
        one("Warmth", 50).let { assertTrue(Color.red(it) > Color.blue(it)) }; one("Colour", -50, Color.rgb(200, 100, 100)).let { assertTrue(abs(Color.red(it) - Color.green(it)) < 3) }; Edit.light(IntArray(4) { Color.rgb(200, 40, 40) }, 2, 2, Recipe(look = "Black"))[0].let { assertEquals(Color.red(it), Color.blue(it)) }
        val auto = Edit.auto(pixels(64, 64) { x, _ -> Color.rgb(60 + x, 60 + x, 60 + x) }); assertTrue(auto.getValue("Contrast") > 0); assertTrue(auto.getValue("Brightness") > 0)
    }
    @Test fun turnsAndCrops() {
        val source = picture(40, 20) { x, y -> if (x < 20) if (y < 10) Color.RED else Color.GREEN else Color.BLUE }
        val turned = Edit.make(source, Recipe(turns = 1)); assertEquals(20 to 40, turned.width to turned.height); assertEquals("a quarter to the right brings the left up", Color.GREEN, turned.getPixel(3, 3)); assertEquals(Color.RED, turned.getPixel(16, 3)); assertEquals(Color.BLUE, turned.getPixel(10, 30))
        assertEquals(Color.BLUE, Edit.make(source, Recipe(mirror = true)).getPixel(3, 3)); val part = Edit.make(source, Recipe(crop = Box(.5f, 0f, 1f, 1f))); assertEquals(20 to 20, part.width to part.height); assertEquals(Color.BLUE, part.getPixel(1, 1))
        val recipe = Recipe(turns = 1, mirror = true, crop = Box(.1f, .2f, .9f, .8f)); val there = recipe.to(.3f, .6f); val back = recipe.back(there.first, there.second); assertEquals(.3f, back.first, .001f); assertEquals(.6f, back.second, .001f)
        assertEquals("16:9 fits the photo", Box(0f, .125f, 1f, .875f), Edit.fit(4000f / 3000f, 16f / 9f))
    }
    @Test fun drawsOnIt() {
        val source = picture(200, 200) { x, y -> if ((x + y) % 2 == 0) Color.WHITE else Color.BLACK }
        val out = Edit.make(source, Recipe(marks = listOf(Mark.Line(listOf(.1f to .5f, .9f to .5f), Color.RED, .05f), Mark.Blur(listOf(.1f to .1f, .9f to .1f), .1f), Mark.Words("Hi", .5f, .8f, Color.GREEN, .1f)))); assertTrue(near(Color.RED, out.getPixel(100, 100))); val soft = Color.red(out.getPixel(100, 20)); assertTrue("$soft", soft in 60..195); assertTrue((0 until 200).any { x -> (140 until 180).any { y -> near(Color.GREEN, out.getPixel(x, y)) } }); assertTrue(near(Color.WHITE, out.getPixel(4, 196)))
        val turned = Edit.make(source, Recipe(turns = 1, marks = listOf(Mark.Line(listOf(.1f to .2f, .9f to .2f), Color.RED, .05f)))); assertTrue("what was drawn turns too", near(Color.RED, turned.getPixel(160, 100)))
    }

    @Suppress("DEPRECATION") @Test fun makesAMovingPicture() {
        val out = ByteArrayOutputStream(); Gif(out, 60, 40).use { gif -> gif.add(picture(60, 40) { x, y -> Color.rgb(x * 4, y * 6, 120) }, 200); gif.add(picture(60, 40) { _, _ -> Color.rgb(250, 40, 40) }, 200) }
        val bytes = out.toByteArray(); assertEquals("GIF89a", bytes.copyOf(6).decodeToString()); val first = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size); assertEquals(60 to 40, first.width to first.height)
        for ((x, y) in listOf(5 to 5, 50 to 30, 30 to 20)) { val c = first.getPixel(x, y); assertTrue("$x $y ${Color.red(c)} ${Color.green(c)}", abs(Color.red(c) - x * 4) < 24 && abs(Color.green(c) - y * 6) < 24 && abs(Color.blue(c) - 120) < 24) }
        File("build/moving.gif").writeBytes(bytes)
    }
    @Test fun putsPhotosTogether() {
        val all = listOf(Color.RED, Color.GREEN, Color.BLUE).map { c -> picture(40, 30) { _, _ -> c } }; val one = Together.make(all, 600); assertEquals(600, one.width); val seen = HashSet<Int>(); for (y in 0 until one.height step 20) for (x in 0 until one.width step 20) seen += one.getPixel(x, y); assertTrue(seen.containsAll(listOf(Color.RED, Color.GREEN, Color.BLUE, Color.WHITE)))
        for (count in 1..9) { val boxes = Together.boxes(count); assertEquals(count, boxes.size); assertEquals("they fill it", 1f, boxes.map { (it.right - it.left) * (it.bottom - it.top) }.sum(), .001f) }
    }

    @Test fun namesThings() {
        fun of(vararg which: Pair<Int, Float>) = Things.read(FloatArray(1000).also { for ((at, v) in which) it[at] = v })
        assertEquals(listOf("Sea"), of(978 to 14f)); assertEquals("two kinds of dog are still a dog", setOf("Dog", "Animal"), of(207 to 12f, 208 to 12f).toSet()); assertEquals("nothing when it is not sure", emptyList<String>(), of(*(500..560).map { it to 6f }.toTypedArray()))
    }
}
