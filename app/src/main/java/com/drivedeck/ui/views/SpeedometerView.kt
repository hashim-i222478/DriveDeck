package com.drivedeck.ui.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.drivedeck.R
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Custom Canvas 240-degree speedometer gauge designed for zero per-frame allocations
 * and high readability on car head units.
 */
class SpeedometerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val accentColor = ContextCompat.getColor(context, R.color.accent_blue)
    private val accentGlowColor = ContextCompat.getColor(context, R.color.accent_blue_glow)
    private val alertColor = ContextCompat.getColor(context, R.color.alert_red)
    private val alertGlowColor = ContextCompat.getColor(context, R.color.alert_red_glow)
    private val trackColor = ContextCompat.getColor(context, R.color.track_dark)
    private val textPrimaryColor = ContextCompat.getColor(context, R.color.text_primary)
    private val textSecondaryColor = ContextCompat.getColor(context, R.color.text_secondary)
    private val tickColor = ContextCompat.getColor(context, R.color.stroke_floating)

    private val arcRect = RectF()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = trackColor
    }

    private val progressGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = accentGlowColor
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = accentColor
    }

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = tickColor
    }

    private val speedTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textPrimaryColor
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        fontFeatureSettings = "tnum"
    }

    private val unitTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textSecondaryColor
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }

    private val scaleLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textSecondaryColor
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }

    private var speedKmh: Int = 0
    private var maxSpeedKmh: Int = DEFAULT_MAX_SPEED
    private var overLimit: Boolean = false

    fun setSpeed(speedKmh: Int, isOverLimit: Boolean) {
        val clamped = speedKmh.coerceIn(0, maxSpeedKmh)
        if (this.speedKmh == clamped && this.overLimit == isOverLimit) return
        this.speedKmh = clamped
        this.overLimit = isOverLimit
        progressPaint.color = if (isOverLimit) alertColor else accentColor
        progressGlowPaint.color = if (isOverLimit) alertGlowColor else accentGlowColor
        speedTextPaint.color = if (isOverLimit) alertColor else textPrimaryColor
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val diameter = min(w, h) * 0.80f
        val radius = diameter / 2f
        val cx = w / 2f
        val cy = h * 0.52f

        val strokeWidth = (diameter * 0.058f).coerceIn(8f, 22f)
        trackPaint.strokeWidth = strokeWidth
        progressPaint.strokeWidth = strokeWidth
        progressGlowPaint.strokeWidth = strokeWidth * 1.9f

        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        // Outer radial ticks around the 240° sweep
        val tickCount = 24
        val tickInnerRadius = radius + strokeWidth * 0.9f
        val tickOuterMinor = tickInnerRadius + diameter * 0.025f
        val tickOuterMajor = tickInnerRadius + diameter * 0.045f
        tickPaint.strokeWidth = (diameter * 0.009f).coerceAtLeast(1.5f)

        for (i in 0..tickCount) {
            val angleDeg = START_ANGLE + (SWEEP_ANGLE * i / tickCount)
            val rad = Math.toRadians(angleDeg.toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            val outer = if (i % 4 == 0) tickOuterMajor else tickOuterMinor
            canvas.drawLine(
                cx + tickInnerRadius * cosA,
                cy + tickInnerRadius * sinA,
                cx + outer * cosA,
                cy + outer * sinA,
                tickPaint
            )
        }

        // Background track arc
        canvas.drawArc(arcRect, START_ANGLE, SWEEP_ANGLE, false, trackPaint)

        // Active speed arc + soft outer glow
        val fraction = (speedKmh.toFloat() / maxSpeedKmh.toFloat()).coerceIn(0f, 1f)
        if (fraction > 0f) {
            val activeSweep = SWEEP_ANGLE * fraction
            canvas.drawArc(arcRect, START_ANGLE, activeSweep, false, progressGlowPaint)
            canvas.drawArc(arcRect, START_ANGLE, activeSweep, false, progressPaint)
        }

        // Center speed digits
        speedTextPaint.textSize = diameter * 0.34f
        val speedBaseline = cy + speedTextPaint.textSize * 0.16f
        canvas.drawText(speedKmh.toString(), cx, speedBaseline, speedTextPaint)

        // Unit label ("km/h")
        unitTextPaint.textSize = diameter * 0.095f
        canvas.drawText("km/h", cx, speedBaseline + unitTextPaint.textSize * 1.45f, unitTextPaint)

        // Scale endpoints ("0" and "240")
        scaleLabelPaint.textSize = diameter * 0.078f
        val labelRadius = radius * 0.94f
        val leftRad = Math.toRadians((START_ANGLE - 12f).toDouble())
        val rightRad = Math.toRadians((START_ANGLE + SWEEP_ANGLE + 12f).toDouble())
        canvas.drawText(
            "0",
            cx + labelRadius * cos(leftRad).toFloat(),
            cy + labelRadius * sin(leftRad).toFloat() + scaleLabelPaint.textSize * 0.8f,
            scaleLabelPaint
        )
        canvas.drawText(
            maxSpeedKmh.toString(),
            cx + labelRadius * cos(rightRad).toFloat(),
            cy + labelRadius * sin(rightRad).toFloat() + scaleLabelPaint.textSize * 0.8f,
            scaleLabelPaint
        )
    }

    companion object {
        private const val START_ANGLE = 150f
        private const val SWEEP_ANGLE = 240f
        private const val DEFAULT_MAX_SPEED = 240
    }
}
