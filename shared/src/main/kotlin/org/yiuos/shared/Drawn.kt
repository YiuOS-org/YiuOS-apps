package org.yiuos.shared

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser

/** A symbol as a picture of [size] pixels, for places where Compose cannot draw, like widgets. */
fun Symbols.picture(size: Int, color: Int): Bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { map ->
    val canvas = Canvas(map); canvas.scale(size / 24f, size / 24f)
    for (part in parts) {
        val path = PathParser().parsePathString(part.path).toPath().asAndroidPath()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = part.stroke }
        if (part.fill) canvas.drawPath(path, paint.apply { style = Paint.Style.FILL }); if (part.stroke > 0) canvas.drawPath(path, paint.apply { style = Paint.Style.STROKE })
    }
}
