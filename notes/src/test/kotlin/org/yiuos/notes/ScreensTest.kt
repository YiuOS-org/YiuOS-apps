package org.yiuos.notes

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.yiuos.shared.YiuTheme
import java.io.File
import java.nio.file.Files
import java.time.ZonedDateTime

/** Uses Notes like a person would. The pictures in build/screens are for looking at. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class ScreensTest : Outside {
    @get:Rule val rule = createComposeRule()
    private val context: Context = RuntimeEnvironment.getApplication()
    private var now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]")
    private val settings = Settings(context)
    private val model = NotesModel(Shelf(Files.createTempDirectory("notes").toFile()), settings, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { now }) { }
    private val asked = mutableStateOf<String?>(null)
    private val done = ArrayList<String>()

    override var finger = true
    override var canLock = true
    override fun unlock(finger: Boolean, done: () -> Unit) { this.done += "unlock $finger"; done() }
    override fun clock(time: Long) = java.time.Instant.ofEpochMilli(time).atZone(now.zone).toLocalTime().withSecond(0).toString().removePrefix("0")
    override fun pickPhotos(note: String) { done += "photos" }
    override fun pickTime(start: ZonedDateTime, done: (ZonedDateTime) -> Unit) = done(now.plusDays(3))
    override fun askForMessages() { done += "messages" }
    override fun share(note: Note) { done += "share ${note.plain()}" }
    override fun showOnHome(note: Note) { done += "home ${note.title}" }
    override fun saveAll() { done += "save" }
    override fun bringBack() { done += "bring" }
    override fun say(text: String) { done += text }

    private fun list(title: String, vararg things: String) = model.create(true).also { id ->
        model.edit(id) { it.copy(title = title) }
        for (thing in things) { model.addItem(id, thing.removePrefix("+")); if (thing.startsWith("+")) model.tick(id, model.find(id)!!.items!!.last().id) }
        model.leave(id)
    }
    private fun text(title: String, text: String) = model.create(false).also { id -> model.edit(id) { it.copy(title = title, text = text) }; model.leave(id) }

    /** The notes of the design. */
    private fun fill(): String {
        list("Books to read", "Zorba the Greek", "The Odyssey", "Dune", "Emma", "+Ulysses"); now = now.plusSeconds(1)
        val garage = text("Call the garage", "Ask about the front tyres and the price for both."); model.remind(garage, now.plusDays(2).withHour(9).withMinute(0).withSecond(0), Repeat.Never); now = now.plusSeconds(1)
        text("Shelf sizes", "82 × 24 cm, 3 pieces. Wall plugs 8 mm."); now = now.plusSeconds(1)
        val bank = text("Bank", "Secret words"); model.edit(bank) { it.copy(locked = true) }; now = now.plusSeconds(1)
        val trip = text("Weekend in Nafplio", "Leave at 9. Park near the harbour, then walk up to Palamidi before it gets hot.\n\nLunch in the old town. Ask for a table outside."); model.edit(trip) { it.copy(pinned = true) }; now = now.plusSeconds(1)
        val shopping = list("Shopping", "Olive oil", "Lemons", "Coffee", "Oat milk", "+Bread", "+Batteries, AA"); model.edit(shopping) { it.copy(pinned = true) }
        model.remind(shopping, now.withHour(18).withMinute(0).withSecond(0), Repeat.Never)
        return shopping
    }
    private fun start(dark: Boolean = false) = rule.setContent { YiuTheme(dark) { NotesScreens(model, this, asked) } }
    private fun named(name: String) = rule.onNodeWithContentDescription(name)
    private fun button(text: String) = rule.onNode(hasText(text) and hasClickAction())
    private fun shoot(name: String) {
        rule.waitForIdle()
        File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun showsAndFindsNotes() {
        fill(); start()
        shoot("1-main")
        rule.onNodeWithText("Pinned").assertIsDisplayed(); rule.onNodeWithText("Others").assertIsDisplayed()
        rule.onNodeWithText("Bank").assertDoesNotExist(); rule.onNodeWithText("Today, 18:00").assertIsDisplayed()
        button("Reminders").performClick(); rule.onNodeWithText("Shelf sizes").assertDoesNotExist(); rule.onNodeWithText("Call the garage").assertExists()
        named("Search notes").performClick(); named("Search notes").performTextInput("dune")
        rule.onNodeWithText("Books to read").assertExists(); rule.onNodeWithText("Shopping").assertDoesNotExist(); shoot("2-search")
        named("Search notes").performTextInput(" secret"); rule.onNodeWithText("No notes with these words.").assertIsDisplayed()
        named("Close search").performClick(); rule.onNodeWithText("Call the garage").assertExists()
    }

    @Test fun writesANote() {
        start(); shoot("3-empty")
        button("New note").performClick(); named("Title").performTextInput("Trip"); named("Note").performTextInput("Hats\nWater")
        shoot("4-note")
        named("Turn into a checklist").performClick(); rule.onNodeWithText("Hats").performClick()
        rule.onNodeWithText("1 of 2 done").assertIsDisplayed()
        named("Undo").performClick(); named("Undo").performClick()
        assertEquals("Hats\nWater", model.notes.single().text)
        named("Add a photo").performClick(); assertEquals(listOf("photos"), done)
        rule.onNodeWithText("Notes").performClick(); rule.onNodeWithText("Trip").assertIsDisplayed()
        button("New note").performClick(); rule.onNodeWithText("Notes").performClick(); rule.waitForIdle()
        assertEquals("the empty one is gone", 1, model.notes.size)
    }

    @Test fun usesAChecklist() {
        val id = fill(); start(); rule.onNodeWithText("Shopping").performClick(); shoot("5-list")
        rule.onNodeWithText("Lemons").performClick(); rule.onNodeWithText("3 of 6 done").assertIsDisplayed()
        named("Add something").performTextInput("Tea"); named("Add something").performImeAction(); named("Add something").performTextInput("Rice"); named("Add").performClick()
        assertEquals(listOf("Tea", "Rice"), model.find(id)!!.items!!.takeLast(2).map { it.text })
        rule.onNodeWithText("Tea").performTouchInput { longClick() }; shoot("6-change"); named("Name").performTextInput(" green"); button("Save").performClick()
        assertEquals("Tea green", model.find(id)!!.items!![6].text)
        named("Clear done things").performScrollTo().performClick(); assertEquals(0, model.find(id)!!.done)
    }

    @Test fun setsAReminder() {
        val id = fill(); start(); rule.onNodeWithText("Shopping").performClick(); named("Remind me").performClick(); shoot("7-remind")
        button("Tomorrow").performClick(); button("Weekly").performClick(); button("Set reminder").performClick()
        assertEquals(now.plusDays(1).withHour(9).withMinute(0).withSecond(0).toInstant().toEpochMilli() / 1000, model.find(id)!!.remind!! / 1000); assertEquals(Repeat.Weekly, model.find(id)!!.repeat)
        named("Remind me").performClick(); button("Pick a day and time").performClick(); rule.onNodeWithText("Tue, 9:41", true).assertExists(); button("Remove").performClick()
        assertNull(model.find(id)!!.remind)
    }

    @Test fun usesTheMenu() {
        val id = fill(); start(); rule.onNodeWithText("Shopping").performClick()
        named("More for this note").performClick(); shoot("8-menu"); button("Unpin").performClick(); assertFalse(model.find(id)!!.pinned)
        named("More for this note").performClick(); button("Show on Home").performClick(); assertEquals("home Shopping", done.last())
        canLock = false; named("More for this note").performClick(); button("Lock").performClick(); assertFalse(model.find(id)!!.locked)
        canLock = true; named("More for this note").performClick(); button("Lock").performClick(); assertTrue(model.find(id)!!.locked)
        rule.runOnIdle { model.lockAgain() }; rule.onNodeWithText("This note is locked").assertIsDisplayed(); rule.onNodeWithText("Olive oil").assertDoesNotExist(); shoot("9-locked")
        button("Use fingerprint").performClick(); rule.onNodeWithText("Olive oil").assertIsDisplayed()
        named("More for this note").performClick(); button("Delete").performClick(); rule.waitForIdle()
        assertNotNull(model.find(id)!!.binned); rule.onNodeWithText("Books to read").assertExists()
    }

    @Test fun usesSettingsAndBin() {
        val a = text("Old parking spot", "x"); val b = text("Birthday ideas", "y"); model.bin(a); now = now.plusDays(2); model.bin(b); text("Kept", "z")
        start(); named("Notes settings").performClick(); shoot("10-settings")
        button("Save all notes to a file").performClick(); assertEquals("save", done.last())
        button("Lock all of Notes").performClick(); assertTrue(settings.lockAll)
        button("Bin").performClick(); shoot("11-bin"); rule.onNodeWithText("28 days left").assertIsDisplayed()
        named("Put back Birthday ideas").performClick(); assertNull(model.find(b)!!.binned)
        button("Empty the bin").performClick(); assertNotNull("one slip deletes nothing", model.find(a)); button("Tap again to delete 1 note").performClick(); assertNull(model.find(a))
        rule.runOnIdle { model.lockAgain() }; rule.onNodeWithText("Notes is locked").assertIsDisplayed(); rule.onNodeWithText("Kept").assertDoesNotExist()
        button("Use screen lock").performClick(); assertEquals("unlock false", done.last()); rule.onNodeWithText("Bin").assertExists()
        settings.lockAll = false
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun fitsTheXperia() { finger = false; fill(); start(dark = true); shoot("12-xa1"); rule.onNodeWithText("Opens with your screen lock").assertExists(); rule.onNodeWithText("Shopping").performClick(); shoot("13-xa1-list"); named("Remind me").performClick(); shoot("14-xa1-remind"); button("Set reminder").assertIsDisplayed() }

    @Test fun opensWhatHomeAsksFor() {
        val id = fill(); settings.lockAll = true; model.lockAgain(); asked.value = id; start()
        rule.onNodeWithText("Olive oil").assertDoesNotExist(); button("Use fingerprint").performClick(); rule.onNodeWithText("Olive oil").assertIsDisplayed()
        settings.lockAll = false
        rule.runOnIdle { asked.value = "new list" }; named("Add something").assertIsDisplayed(); rule.onNodeWithText("0 of 0 done").assertExists()
    }

    /** As high as the Xperia XA1 with its keyboard open. */
    @Test @Config(qualifiers = "w360dp-h372dp-xhdpi") fun keepsAddingAboveTheKeyboard() {
        start(); named("New checklist").performClick()
        for (n in 1..8) { named("Add something").performTextInput("Thing $n"); named("Add something").performImeAction(); rule.waitForIdle(); named("Add something").assertIsDisplayed() }
    }

    // Android's side

    @Test fun cannotGoOnline() {
        val asks = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList()
        assertFalse(Manifest.permission.INTERNET in asks); assertFalse(Manifest.permission.ACCESS_NETWORK_STATE in asks)
    }

    @Test fun takesWordsFromOtherApps() {
        val app = context as NotesApp
        val send = Intent(context, NotesActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Paint\n84.5 × 3 = 253.5")
        val screen = org.robolectric.Robolectric.buildActivity(NotesActivity::class.java, send).setup()
        assertEquals("Paint\n84.5 × 3 = 253.5", app.model.notes.last().text)
        screen.newIntent(Intent(send).putExtra(Intent.EXTRA_TEXT, "Again"))
        assertEquals("Again", app.model.notes.last().text)
        val count = app.model.notes.size
        screen.newIntent(Intent(send).putExtra(Intent.EXTRA_TEXT, " "))
        assertEquals("nothing to keep", count, app.model.notes.size)
        assertEquals("Android offers Notes when something is shared", 1, context.packageManager.queryIntentActivities(Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(context.packageName), 0).size)
    }

    @Test fun remindsWithAMessage() {
        val app = context as NotesApp
        val id = app.model.create(true); app.model.addItem(id, "Oil"); app.model.edit(id) { it.copy(title = "Shopping") }
        app.model.remind(id, ZonedDateTime.now().plusHours(1), Repeat.Never)
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        assertEquals(app.model.find(id)!!.remind, alarms.scheduledAlarms.single().triggerAtMs)
        app.model.edit(id) { it.copy(remind = System.currentTimeMillis() - 1) }
        Reminders().onReceive(context, Intent(NotesApp.DUE))
        val messages = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications
        assertEquals("Shopping", messages.single().extras.getString("android.title")); assertEquals("Oil", messages.single().extras.getString("android.text"))
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    private fun draw(note: Note?, height: Int, name: String): View {
        val view = NotesWidget.views(context, 1, note, height).apply(context, FrameLayout(context))
        view.measure(View.MeasureSpec.makeMeasureSpec(664, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height * 2, View.MeasureSpec.EXACTLY)); view.layout(0, 0, 664, height * 2)
        val picture = Bitmap.createBitmap(664, height * 2, Bitmap.Config.ARGB_8888); view.draw(Canvas(picture))
        File("build/screens/$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return view
    }
    private fun View.words(): List<String> = if (visibility != View.VISIBLE) emptyList() else if (this is TextView) listOf("$text") else (this as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).flatMap { g.getChildAt(it).words() } }.orEmpty()

    @Test fun widgetShowsWhatFits() {
        File("build/screens").mkdirs()
        val note = model.find(fill())!!
        assertEquals(listOf("Shopping", "2 of 6 done", "Olive oil", "Lemons", "Coffee", "Oat milk", "2 more"), draw(note, 314, "15-widget").words())
        assertEquals(listOf("Shopping", "2 of 6 done", "Olive oil", "Lemons", "Coffee", "Oat milk", "Bread", "Batteries, AA"), draw(note, 370, "16-widget").words())
        assertEquals(listOf("Locked note", "Tap to open Notes"), draw(note.copy(locked = true), 314, "17-widget").words())
        assertEquals(listOf("Choose a note", "Tap to pick one"), draw(null, 314, "18-widget").words())
        assertEquals(listOf("Trip", "Leave at 9"), draw(Note("a", "Trip", "Leave at 9"), 314, "19-widget").words())
    }

    @Test fun widgetTicks() {
        val app = context as NotesApp
        val id = app.model.create(true); app.model.addItem(id, "Oil")
        val row = NotesWidget.views(app, 1, app.model.find(id), 314).apply(context, FrameLayout(context)).findViewById<View>(R.id.row)
        assertEquals("Tick Oil", row.contentDescription); row.performClick()
        for (sent in shadowOf(context as android.app.Application).broadcastIntents) if (sent.component?.className == NotesWidget::class.java.name) NotesWidget().onReceive(context, sent)
        assertTrue(app.model.find(id)!!.items!!.single().done)
        assertNotNull(AppWidgetManager.getInstance(context).installedProviders.find { it.provider == ComponentName(context, NotesWidget::class.java) } ?: Unit)
    }
}
