package org.yiuos.home

import android.Manifest.permission.READ_CALENDAR
import android.Manifest.permission.READ_CONTACTS
import android.app.role.RoleManager
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.UserManager
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.yiuos.shared.AppIcons
import org.yiuos.shared.R as Look
import java.io.File
import java.time.LocalDate

class Person(val name: String, val number: String)
/** [way] is how Calendar of YiuOS finds it again. */
class Meeting(val title: String, val start: Long, val allDay: Boolean, val id: Long, val way: String? = null)
class Power(val percent: Int, val charging: Boolean, /** Seconds until full or empty, if Android knows. */ val left: Long?)
/** A page or a person that an app would like to put on Home. */
class Pin(val entry: Entry, val app: String, val picture: () -> ImageBitmap?, val accept: () -> Boolean)
class Shortcut(val name: String, val open: () -> Unit)

/** What the home screen needs from the phone. Tests use their own. */
interface Device {
    fun apps(): List<Entry>
    fun usual(apps: List<Entry>): Map<String, String>
    fun icon(id: String): ImageBitmap?
    /** Deletes the kept icons of apps that were removed long ago. */
    fun tidyIcons() {}
    /** The icon, if it was read before. Without this, icons would be empty for a moment. */
    fun ready(id: String): ImageBitmap? = null
    /** Opens an app. [area] is its icon, and [how] the animation. */
    fun open(id: String, area: androidx.compose.ui.geometry.Rect? = null, how: android.os.Bundle? = null)
    fun details(id: String)
    fun shortcuts(id: String): List<Shortcut>
    /** The pages and people that apps put on Home, or null if Android does not tell now. */
    fun pins(): List<Entry>? = null
    /** Lets go of all others. */
    fun keepPins(ids: Set<String>) {}
    val seesPeople: Boolean
    fun people(words: String): List<Person>
    fun call(number: String)
    fun write(number: String)
    val seesCalendar: Boolean
    fun nextMeeting(now: Long): Meeting?
    fun openCalendar(meeting: Meeting?)
    fun power(): Power
    fun openSetting(action: String)
    fun web(words: String)
    /** Whether words on the wallpaper must be dark. */
    fun paleWallpaper(): Boolean
    fun setWallpaper(picture: Int)
    val isHome: Boolean
    val showsBadges: Boolean
}

class AndroidDevice(private val context: Context) : Device {
    private val launcher = context.getSystemService(LauncherApps::class.java)
    private val users = context.getSystemService(UserManager::class.java)
    private val packages = context.packageManager
    private val icons = LruCache<String, ImageBitmap>(250)
    private val seen = java.util.concurrent.ConcurrentHashMap<String, LauncherActivityInfo>()

    private fun LauncherActivityInfo.id() = "${componentName.flattenToShortString()}#${users.getSerialNumberForUser(user)}"

    override fun apps(): List<Entry> = launcher.profiles.flatMap { user -> launcher.getActivityList(null, user) }
        .filter { it.componentName.packageName != context.packageName }
        .map { app -> Entry(app.id(), app.label.toString().ifBlank { app.componentName.packageName }, app.componentName.packageName).also { seen[it.id] = app } }
        .distinctBy { it.id }.sortedBy { Search.plain(it.name) }

    override fun usual(apps: List<Entry>): Map<String, String> {
        fun standard(intent: Intent) = packages.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        fun category(name: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, name)
        val asked = mapOf(
            "Phone" to standard(Intent(Intent.ACTION_DIAL)),
            "Messages" to android.provider.Telephony.Sms.getDefaultSmsPackage(context),
            "Browser" to standard(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org"))),
            "Camera" to standard(Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)),
            "Settings" to standard(Intent(Settings.ACTION_SETTINGS)),
            "Gallery" to standard(category(Intent.CATEGORY_APP_GALLERY)), "Calendar" to standard(category(Intent.CATEGORY_APP_CALENDAR)),
            "Music" to standard(category(Intent.CATEGORY_APP_MUSIC)), "Calculator" to standard(category(Intent.CATEGORY_APP_CALCULATOR)),
            "Files" to standard(category("android.intent.category.APP_FILES")), "Clock" to standard(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)),
        )
        val own = "#${users.getSerialNumberForUser(Process.myUserHandle())}"
        val mine = apps.filter { it.id.endsWith(own) }
        return AppIcons.entries.mapNotNull { icon ->
            val app = icon.packages.firstNotNullOfOrNull { name -> mine.find { it.packageName == name } } ?: mine.find { it.packageName == asked[icon.name] }
            app?.let { icon.name to it.id }
        }.toMap()
    }

    private val pinned = java.util.concurrent.ConcurrentHashMap<String, ShortcutInfo>()
    private fun entry(pin: ShortcutInfo) = Entry("$PIN${pin.`package`}/${pin.id}#${users.getSerialNumberForUser(pin.userHandle)}", "${pin.shortLabel ?: pin.longLabel ?: ""}", pin.`package`).also { pinned[it.id] = pin }
    override fun pins(): List<Entry>? = try {
        if (!launcher.hasShortcutHostPermission()) null
        else launcher.profiles.flatMap { launcher.getShortcuts(LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED), it).orEmpty() }.map(::entry)
    } catch (_: IllegalStateException) { null } catch (_: SecurityException) { null } // before the phone is unlocked for the first time
    override fun keepPins(ids: Set<String>) {
        val now = pins()?.map { it.id }.orEmpty(); if (ids.containsAll(now)) return
        for ((owner, all) in now.mapNotNull { id -> pinned[id]?.let { id to it } }.groupBy { it.second.`package` to it.second.userHandle }) if (all.any { it.first !in ids }) try { launcher.pinShortcuts(owner.first, all.filter { it.first in ids }.map { it.second.id }, owner.second) } catch (_: IllegalStateException) { } catch (_: SecurityException) { }
    }
    /** What an app offers. */
    fun pin(request: LauncherApps.PinItemRequest): Pin? { val info = request.shortcutInfo ?: return null; val new = entry(info); val app = try { packages.getApplicationLabel(packages.getApplicationInfo(info.`package`, 0)).toString() } catch (_: PackageManager.NameNotFoundException) { info.`package` }
        return Pin(new, app, { icon(new.id) }) { request.isValid && request.accept() } }
    /** Its own picture as it is: a face must not become a sign. */
    private fun picture(pin: ShortcutInfo): Bitmap? { val icon = (try { launcher.getShortcutIconDrawable(pin, 0) } catch (_: IllegalStateException) { null } catch (_: SecurityException) { null }) ?: return null
        if (icon !is android.graphics.drawable.AdaptiveIconDrawable) return IconMaker.make(icon)
        return draw { canvas -> val more = SIZE / 4; for (part in listOfNotNull(icon.background, icon.foreground)) { part.setBounds(-more, -more, SIZE + more, SIZE + more); part.draw(canvas) } } }

    override fun ready(id: String): ImageBitmap? = icons[id]
    override fun icon(id: String): ImageBitmap? {
        pinned[id]?.let { pin -> return icons[id] ?: picture(pin)?.asImageBitmap()?.also { icons.put(id, it) } }
        val app = seen[id] ?: return null
        val own = AppIcons.forPackage(app.componentName.packageName)?.takeIf { app.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 || it.packages.any { name -> name.startsWith("org.yiuos.") && name == app.componentName.packageName } }
        val key = if (own == AppIcons.Calendar) "$id ${LocalDate.now().dayOfMonth}" else id
        icons[key]?.let { return it }
        val picture = when {
            own == AppIcons.Calendar -> calendar(context, LocalDate.now().dayOfMonth)
            own != null -> BitmapFactory.decodeResource(context.resources, own.picture)
            else -> {
                val version = version(app)
                shelf.get(id, version) ?: IconMaker.make(app.getIcon(0) ?: return null).also { shelf.put(id, version, it) }
            }
        }
        val marked = if (app.user == Process.myUserHandle()) picture
        else packages.getUserBadgedIcon(BitmapDrawable(context.resources, picture), app.user).let { icon -> draw { icon.setBounds(0, 0, SIZE, SIZE); icon.draw(it) } }
        return marked.asImageBitmap().also { icons.put(key, it) }
    }

    private val shelf = IconShelf(File(context.filesDir, "icons"))
    private fun version(app: LauncherActivityInfo): Long =
        try { packages.getPackageInfo(app.componentName.packageName, 0).longVersionCode } catch (_: PackageManager.NameNotFoundException) { 0 } // only in the work profile

    override fun tidyIcons() { if (seen.isNotEmpty()) shelf.tidy(launcher.profiles.flatMap { user -> launcher.getActivityList(null, user) }.map { it.id() }.toSet()) }

    fun forgetIcons() = icons.evictAll()

    private fun app(id: String, job: (LauncherActivityInfo) -> Unit) {
        val app = seen[id] ?: return
        safely { job(app) }
    }
    override fun open(id: String, area: androidx.compose.ui.geometry.Rect?, how: android.os.Bundle?) = pinned[id]?.let { pin -> safely { launcher.startShortcut(pin, area?.let { a -> android.graphics.Rect(a.left.toInt(), a.top.toInt(), a.right.toInt(), a.bottom.toInt()) }, how) }; Unit } ?: app(id) {
        launcher.startMainActivity(it.componentName, it.user, area?.let { a -> android.graphics.Rect(a.left.toInt(), a.top.toInt(), a.right.toInt(), a.bottom.toInt()) }, how)
    }
    override fun details(id: String) = pinned[id]?.let { pin -> start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pin.`package`, null))) } ?: app(id) { launcher.startAppDetailsActivity(it.componentName, it.user, null, null) }

    override fun shortcuts(id: String): List<Shortcut> {
        val app = seen[id] ?: return emptyList()
        if (!launcher.hasShortcutHostPermission()) return emptyList()
        val query = LauncherApps.ShortcutQuery().setPackage(app.componentName.packageName).setActivity(app.componentName)
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
        val found = try { launcher.getShortcuts(query, app.user).orEmpty() } catch (_: IllegalStateException) { emptyList() } catch (_: SecurityException) { emptyList() }
        return found.filter { it.isEnabled }.sortedWith(compareBy<ShortcutInfo> { !it.isDeclaredInManifest }.thenBy { it.rank }).take(4)
            .map { shortcut -> Shortcut("${shortcut.shortLabel ?: shortcut.longLabel ?: shortcut.id}") { safely { launcher.startShortcut(shortcut, null, null) } } }
    }

    private fun may(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    override val seesPeople get() = may(READ_CONTACTS)

    override fun people(words: String): List<Person> {
        if (!seesPeople || words.isBlank()) return emptyList()
        val phone = ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI.buildUpon().appendPath(words.trim()).build()
        val fields = arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
        val found = LinkedHashMap<Long, Person>()
        context.contentResolver.query(phone, fields, null, null, "is_super_primary DESC, is_primary DESC")?.use {
            while (it.moveToNext() && found.size < 4) found.putIfAbsent(it.getLong(0), Person(it.getString(1) ?: it.getString(2).orEmpty(), it.getString(2).orEmpty()))
        }
        return found.values.toList()
    }

    override fun call(number: String) = start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
    override fun write(number: String) = start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)))

    private val calendar = Uri.parse("content://org.yiuos.calendar.next/next")
    /** Calendar of YiuOS tells its next event to Home. Then no permission is needed. */
    private val ours get() = context.packageManager.resolveContentProvider("org.yiuos.calendar.next", 0) != null
    override val seesCalendar get() = ours || may(READ_CALENDAR)
    override fun nextMeeting(now: Long): Meeting? {
        if (ours) try {
            context.contentResolver.query(calendar, null, null, null, null)?.use { if (it.moveToFirst()) return Meeting(it.getString(0), it.getLong(1), it.getInt(2) == 1, 0, it.getString(3)) }
        } catch (_: SecurityException) { /* a Calendar with another signature */ }
        if (!may(READ_CALENDAR)) return null
        val until = LocalDate.now().plusDays(2).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, now); ContentUris.appendId(it, until) }.build()
        val fields = arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_ID)
        val all = ArrayList<Meeting>()
        context.contentResolver.query(uri, fields, "${CalendarContract.Instances.VISIBLE} = 1", null, "${CalendarContract.Instances.BEGIN} ASC")?.use {
            while (it.moveToNext()) all += Meeting(it.getString(0).orEmpty().ifBlank { "Event" }, it.getLong(1), it.getInt(2) == 1, it.getLong(3))
        }
        return all.firstOrNull { !it.allDay && it.start > now - 15 * 60_000 } ?: all.firstOrNull()
    }
    override fun openCalendar(meeting: Meeting?) = start(
        if (meeting?.way != null) Intent(Intent.ACTION_VIEW, Uri.fromParts("yiucal", meeting.way, null)).setClassName("org.yiuos.calendar", "org.yiuos.calendar.CalActivity")
        else if (meeting != null) Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, meeting.id))
        else Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath("${System.currentTimeMillis()}").build()),
    )

    override fun power(): Power {
        val state = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val percent = state?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: 0
        val charging = (state?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val left = if (charging) context.getSystemService(BatteryManager::class.java).computeChargeTimeRemaining().takeIf { it > 0 }?.div(1000)
        else if (Build.VERSION.SDK_INT >= 31) context.getSystemService(PowerManager::class.java).batteryDischargePrediction?.seconds else null
        return Power(percent, charging, left)
    }

    override fun openSetting(action: String) {
        if (!start(Intent(action), false)) start(Intent(Settings.ACTION_SETTINGS))
    }
    override fun web(words: String) = start(Intent(Intent.ACTION_VIEW, Uri.parse("https://duckduckgo.com/").buildUpon().appendQueryParameter("q", words).build()))

    override fun paleWallpaper(): Boolean {
        val color = context.getSystemService(WallpaperManager::class.java).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.primaryColor ?: return false
        return color.luminance() > .55f
    }
    override fun setWallpaper(picture: Int) = context.getSystemService(WallpaperManager::class.java).setResource(picture).let { }

    override val isHome get() = context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
    override val showsBadges get() = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        .split(':').any { ComponentName.unflattenFromString(it) == ComponentName(context, Badges::class.java) }

    private fun start(intent: Intent) { start(intent, true) }
    private fun start(intent: Intent, tell: Boolean) = safely(tell) { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    /** An app can be missing or locked by its owner. That must not stop the home screen. */
    private fun safely(tell: Boolean = true, job: () -> Unit): Boolean = try { job(); true }
    catch (e: Exception) {
        if (e !is ActivityNotFoundException && e !is SecurityException && e !is IllegalStateException && e !is IllegalArgumentException) throw e
        if (tell) android.widget.Toast.makeText(context, "No app on this phone can open this.", android.widget.Toast.LENGTH_SHORT).show()
        false
    }

    /** Calls [changed] when apps come or go. */
    fun watch(changed: () -> Unit) {
        launcher.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(name: String?, user: android.os.UserHandle?) = changed()
            override fun onShortcutsChanged(name: String, all: MutableList<ShortcutInfo>, user: android.os.UserHandle) { for (it in all) icons.remove("$PIN$name/${it.id}#${users.getSerialNumberForUser(user)}"); if (all.any { it.isPinned }) changed() }
            override fun onPackageAdded(name: String?, user: android.os.UserHandle?) = changed()
            override fun onPackageChanged(name: String?, user: android.os.UserHandle?) { forgetIcons(); changed() }
            override fun onPackagesAvailable(names: Array<out String>?, user: android.os.UserHandle?, replacing: Boolean) = changed()
            override fun onPackagesUnavailable(names: Array<out String>?, user: android.os.UserHandle?, replacing: Boolean) = changed()
        })
        val profiles = IntentFilter(Intent.ACTION_MANAGED_PROFILE_ADDED).apply { addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED); addAction(Intent.ACTION_LOCALE_CHANGED) }
        context.registerReceiver(object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = changed() }, profiles)
    }

    companion object {
        const val SIZE = 192

        private fun draw(job: (Canvas) -> Unit) = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also { job(Canvas(it)) }

        /** The Calendar icon with today's date. */
        fun calendar(context: Context, day: Int): Bitmap {
            val picture = BitmapFactory.decodeResource(context.resources, AppIcons.Calendar.picture)
            return draw { canvas ->
                canvas.drawBitmap(picture, null, RectF(0f, 0f, SIZE.toFloat(), SIZE.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                canvas.drawRect(0f, SIZE * .31f, SIZE.toFloat(), SIZE.toFloat(), Paint().apply { color = android.graphics.Color.WHITE })
                val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF17181D.toInt(); textSize = SIZE * .42f; textAlign = Paint.Align.CENTER
                    typeface = context.resources.getFont(Look.font.figtree); fontVariationSettings = "'wght' 700"
                }
                canvas.drawText("$day", SIZE / 2f, SIZE * .775f, text)
            }
        }
    }
}
