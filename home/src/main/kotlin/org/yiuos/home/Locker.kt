package org.yiuos.home

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import androidx.compose.ui.MotionDurationScale

/** Locks the screen for a gesture. Android allows that only to services like this one. It hears of nothing and sees nothing on the screen. */
class Locker : AccessibilityService() {
    override fun onServiceConnected() { now = this }
    override fun onDestroy() { if (now === this) now = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    companion object {
        private var now: Locker? = null
        /** False while the person has not switched this on. */
        fun lock() = now?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) ?: false
    }
}

/** How long movements take: Android's own setting, and the speed the person chose for Home. Off in Android is off here too. */
class Speed(private val context: Context, private val percent: () -> Int) : MotionDurationScale {
    override val scaleFactor get() = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) * 100f / percent()
}
