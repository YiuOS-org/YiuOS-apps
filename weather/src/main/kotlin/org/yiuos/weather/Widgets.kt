package org.yiuos.weather

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import org.yiuos.shared.Symbols
import org.yiuos.shared.picture
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Four widgets, all for the place that the notices are about. */
object Widgets {
    abstract class One : AppWidgetProvider() {
        override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) { val app = context.applicationContext as WeatherApp; draw(app); app.plan() }
        override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = draw(context.applicationContext as WeatherApp)
        override fun onDisabled(context: Context) = (context.applicationContext as WeatherApp).plan()
    }
    class Hours : One()
    class Degrees : One()
    class Umbrella : One()
    class Strip : One()
    private val kinds = mapOf("Hours" to Hours::class.java, "Degrees" to Degrees::class.java, "Umbrella" to Umbrella::class.java, "Strip" to Strip::class.java)

    private fun ids(app: WeatherApp, kind: Class<out One>): IntArray = AppWidgetManager.getInstance(app)?.getAppWidgetIds(ComponentName(app, kind)) ?: IntArray(0)
    fun any(app: WeatherApp) = kinds.values.any { ids(app, it).isNotEmpty() }
    /** Asks the home screen to put a widget down. False if it cannot do that. */
    fun offer(app: WeatherApp, kind: String): Boolean { val manager = AppWidgetManager.getInstance(app) ?: return false; return manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(ComponentName(app, kinds.getValue(kind)), null, null) }

    fun draw(app: WeatherApp) {
        val manager = AppWidgetManager.getInstance(app) ?: return; val tall = app.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        for ((kind, type) in kinds) for (id in ids(app, type)) { val o = manager.getAppWidgetOptions(id); val wide = o.getInt(if (tall) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH); val high = o.getInt(if (tall) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
            manager.updateAppWidget(id, views(app, kind, if (wide > 0) wide else if (kind == "Hours" || kind == "Strip") 320 else 153, if (high > 0) high else if (kind == "Strip") 72 else 150)) }
    }

    /** The picture behind a widget, already round at the corners, because old Android cannot cut them. */
    private fun ground(app: WeatherApp, scene: Scene, wide: Int, high: Int): Bitmap {
        val d = min(app.resources.displayMetrics.density, 2f); val w = (wide.coerceIn(60, 700) * d).roundToInt(); val h = (high.coerceIn(40, 500) * d).roundToInt(); val from = BitmapFactory.decodeResource(app.resources, scene.picture, BitmapFactory.Options().apply { inScaled = false })
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val canvas = Canvas(out); val round = min(28 * d, h / 2f); val big = max(w / from.width.toFloat(), h / from.height.toFloat())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(from, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(big, big); postTranslate((w - from.width * big) / 2, (h - from.height * big) / 2) }) } }
        canvas.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), round, round, paint); canvas.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), round, round, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAD0C2430.toInt() }); return out
    }

    fun views(app: WeatherApp, kind: String, wide: Int, high: Int): RemoteViews {
        val model = app.model; val place = model.watched; val f = place?.let(model::of); val now = app.time(); val name = app.packageName; val px = app.resources.displayMetrics.density
        fun RemoteViews.symbol(id: Int, symbol: Symbols, size: Int) = setImageViewBitmap(id, symbol.picture((size * px).roundToInt(), Color.WHITE))
        val views = RemoteViews(name, when (kind) { "Hours" -> R.layout.widget_hours; "Degrees" -> R.layout.widget_degrees; "Umbrella" -> R.layout.widget_umbrella; else -> R.layout.widget_strip })
        views.setOnClickPendingIntent(android.R.id.background, app.open()); views.setImageViewBitmap(R.id.ground, ground(app, Scene.of(f?.now(now)), wide, high))
        views.setViewVisibility(R.id.inside, if (f == null) View.GONE else View.VISIBLE); views.setViewVisibility(R.id.empty, if (f == null) View.VISIBLE else View.GONE); views.setTextViewText(R.id.empty, if (place == null) "Tap to choose a place" else "Tap to renew")
        if (f == null) return views
        val face = Face.of(f, now, model.say)
        when (kind) {
            "Umbrella" -> { views.symbol(R.id.symbol, Symbols.Umbrella, 36); views.setTextViewText(R.id.take, face.take); views.setTextViewText(R.id.line, face.time) }
            "Strip" -> { views.symbol(R.id.symbol, face.kind.symbol, 32); views.setTextViewText(R.id.line, face.strip); views.setTextViewText(R.id.warm, face.warm) }
            else -> { views.setTextViewText(R.id.name, place.name); views.setTextViewText(R.id.warm, face.warm); views.setTextViewText(R.id.line, if (kind == "Hours") face.line else face.short) }
        }
        if (kind == "Hours") { views.removeAllViews(R.id.hours); for (h in face.hours.take(if (wide < 250) 2 else 4)) views.addView(R.id.hours, RemoteViews(name, R.layout.widget_hour).apply { setTextViewText(R.id.name, h.name); symbol(R.id.symbol, h.kind.symbol, 24); setContentDescription(R.id.symbol, h.kind.title); setTextViewText(R.id.warm, h.warm) }) }
        return views
    }
}
