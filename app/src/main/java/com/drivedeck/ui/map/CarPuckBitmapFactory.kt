package com.drivedeck.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.core.content.ContextCompat
import com.drivedeck.R

/**
 * Generates the DriveDeck navigation car chevron + translucent halo bitmap once at style load.
 */
object CarPuckBitmapFactory {

    fun create(context: Context): Bitmap {
        val density = context.resources.displayMetrics.density
        val sizePx = (52f * density).toInt().coerceIn(64, 160)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val haloRadius = sizePx * 0.46f

        val accentBlue = ContextCompat.getColor(context, R.color.accent_blue)

        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(58, Color.red(accentBlue), Color.green(accentBlue), Color.blue(accentBlue))
        }
        canvas.drawCircle(cx, cy, haloRadius, haloPaint)

        val arrowH = sizePx * 0.50f
        val arrowW = sizePx * 0.36f
        val chevron = Path().apply {
            moveTo(cx, cy - arrowH * 0.58f)
            lineTo(cx + arrowW, cy + arrowH * 0.50f)
            lineTo(cx, cy + arrowH * 0.22f)
            lineTo(cx - arrowW, cy + arrowH * 0.50f)
            close()
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = accentBlue
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = ContextCompat.getColor(context, R.color.on_accent)
            strokeWidth = (sizePx * 0.06f).coerceAtLeast(3f)
            strokeJoin = Paint.Join.ROUND
        }

        canvas.drawPath(chevron, fillPaint)
        canvas.drawPath(chevron, strokePaint)
        return bitmap
    }
}
