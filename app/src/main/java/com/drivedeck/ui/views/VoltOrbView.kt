package com.drivedeck.ui.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * Custom Canvas art for Volt Drive's signature acid-lime orb & wave silhouette
 * (renders both the 50% full-screen hero backdrop and compact mini-disc fallback).
 */
class VoltOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var compactMode: Boolean = false

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D8FF45")
    }
    private val waveBackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F1208")
    }
    private val waveFrontPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#070805")
    }
    private val centerHolePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#11130C")
    }
    private val wavePath = Path()

    fun setCompactMode(compact: Boolean) {
        if (compactMode != compact) {
            compactMode = compact
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        bgPaint.shader = LinearGradient(
            0f,
            0f,
            0f,
            h.toFloat(),
            Color.parseColor("#1E240B"),
            Color.parseColor("#090B05"),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (compactMode) {
            canvas.drawColor(Color.parseColor("#191D0B"))
            val r = min(w, h) * 0.34f
            canvas.drawCircle(w / 2f, h / 2f, r, orbPaint)
            canvas.drawCircle(w / 2f, h / 2f, r * 0.24f, centerHolePaint)
            return
        }

        // Full-bleed hero dark olive backdrop
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Glowing acid-lime orb
        val orbRadius = min(w, h) * 0.39f
        val cx = w * 0.48f
        val cy = h * 0.49f
        canvas.drawCircle(cx, cy, orbRadius, orbPaint)

        // Smooth layered wave silhouettes across the bottom third
        wavePath.reset()
        wavePath.moveTo(0f, h * 0.65f)
        wavePath.cubicTo(w * 0.28f, h * 0.56f, w * 0.65f, h * 0.74f, w, h * 0.59f)
        wavePath.lineTo(w, h)
        wavePath.lineTo(0f, h)
        wavePath.close()
        canvas.drawPath(wavePath, waveBackPaint)

        wavePath.reset()
        wavePath.moveTo(0f, h * 0.78f)
        wavePath.cubicTo(w * 0.32f, h * 0.70f, w * 0.70f, h * 0.87f, w, h * 0.72f)
        wavePath.lineTo(w, h)
        wavePath.lineTo(0f, h)
        wavePath.close()
        canvas.drawPath(wavePath, waveFrontPaint)
    }
}
