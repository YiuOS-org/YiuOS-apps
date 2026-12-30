package org.yiuos.gallery

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.yiuos.shared.Locker
import org.yiuos.shared.Safe
import org.yiuos.shared.disk.Place
import org.yiuos.shared.disk.PlainDisk
import java.io.File
import java.nio.file.Files
import java.time.ZoneId

/** A phone with real files in a folder that is thrown away. What a photo shows is written in its file: town|colour|things|hash|sharp|faces. */
class Fake(val now: () -> Long = { 1_798_000_000_000L }) : Phone {
    val context: Application = ApplicationProvider.getApplicationContext(); val root: File = Files.createTempDirectory("phone").toFile(); val home: File = Files.createTempDirectory("home").toFile(); val said = ArrayList<String>(); var looks = 0; var allowed = true; val sent = ArrayList<List<String>>()
    override fun places() = listOf(Place("This phone", root.path, 9_600_000_000, 32_000_000_000, true))
    override fun photos() = root.walkTopDown().onEnter { !it.name.startsWith(".") }.filter { it.extension in setOf("jpg", "png", "mp4", "heic") }.map { Photo(it.path, it.lastModified(), if (it.extension == "mp4") 200_000_000 else it.length() * 10_000, 4000, 3000, it.extension == "mp4", if (it.extension == "mp4") 12_000 else 0) }.toList()
    override fun look(photo: Photo, faces: Boolean): Looked? {
        looks++; val parts = File(photo.path).readText().split('|'); if (parts.size < 6) return null
        return Looked(Seen(parts[0], parts[1], parts[2].split(',').filter { it.isNotEmpty() }, parts[3].toLong(), parts[4].toFloat()), if (!faces) emptyList() else parts[5].trim().split(',').filter { it.isNotEmpty() }.map { n -> Face(photo.path, Box(.1f, .1f, .3f, .4f), FloatArray(128).also { it[n.toInt()] = 1f }) })
    }
    override fun changed(paths: List<String>) = Unit
    override fun write(from: String, to: String, recipe: Recipe) { File(to).writeText(File(from).readText() + "+" + recipe.look) }
    override fun place(path: String) { File(path).writeText("|" + File(path).readText().substringAfter('|')) }
    override fun date(path: String, at: Long) { File(path).setLastModified(at) }
    val safe = object : Safe { override fun close(text: String) = text.reversed(); override fun open(text: String) = text.reversed() }
    fun model() = GalleryModel(PlainDisk(), this, Index(context, File(home, "seen.db").path), Locker(File(home, "locked"), safe, now), home, CoroutineScope(Dispatchers.Unconfined + Job()), Dispatchers.Unconfined, now, ZoneId.of("Europe/Athens")) { said += it }
    fun put(path: String, text: String = "Athens|Blue|Sea|1|200|", at: Long = now() - 1000) = File(root, path).apply { parentFile!!.mkdirs(); writeText(text); setLastModified(at) }.path
    fun clear() { root.deleteRecursively(); home.deleteRecursively() }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class ModelTest {
    private var now = 1_798_000_000_000L; private val phone by lazy { Fake { now } }; private val day = 86_400_000L
    private lateinit var coast: String; private lateinit var isle: String; private lateinit var film: String; private lateinit var shot: String
    @Before fun start() { coast = phone.put("DCIM/Camera/Coast.jpg", "Athens|Blue|Sea|1|200|1", now - 1000); isle = phone.put("Pictures/Summer in Naxos/Isle.jpg", "Naxos|Blue|Sea,Boat|999999|200|1,2", now - 100 * day); film = phone.put("DCIM/Camera/Film.mp4", "Athens|Green||77777777|200|", now - 2000); shot = phone.put("Pictures/Screenshots/Shot.png", "||||", now - 3000) }
    @After fun end() = phone.clear()
    private fun ready() = phone.model().apply { look() }

    @Test fun showsAlbums() {
        val model = ready(); assertEquals(listOf("Camera", "Videos", "Screenshots", "Summer in Naxos"), model.albums.map { it.name }); assertEquals(listOf(2, 1, 1, 1), model.albums.map { it.photos.size }); assertEquals("today, and one 100 days ago", 2, model.days.size)
        model.like(listOf(coast)); assertEquals("Favourites", model.albums[1].name); assertTrue(coast in model.liked); model.like(listOf(coast)); assertFalse(coast in model.liked); model.like(listOf(coast)); model.set { copy(hidden = setOf(File(shot).parent)) }; assertFalse(model.albums.any { it.name == "Screenshots" }); assertFalse(model.shown.any { it.path == shot }); assertEquals(1, model.allAlbums.count { it.name == "Screenshots" })
        assertTrue(coast in phone.model().liked)
    }
    @Test fun looksOnlyOnce() {
        val model = ready(); val first = phone.looks; assertTrue(first >= 3); model.look(); assertEquals("only what could not be read is tried in the next start", first, phone.looks); assertEquals("Naxos", model.seen[isle]?.town); assertEquals(first, phone.looks)
        phone.put("DCIM/Camera/Coast.jpg", "Paris|Blue|Sea|1|200|1|changed", now + 5000); model.look(); assertEquals("Paris", model.seen[coast]?.town); assertEquals(listOf("Naxos", "Paris").sorted(), model.towns.map { it.name }.sorted().filter { it != "Athens" })
    }
    @Test fun findsPeopleOnlyWhenAsked() {
        val model = ready(); assertTrue(model.faces.all().isEmpty()); model.people(true); assertEquals(listOf(2, 1), model.faces.all().map { it.second.size }); val first = model.faces.all()[0].first.id
        model.name(first, "Maria", "content://contact/1"); assertEquals(setOf(coast, isle), model.photosOf("*person $first").map { it.path }.toSet()); assertEquals(2, runBlocking { model.find("maria", "") }.size); assertEquals(1, runBlocking { model.find("maria boat", "") }.size)
        val again = ready(); assertEquals("Maria", again.faces.all()[0].first.name); assertEquals("content://contact/1", again.faces.all()[0].first.link)
        again.people(false); assertTrue("switched off means forgotten", again.faces.all().isEmpty()); assertTrue(ready().faces.all().isEmpty())
    }
    @Test fun binsAndBringsBack() {
        val model = ready(); model.like(listOf(coast)); model.delete(listOf(coast, film)) {}; assertFalse(File(coast).exists()); assertEquals(2, model.bin.size); assertFalse(model.photos.any { it.path == coast }); assertEquals(30, model.daysLeft(model.bin[0])); model.back(model.bin.filter { it.from == coast }); assertTrue(File(coast).exists()); assertTrue("is still a favourite", coast in model.liked); assertTrue(model.photos.any { it.path == coast })
        model.empty(); assertTrue(model.bin.isEmpty()); assertFalse(File(film).exists())
    }
    @Test fun ignoresOtherThingsInTheBin() { val paper = phone.put("Download/Paper.pdf", "x"); val model = ready(); org.yiuos.shared.disk.Bin(PlainDisk(), { listOf(phone.root.path) }) { now }.put(listOf(paper)); model.delete(listOf(coast)) {}; assertEquals(listOf(coast), model.bin.map { it.from }); model.empty(); assertEquals("Files' things stay", 1, org.yiuos.shared.disk.Bin(PlainDisk(), { listOf(phone.root.path) }) { now }.list().size) }
    @Test fun keepsTheOriginal() {
        val model = ready(); val before = File(coast).readText(); val at = File(coast).lastModified(); model.save(model.photo(coast)!!, Recipe(look = "Warm")); assertEquals("$before+Warm", File(coast).readText()); assertEquals("keeps its day", at, File(coast).lastModified()); assertTrue(model.edited(coast))
        model.save(model.photo(coast)!!, Recipe(look = "Cool")); assertEquals("$before+Warm+Cool", File(coast).readText()); model.original(coast); assertEquals(before, File(coast).readText()); assertFalse(model.edited(coast)); assertTrue("nothing is left behind", File(phone.root, "Pictures/.yiu-originals").listFiles().orEmpty().isEmpty())
        val live = phone.put("DCIM/Camera/Live.heic", "Athens|Blue|Sea|1|200|"); model.look(); var new = ""; model.save(model.photo(live)!!, Recipe(look = "Warm")) { new = it }; assertTrue("a format that cannot be written gets a copy", new.endsWith("Live.jpg")); assertFalse(File(live).readText().contains("Warm"))
    }
    @Test fun theOriginalMovesAlong() {
        val model = ready(); val before = File(coast).readText(); model.save(model.photo(coast)!!, Recipe(look = "Warm")); model.like(listOf(coast)); model.move(listOf(coast), "Trip", false); val new = "${phone.root}/Pictures/Trip/Coast.jpg"; assertTrue(File(new).exists()); assertTrue(new in model.liked); assertTrue(model.edited(new)); assertEquals("Athens", model.seen[new]?.town)
        model.rename(model.photo(new)!!, "Beach"); val last = "${phone.root}/Pictures/Trip/Beach.jpg"; assertTrue(last in model.liked); model.original(last); assertEquals(before, File(last).readText())
    }
    @Test fun looksAfterAlbums() {
        val model = ready(); model.move(listOf(coast), "Trip", true); assertTrue("a copy stays", File(coast).exists()); assertEquals("Trip", model.albums.first { it.photos.any { p -> p.path.contains("Trip") } }.name); model.renameAlbum(File(isle).parent, "Naxos"); assertTrue(File(phone.root, "Pictures/Naxos/Isle.jpg").exists()); assertEquals("Naxos", model.albums.first { it.key.endsWith("/Naxos") }.name)
        model.move(listOf(coast), "../x", false); assertFalse(File(phone.root, "x").exists())
    }
    @Test fun changesFacts() { val model = ready(); model.noPlace(model.photo(coast)!!); assertEquals("", model.seen[coast]?.town); model.date(model.photo(coast)!!, now - 9 * day); assertEquals(now - 9 * day, model.photo(coast)!!.at) }
    @Test fun locks() {
        val model = ready(); model.lock(listOf(coast)); assertEquals("waits for the PIN", listOf(coast), model.toLock); model.locker.pin("2468"); model.lock(); assertFalse(File(coast).exists()); assertEquals(listOf("Coast.jpg"), model.locker.all.map { it.name }); assertFalse(model.photos.any { it.path == coast }); assertNull("nothing about it stays outside", model.seen[coast])
        model.unlock(model.locker.all[0]); assertTrue(File(coast).exists()); assertTrue(model.locker.all.isEmpty())
    }
    @Test fun lockingAnEditedPhotoTakesTheOriginalToo() { val model = ready(); model.save(model.photo(coast)!!, Recipe(look = "Warm")); model.locker.pin("2468"); model.lock(listOf(coast)); assertTrue(File(phone.root, "Pictures/.yiu-originals").listFiles().orEmpty().isEmpty()); assertFalse(phone.root.walkTopDown().any { it.isFile && it.readText().contains("Coast") }) }
    @Test fun findsWhatCanGo() { for (i in 1..3) phone.put("DCIM/Camera/Same$i.jpg", "Athens|Blue|Sea|1|${i * 100}|", now - 1000 - i); val model = ready(); assertEquals(3, model.mess.getValue(Mess.Same).size); assertEquals(listOf(film), model.mess.getValue(Mess.Big).map { it.path }) }
    @Test fun remembersItsSettings() { val model = phone.model(); model.set { copy(memories = false, slide = 8, move = "Fade", place = false) }; phone.model().options.let { assertFalse(it.memories); assertEquals(8, it.slide); assertEquals("Fade", it.move); assertFalse(it.place) } }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class MakeTest {
    private val phone = Fake(); @After fun end() = phone.clear()
    @Test fun keepsWhatIsReady() { phone.put("DCIM/Camera/a.jpg"); val model = phone.model().apply { look() }; var part = 0f; model.make("Making", "Pictures/Gallery", "New.jpg", "Ready") { to, tell -> tell(.5f); part = model.task!!.part; File(to).writeText("||||1|") }; assertEquals(.5f, part); assertNull(model.task); assertEquals("Ready", phone.said.last()); assertNotNull(model.photo("${phone.root}/Pictures/Gallery/New.jpg")) }
    /** A long video takes minutes. Nobody should find half of it in the album. */
    @Test fun showsNothingBeforeItIsReady() { val model = phone.model().apply { look() }; val target = File(phone.root, "Pictures/Gallery/New.jpg"); var early = true; var half = ""; model.make("Making", "Pictures/Gallery", "New.jpg", "Ready") { to, _ -> File(to).writeText("||||1|"); early = target.exists(); half = to }; assertFalse(early); assertTrue(File(half).name.startsWith(".") && half.endsWith(".jpg")); assertTrue(target.exists()); assertEquals(1, target.parentFile!!.list()!!.size) }
    @Test fun leavesNothingHalfDone() { val model = phone.model().apply { look() }; model.make("Making", "Pictures/Gallery", "New.jpg", "Ready") { to, _ -> File(to).writeText("half"); throw java.io.IOException("This video cannot be read.") }; assertEquals("This video cannot be read.", phone.said.last()); assertFalse(File(phone.root, "Pictures/Gallery/New.jpg").exists()); assertNull(model.task) }

    @Test fun tellsContactsHowManyPhotos() {
        val app: Application = ApplicationProvider.getApplicationContext(); org.robolectric.Robolectric.buildContentProvider(GalleryDoor::class.java).create(org.yiuos.shared.Doors.GALLERY); fun ask(path: String) = org.yiuos.shared.Doors.ask(app, org.yiuos.shared.Doors.GALLERY, path)
        assertEquals(emptyList<String>(), ask("person/contacts/lookup/0r1-ABC/7"))
        File(app.filesDir, "people.json").writeText("""{"people":[{"id":3,"name":"Anna","link":"content://com.android.contacts/contacts/lookup/0r1-ABC/7","hidden":false}]}""")
        Index(app, "photos.db").use { index -> listOf("a", "a", "b").forEachIndexed { at, photo -> index.put(Face(photo, Box(0f, 0f, 1f, 1f), FloatArray(4), at + 1L, 3)) }; index.put(Face("c", Box(0f, 0f, 1f, 1f), FloatArray(4), 9, 4)) }
        assertEquals(listOf("3", "2"), ask("person/contacts/lookup/0r1-ABC/7")); assertEquals("the number changed", listOf("3", "2"), ask("person/contacts/lookup/0r1-ABC/8")); assertEquals(emptyList<String>(), ask("person/contacts/lookup/0r1-ZZZ/9")); assertEquals(emptyList<String>(), ask("people"))
    }
}
