package com.drivedeck.ui.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.drivedeck.R
import kotlin.math.min

/**
 * Lightweight concentric-ring album art placeholder matching the DriveDeck design.
 * Avoids any image-loading library while looking sharp when no album bitmap is present.
 */
class VinylPlaceholderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val accentColor = ContextCompat.getColor(context, R.color.accent_blue)
    private val clipPath = Path()
    private val wavePath = Path()
    private val boundsRect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = accentColor
    }
    private val centerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = accentColor
    }
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#0B0F14")
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        boundsRect.set(0f, 0f, w.toFloat(), h.toFloat())
        val cornerRadius = (min(w, h) * 0.10f).coerceIn(12f, 28f)
        clipPath.reset()
        clipPath.addRoundRect(boundsRect, cornerRadius, cornerRadius, Path.Direction.CW)

        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            Color.parseColor("#101D29"),
            Color.parseColor("#0D151E"),
            Shader.TileMode.CLAMP
        )

        wavePath.reset()
        wavePath.moveTo(0f, h * 0.84f)
        wavePath.cubicTo(w * 0.28f, h * 0.78f, w * 0.65f, h * 0.94f, w.toFloat(), h * 0.80f)
        wavePath.lineTo(w.toFloat(), h.toFloat())
        wavePath.lineTo(0f, h.toFloat())
        wavePath.close()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        canvas.save()
        canvas.clipPath(clipPath)

        canvas.drawRect(boundsRect, bgPaint)

        val cx = width / 2f
        val cy = height * 0.48f
        val maxR = min(width, height) * 0.48f

        ringPaint.strokeWidth = (min(width, height) * 0.012f).coerceAtLeast(1.5f)
        val radii = floatArrayOf(0.28f, 0.52f, 0.76f, 1.00f)
        val alphas = intArrayOf(155, 110, 72, 42)
        for (i in radii.indices) {
            ringPaint.alpha = alphas[i]
            canvas.drawCircle(cx, cy, maxR * radii[i], ringPaint)
        }

        canvas.drawCircle(cx, cy, maxR * 0.145f, centerDotPaint)
        canvas.drawPath(wavePath, wavePaint)

        canvas.restore()
    }
}
