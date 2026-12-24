package com.drivedeck.ui.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.drivedeck.R

/**
 * Phase 0 visual map placeholder that mirrors the DriveDeck dark navigation style.
 * Replaced directly by MapLibre Native Android MapView in Phase 2.
 */
class MapPlaceholderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val accentColor = ContextCompat.getColor(context, R.color.accent_blue)
    private val accentGlowColor = ContextCompat.getColor(context, R.color.accent_blue_glow)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0E141B")
    }
    private val blockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#141C24")
    }
    private val parkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#11211B")
    }
    private val roadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#24303D")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val routeGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentGlowColor
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val puckHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2874C0FC")
    }
    private val puckFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.FILL
    }
    private val puckStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#090B0E")
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val streetLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7A8899")
    }

    private val blockRect = RectF()
    private val routePath = Path()
    private val chevronPath = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Subtle grid of dark city blocks + parks matching the reference mockup
        val cols = floatArrayOf(0.02f, 0.24f, 0.54f, 0.80f)
        val colWidths = floatArrayOf(0.18f, 0.24f, 0.22f, 0.18f)
        val rows = floatArrayOf(0.03f, 0.26f, 0.54f, 0.80f)
        val rowHeights = floatArrayOf(0.18f, 0.22f, 0.21f, 0.18f)

        for (r in rows.indices) {
            for (c in cols.indices) {
                blockRect.set(
                    w * cols[c],
                    h * rows[r],
                    w * (cols[c] + colWidths[c]),
                    h * (rows[r] + rowHeights[r])
                )
                val isPark = (r == 1 && c == 0) || (r == 2 && c == 2)
                canvas.drawRoundRect(blockRect, 14f, 14f, if (isPark) parkPaint else blockPaint)
            }
        }

        // Major arterial roads
        roadPaint.strokeWidth = (w * 0.028f).coerceIn(10f, 22f)
        val roadX = w * 0.50f
        val roadY = h * 0.51f
        canvas.drawLine(roadX, 0f, roadX, h, roadPaint)
        canvas.drawLine(0f, roadY, w, roadY, roadPaint)

        // Secondary roads
        roadPaint.strokeWidth = (w * 0.014f).coerceIn(5f, 11f)
        canvas.drawLine(w * 0.22f, 0f, w * 0.22f, h, roadPaint)
        canvas.drawLine(w * 0.78f, 0f, w * 0.78f, h, roadPaint)
        canvas.drawLine(0f, h * 0.23f, w, h * 0.23f, roadPaint)
        canvas.drawLine(0f, h * 0.78f, w, h * 0.78f, roadPaint)

        // Street name label
        streetLabelPaint.textSize = (w * 0.026f).coerceIn(11f, 18f)
        canvas.drawText("Jinnah Avenue", roadX + w * 0.06f, roadY - 14f, streetLabelPaint)

        // Active blue route polyline turning right onto Jinnah Avenue
        val turnRadius = (w * 0.045f).coerceIn(14f, 30f)
        routePath.reset()
        routePath.moveTo(roadX, h * 0.86f)
        routePath.lineTo(roadX, roadY + turnRadius)
        routePath.quadTo(roadX, roadY, roadX + turnRadius, roadY)
        routePath.lineTo(w, roadY)

        routeGlowPaint.strokeWidth = (w * 0.032f).coerceIn(12f, 24f)
        routePaint.strokeWidth = (w * 0.013f).coerceIn(5f, 10f)
        canvas.drawPath(routePath, routeGlowPaint)
        canvas.drawPath(routePath, routePaint)

        // Navigation car chevron with translucent halo
        val carX = roadX
        val carY = h * 0.82f
        val puckR = (w * 0.062f).coerceIn(22f, 44f)
        canvas.drawCircle(carX, carY, puckR, puckHaloPaint)

        val arrowH = puckR * 0.78f
        val arrowW = puckR * 0.56f
        chevronPath.reset()
        chevronPath.moveTo(carX, carY - arrowH * 0.65f)
        chevronPath.lineTo(carX + arrowW, carY + arrowH * 0.55f)
        chevronPath.lineTo(carX, carY + arrowH * 0.22f)
        chevronPath.lineTo(carX - arrowW, carY + arrowH * 0.55f)
        chevronPath.close()

        puckStrokePaint.strokeWidth = (puckR * 0.14f).coerceIn(2.5f, 5f)
        canvas.drawPath(chevronPath, puckFillPaint)
        canvas.drawPath(chevronPath, puckStrokePaint)
    }
}
