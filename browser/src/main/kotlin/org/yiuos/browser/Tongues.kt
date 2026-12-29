package org.yiuos.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.TranslationsController.RuntimeTranslation
import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebNotificationDelegate
import java.util.Locale

/** A language that can be translated on the phone. */
data class Tongue(val code: String, val name: String) { companion object { fun name(code: String): String = Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifEmpty { code } } }

/** Mozilla's translator. The languages come from Mozilla once, the page itself never leaves the phone. */
object Tongues {
    fun all(done: (List<Tongue>?) -> Unit) { RuntimeTranslation.listSupportedLanguages().tell { s -> val to = s?.toLanguages?.map { it.code }?.toSet(); done(s?.fromLanguages?.filter { it.code in to!! }?.map { Tongue(it.code, Tongue.name(it.code)) }?.distinctBy { it.name }?.sortedBy { it.name }?.ifEmpty { null }) } }
    /** What is still to fetch for this. */ fun weight(from: String, to: String, done: (Long?) -> Unit) { RuntimeTranslation.checkPairDownloadSize(from, to).tell(done) }
}

/** What sites were allowed. The engine would keep each answer for ever, so its copy goes away and only what stands in [Here] counts. */
class Allowed(private val app: BrowserApp) : WebNotificationDelegate {
    private val ours = setOf(PermissionDelegate.PERMISSION_GEOLOCATION, PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION, PermissionDelegate.PERMISSION_PERSISTENT_STORAGE, PermissionDelegate.PERMISSION_XR, PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE, PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE, PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS)
    private fun stays(p: ContentPermission) = p.permission == PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION && p.value == ContentPermission.VALUE_ALLOW && !p.privateMode && app.model(false).here(p.uri).note == May.Yes
    fun clear() { val store = app.gecko.runtime.storageController; store.allPermissions.tell { all -> for (p in all.orEmpty()) if (p.permission in ours && p.value != ContentPermission.VALUE_PROMPT && !stays(p)) store.setPermission(p, ContentPermission.VALUE_PROMPT) } }
    /** Once the engine has written its answer down. */ fun soon() { app.main.removeCallbacks(clearing); app.main.postDelayed(clearing, 1500) }
    private val clearing = Runnable { clear() }

    override fun onShowNotification(n: WebNotification) { if (n.privateBrowsing || app.model(false).here(n.origin).note != May.Yes) return n.dismiss(); val board = app.getSystemService(NotificationManager::class.java); board.createNotificationChannel(NotificationChannel("pages", "Notices of pages", NotificationManager.IMPORTANCE_DEFAULT))
        val go = PendingIntent.getActivity(app, n.tag.hashCode(), Intent(app, BrowserActivity::class.java).setAction("notice ${n.tag}").putExtra("notice", n), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        board.notify(n.tag, 7, Notification.Builder(app, "pages").setSmallIcon(android.R.drawable.stat_notify_chat).setContentTitle(n.title.orEmpty().ifEmpty { Address.shown(n.origin) }).setContentText(n.text).setStyle(Notification.BigTextStyle().bigText(n.text)).setSubText(Address.shown(n.origin)).setAutoCancel(true).setContentIntent(go).build()); n.show() }
    override fun onCloseNotification(n: WebNotification) { app.getSystemService(NotificationManager::class.java).cancel(n.tag, 7) }
}
/** Who vouches for a site, out of the long name in its certificate. */
internal fun voucher(name: String): String { val m = Regex("(?:^|,)\\s*O=(\"[^\"]*\"|(?:\\\\.|[^,\\\\])*)").find(name) ?: return ""; return m.groupValues[1].removeSurrounding("\"").replace(Regex("\\\\(.)"), "$1").trim() }
