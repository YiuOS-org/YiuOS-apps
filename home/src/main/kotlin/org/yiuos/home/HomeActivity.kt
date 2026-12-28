package org.yiuos.home

import android.app.Application
import android.app.role.RoleManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Bundle
import android.os.UserManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.viewinterop.AndroidView
import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.KeyguardManager
import android.content.pm.ActivityInfo
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import org.yiuos.shared.YiuTheme
import java.io.File

class HomeApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val model by lazy {
        val device = AndroidDevice(this)
        HomeModel(device, File(filesDir, "layout.json"), scope).also { model -> device.watch { model.refresh() } }
    }
}

@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
class HomeActivity : ComponentActivity(), Outside {
    private val model get() = (application as HomeApp).model
    private val stage by lazy { Stage(model, this) }
    private val host by lazy { AppWidgetHost(applicationContext, 1) }
    private val widgets by lazy { AppWidgetManager.getInstance(applicationContext) }
    /** A widget that waits for the person to allow or set it up. */
    private var waiting: Pair<Widget, (Widget) -> Unit>? = null

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { stage.moment = System.currentTimeMillis() }
    private val other = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    private val bind = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) setUp() else giveUp()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) offered(intent)
        enableEdgeToEdge(SystemBarStyle.dark(Color.Transparent.toArgb()), SystemBarStyle.dark(Color.Transparent.toArgb()))
        // How fast things move is the person's choice, on top of Android's own setting.
        setContentView(ComposeView(this).apply { setParentCompositionContext(window.decorView.createLifecycleAwareWindowRecomposer(Speed(this@HomeActivity) { model.settings.speed }, lifecycle)); setContent {
            LaunchedEffect(model.settings.rotate) { requestedOrientation = if (model.settings.rotate) ActivityInfo.SCREEN_ORIENTATION_USER else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            YiuTheme {
                HomeScreens(stage)
                // The clock is dark on light things: a pale wallpaper, search, or the app drawer.
                val dark = org.yiuos.shared.Yiu.colors.dark
                val settings = model.view.let { it != null && it != org.yiuos.home.View.Pages && it !is org.yiuos.home.View.Edit }
                val pale = when (model.over) { null -> if (settings) !dark else stage.ink != Color.White; Over.Searching -> !dark; Over.Drawer -> !dark && !model.settings.seeThrough; else -> false }
                LaunchedEffect(pale) {
                    androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = pale; isAppearanceLightNavigationBars = pale }
                }
                LaunchedEffect(Unit) {
                    model.refresh().join()
                    // Widgets that were left halfway are given back.
                    val used = model.widgets()
                    host.appWidgetIds.filter { it !in used && it != waiting?.first?.number }.forEach(host::deleteAppWidgetId)
                }
                LaunchedEffect(Unit) {
                    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                        while (true) {
                            stage.moment = System.currentTimeMillis()
                            stage.ink = if (model.device.paleWallpaper()) Color(0xFF17181D) else Color.White
                            delay(60_000 - System.currentTimeMillis() % 60_000)
                        }
                    }
                }
            }
        } })
    }

    private var day = 0L
    override fun onStart() {
        super.onStart()
        host.startListening()
        // Home can run for weeks, so old icons are looked for once a day.
        val today = System.currentTimeMillis() / 86_400_000
        if (today != day) { day = today; model.tidy() }
    }
    override fun onStop() { super.onStop(); host.stopListening(); stage.left() }

    /** The Home button, while Home is already open. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (offered(intent)) return
        model.over = null
        while (model.view != null) model.leave()
        model.toPage(model.layout?.main ?: 0)
    }

    // Widgets

    override fun offers(): List<Offer> = getSystemService(UserManager::class.java).userProfiles.flatMap { widgets.getInstalledProvidersForProfile(it) }
        .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }.map(::offer).sortedBy { Search.plain(it.app) }

    private fun offer(info: AppWidgetProviderInfo): Offer {
        val scale = resources.displayMetrics.density
        val name = info.provider.packageName
        val app = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(name, 0)).toString() } catch (_: android.content.pm.PackageManager.NameNotFoundException) { name }
        return Offer(name, app, info.loadLabel(packageManager), info.provider.flattenToShortString(), info.minWidth / scale > 170, ((info.minHeight / scale + Room.GAP + 81) / 82).toInt().coerceIn(1, 5)) {
            val picture = info.loadPreviewImage(this, 0) ?: info.loadIcon(this, 0)
            picture?.let { drawable ->
                val width = drawable.intrinsicWidth.coerceIn(1, 600)
                val height = (width.toLong() * drawable.intrinsicHeight.coerceAtLeast(1) / drawable.intrinsicWidth.coerceAtLeast(1)).toInt().coerceIn(1, 900)
                android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888).also {
                    drawable.setBounds(0, 0, width, height); drawable.draw(android.graphics.Canvas(it))
                }.asImageBitmap()
            }
        }
    }

    /** The app that offers a widget, and the widget. It hears from Android once the widget is there. */
    private var pin: Pair<Offer, LauncherApps.PinItemRequest>? = null

    /** True if [intent] offers a widget, a page or a person. */
    private fun offered(intent: Intent): Boolean {
        if (intent.action != LauncherApps.ACTION_CONFIRM_PIN_APPWIDGET && intent.action != LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT) return false
        val request = getSystemService(LauncherApps::class.java).getPinItemRequest(intent)?.takeIf { it.isValid } ?: return true
        if (request.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) { model.over = Over.Pinning((model.device as AndroidDevice).pin(request) ?: return true); return true }
        val offer = offer(request.getAppWidgetProviderInfo(this) ?: return true)
        pin = offer to request
        model.over = Over.Offered(offer)
        return true
    }

    override fun add(offer: Offer, done: (Widget) -> Unit) {
        giveUp()
        // An offer that was turned down earlier does not count any more.
        if (pin?.first !== offer) pin = null
        val number = host.allocateAppWidgetId()
        waiting = Widget(number, offer.kind, offer.wide, offer.rows) to done
        val provider = ComponentName.unflattenFromString(offer.kind)!!
        if (widgets.bindAppWidgetIdIfAllowed(number, provider)) setUp()
        else bind.launch(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, number).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider))
    }

    private fun setUp() {
        val (widget, _) = waiting ?: return
        pin?.takeIf { it.first.kind == widget.kind && it.second.isValid }?.let { (_, request) ->
            // The app that offered it knows already what it shows.
            pin = null
            request.accept(Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, widget.number) })
            return finishWidget()
        }
        if (widgets.getAppWidgetInfo(widget.number)?.configure == null) return finishWidget()
        try { host.startAppWidgetConfigureActivityForResult(this, widget.number, 0, SET_UP, null) } catch (_: ActivityNotFoundException) { finishWidget() } catch (_: SecurityException) { finishWidget() }
    }

    @Deprecated("Android offers no newer way to set up a widget")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == SET_UP) if (resultCode == RESULT_OK) finishWidget() else giveUp()
    }

    private fun finishWidget() { waiting?.let { (widget, done) -> done(widget) }; waiting = null }
    private fun giveUp() { waiting?.let { forget(it.first.number) }; waiting = null }
    override fun forget(number: Int) { if (number > 0) host.deleteAppWidgetId(number) }

    @Composable
    override fun Shown(widget: Widget, modifier: Modifier) = key(widget.number) {
        val scale = resources.displayMetrics.density
        AndroidView(
            { host.createView(applicationContext, widget.number, widgets.getAppWidgetInfo(widget.number)).apply { setPadding(0, 0, 0, 0) } },
            modifier.onSizeChanged { size ->
                val width = (size.width / scale).toInt(); val height = (size.height / scale).toInt()
                widgets.updateAppWidgetOptions(widget.number, Bundle().apply {
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height)
                })
            },
        ) { _: AppWidgetHostView -> }
    }

    // Permissions

    override fun ask(permission: String) {
        val before = getPreferences(MODE_PRIVATE)
        // Android shows its question at most twice. After that, only the settings page helps.
        if (before.getBoolean(permission, false) && !shouldShowRequestPermissionRationale(permission)) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null)))
        } else {
            before.edit().putBoolean(permission, true).apply()
            this.permission.launch(permission)
        }
    }

    override fun opening(area: androidx.compose.ui.geometry.Rect): Bundle? = when (model.settings.open) {
        Opening.Grow -> ActivityOptions.makeClipRevealAnimation(window.decorView, area.left.toInt(), area.top.toInt(), area.width.toInt(), area.height.toInt())
        Opening.Fade -> ActivityOptions.makeCustomAnimation(this, android.R.anim.fade_in, android.R.anim.fade_out)
        Opening.None -> ActivityOptions.makeCustomAnimation(this, 0, 0)
    }.toBundle()

    override fun title(widget: Widget) = widgets.getAppWidgetInfo(widget.number)?.loadLabel(packageManager) ?: "Widget"
    override fun knows(widget: Widget) = widgets.getAppWidgetInfo(widget.number)?.provider?.flattenToShortString() == widget.kind

    // Gestures

    override fun lockScreen() = Locker.lock()
    override fun askToLock() = startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    /** Android has no official way for a home screen to open its panels, but it allows this one. */
    @SuppressLint("WrongConstant", "PrivateApi")
    override fun panel(controls: Boolean) {
        try { Class.forName("android.app.StatusBarManager").getMethod(if (controls) "expandSettingsPanel" else "expandNotificationsPanel").invoke(getSystemService("statusbar")) } catch (_: ReflectiveOperationException) { }
    }

    private var opened: (() -> Unit)? = null
    private val unlock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == RESULT_OK) opened?.invoke(); opened = null }
    override fun unlock(done: () -> Unit) {
        @Suppress("DEPRECATION") val question = getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("Hidden apps", null)
        if (question == null) { say("Your phone has no screen lock, so anyone can open this."); done() } else { opened = done; unlock.launch(question) }
    }

    // Files

    private var saving = ""
    private val save = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { place ->
        if (place != null) say(try { contentResolver.openOutputStream(place, "wt")!!.use { it.write(saving.toByteArray()) }; "Saved." } catch (_: java.io.IOException) { "The file could not be saved." })
    }
    override fun saveFile(name: String, text: String) { saving = text; try { save.launch(name) } catch (_: ActivityNotFoundException) { say("No app on this phone can save files.") } }

    private var reading: ((String) -> Unit)? = null
    private val read = registerForActivityResult(ActivityResultContracts.OpenDocument()) { place ->
        // A saved Home is small. Anything large is something else.
        if (place != null) reading?.invoke(try { contentResolver.openInputStream(place)!!.use { String(it.readNBytesOrLess(2_000_000)) } } catch (_: java.io.IOException) { "" } catch (_: SecurityException) { "" })
        reading = null
    }
    private fun java.io.InputStream.readNBytesOrLess(most: Int): ByteArray { val out = java.io.ByteArrayOutputStream(); val part = ByteArray(8192); while (out.size() < most) { val n = read(part); if (n < 0) break; out.write(part, 0, n) }; return out.toByteArray() }
    override fun openFile(done: (String) -> Unit) { reading = done; try { read.launch(arrayOf("application/json", "text/*", "application/octet-stream")) } catch (_: ActivityNotFoundException) { say("No app on this phone can open files.") } }
    override fun say(text: String) = android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_SHORT).show()

    override fun askForBadges() = startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    override fun askToBeHome() {
        val roles = getSystemService(RoleManager::class.java)
        if (roles.isRoleAvailable(RoleManager.ROLE_HOME)) other.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME))
        else startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
    }

    private companion object { const val SET_UP = 7 }
}
