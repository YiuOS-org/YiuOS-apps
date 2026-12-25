package org.yiuos.home

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow

/** Counts notifications for each app. What they say is not read. */
class Badges : NotificationListenerService() {
    override fun onListenerConnected() = count()
    override fun onListenerDisconnected() { counts.value = emptyMap() }
    override fun onNotificationPosted(notification: StatusBarNotification?) = count()
    override fun onNotificationRemoved(notification: StatusBarNotification?) = count()

    private fun count() {
        val all = try { activeNotifications.orEmpty() } catch (_: SecurityException) { return }
        val ranking = currentRanking
        val place = Ranking()
        counts.value = all.filter {
            it.isClearable && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 &&
                (ranking == null || !ranking.getRanking(it.key, place) || place.canShowBadge())
        }.groupingBy { it.packageName }.eachCount()
    }

    companion object { val counts = MutableStateFlow<Map<String, Int>>(emptyMap()) }
}
