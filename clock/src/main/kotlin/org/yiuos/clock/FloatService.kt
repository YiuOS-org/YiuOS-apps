package org.yiuos.clock

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** The small timer over other apps. It can be moved, paused and closed there. */
class FloatService : Service() {
    private val app get() = application as ClockApp
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private val hand = Handler(Looper.getMainLooper())
    private var box: View? = null
    private lateinit var text: TextView
    private lateinit var flip: ImageView

    override fun onBind(intent: Intent?) = null
    private fun dp(size: Int) = (size * resources.displayMetrics.density).toInt()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val message = app.message(ClockApp.RUNS, "Small timer", "Shows over other apps").setContentIntent(app.open("Timer")).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(2, message, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(2, message)
        if (!wanted(app)) end() else { if (box == null) show(); step() }
        return START_NOT_STICKY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun show() {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), 0, dp(4), 0); elevation = dp(6).toFloat()
            background = GradientDrawable().apply { setColor(getColor(R.color.surface)); cornerRadius = dp(28).toFloat() }
        }
        text = TextView(this).apply { textSize = 20f; typeface = Typeface.create(resources.getFont(org.yiuos.shared.R.font.figtree), Typeface.NORMAL); fontFeatureSettings = "tnum"; fontVariationSettings = "'wght' 600"; setTextColor(getColor(R.color.ink)); minWidth = dp(74) }
        fun button(picture: Int, name: String, act: () -> Unit) = ImageView(this).apply { setImageResource(picture); contentDescription = name; scaleType = ImageView.ScaleType.CENTER; setOnClickListener { act() } }
        flip = button(R.drawable.pause, "Pause") { one()?.let { app.model.flip(it.id); step() } ?: app.model.watch { if (runs) stop(it) else go(it) }.also { step() } }
        row.addView(text); row.addView(flip, dp(48), dp(56)); row.addView(button(R.drawable.close, "Close the small timer") { end() }, dp(48), dp(56))
        val place = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, dp(56), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = app.kept.getInt("x", dp(16)); y = app.kept.getInt("y", dp(90)) }
        var from = floatArrayOf(0f, 0f, 0f, 0f); val slop = ViewConfiguration.get(this).scaledTouchSlop
        text.setOnClickListener { startActivity(Intent(this, ClockActivity::class.java).putExtra("open", if (one() != null) "Timer" else "Stopwatch").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        text.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> from = floatArrayOf(e.rawX, e.rawY, place.x.toFloat(), place.y.toFloat())
                MotionEvent.ACTION_MOVE -> { place.x = (from[2] + e.rawX - from[0]).toInt().coerceAtLeast(0); place.y = (from[3] + e.rawY - from[1]).toInt().coerceAtLeast(0); windows.updateViewLayout(row, place) }
                MotionEvent.ACTION_UP -> if (abs(e.rawX - from[0]) < slop && abs(e.rawY - from[1]) < slop) view.performClick() else app.kept.edit().putInt("x", place.x).putInt("y", place.y).apply()
            }
            true
        }
        try { windows.addView(row, place); box = row } catch (_: WindowManager.BadTokenException) { end() } catch (_: SecurityException) { end() }
    }

    private fun one() = app.model.state.timers.filter { !it.rung }.let { all -> all.filter { it.runs }.minByOrNull { it.end ?: 0 } ?: all.firstOrNull() }

    /** Once a second is enough for whole seconds. */
    private fun step() {
        hand.removeCallbacksAndMessages(null)
        if (box == null) return
        val timer = one(); val watch = app.model.state.watch
        if (timer == null && !watch.runs && watch.kept == 0L) return end()
        val tick = app.counter()
        val runs = timer?.runs ?: watch.runs
        text.text = if (timer != null) Say.timer(timer.left(tick)) else Say.watch(watch.ms(tick)).substringBefore('.')
        flip.setImageResource(if (runs) R.drawable.pause else R.drawable.play); flip.contentDescription = if (runs) "Pause" else "Go on"
        if (runs) hand.postDelayed(::step, if (timer != null) (timer.left(tick) % 1000).coerceAtLeast(20) else 1000 - watch.ms(tick) % 1000)
    }

    private fun end() { gone(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    private fun gone() { hand.removeCallbacksAndMessages(null); box?.let(windows::removeView); box = null }
    override fun onDestroy() { gone(); super.onDestroy() }

    companion object {
        private fun wanted(app: ClockApp) = app.model.state.run { options.small && (timers.any { it.runs } || watch.runs) } && Settings.canDrawOverlays(app)
        fun start(app: ClockApp) { if (wanted(app)) try { app.startForegroundService(Intent(app, FloatService::class.java)) } catch (_: IllegalStateException) { } }
        fun stop(context: Context) { context.stopService(Intent(context, FloatService::class.java)) }
    }
}
