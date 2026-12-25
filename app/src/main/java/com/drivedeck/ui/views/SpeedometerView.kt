package com.drivedeck.ui.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.drivedeck.R
import com.drivedeck.ui.anim.UiAnimator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Multi-style custom Canvas speedometer supporting 7 automotive gauge designs:
 * Arc ring, Classic needle, Digital minimal, Segmented ring, Half dial, Rising bars, and Limit focus.
 * Shares silky animated transitions, speed-based color blending, over-limit red warning,
 * Day/Night theme tokens, and zero per-frame allocations.
 */
class SpeedometerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val accentColor = ContextCompat.getColor(context, R.color.accent_blue)
    private val cruiseGreenColor = ContextCompat.getColor(context, R.color.status_green)
    private val fastAmberColor = Color.parseColor("#F59E0B")
    private val alertColor = ContextCompat.getColor(context, R.color.alert_red)
    private val trackColor = ContextCompat.getColor(context, R.color.track_dark)
    private val panelBgColor = ContextCompat.getColor(context, R.color.bg_panel)
    private val panelOverLimitBgColor = ContextCompat.getColor(context, R.color.bg_panel_over_limit)
    private val textPrimaryColor = ContextCompat.getColor(context, R.color.text_primary)
    private val textSecondaryColor = ContextCompat.getColor(context, R.color.text_secondary)
    private val tickColor = ContextCompat.getColor(context, R.color.stroke_floating)
    private val signWhiteColor = ContextCompat.getColor(context, R.color.sign_white)
    private val signTextDarkColor = ContextCompat.getColor(context, R.color.sign_text_dark)

    private val arcRect = RectF()
    private val barRect = RectF()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = trackColor
    }

    private val progressGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = ColorUtils.setAlphaComponent(accentColor, GLOW_ALPHA)
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = accentColor
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = trackColor
    }

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = tickColor
    }

    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = tickColor
    }

    private val redZonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = alertColor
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
        fontFeatureSettings = "tnum"
    }

    private val boldTypeface = Typeface.create("sans-serif", Typeface.BOLD)
    private val normalTypeface = Typeface.create("sans-serif", Typeface.NORMAL)

    private val alertLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = alertColor
        textAlign = Paint.Align.CENTER
        typeface = boldTypeface
    }

    private val signRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = alertColor
    }

    private val signNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = signTextDarkColor
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        fontFeatureSettings = "tnum"
    }

    private val roadTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textSecondaryColor
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }

    private val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = alertColor
    }

    private var style: SpeedometerStyle = SpeedometerStyle.ARC_RING
    private var targetSpeedKmh: Float = 0f
    private var displayedSpeedKmh: Float = 0f
    private var maxSpeedKmh: Int = DEFAULT_MAX_SPEED
    private var speedLimitKmh: Int? = null
    private var roadName: String = "City Road"
    private var overLimit: Boolean = false
    private var isPreview: Boolean = false
    private var speedAnimator: UiAnimator.Cancelable? = null
    private val gaugeInterpolator = DecelerateInterpolator(1.25f)

    fun setStyle(nextStyle: SpeedometerStyle) {
        if (this.style == nextStyle) return
        this.style = nextStyle
        invalidate()
    }

    fun getStyle(): SpeedometerStyle = style

    /** Immediately sets speed without animation (used for static style preview cards). */
    fun setPreviewSpeed(
        speedKmh: Int,
        limitKmh: Int? = null,
        isOverLimit: Boolean = false,
        roadName: String = "Kashmir Highway"
    ) {
        speedAnimator?.cancel()
        val clamped = speedKmh.coerceIn(0, maxSpeedKmh).toFloat()
        isPreview = true
        targetSpeedKmh = clamped
        displayedSpeedKmh = clamped
        speedLimitKmh = limitKmh
        this.roadName = roadName
        overLimit = isOverLimit
        speedTextPaint.color = if (isOverLimit) alertColor else textPrimaryColor
        invalidate()
    }

    fun setSpeed(
        speedKmh: Int,
        isOverLimit: Boolean,
        limitKmh: Int? = null,
        roadName: String? = null
    ) {
        val clamped = speedKmh.coerceIn(0, maxSpeedKmh).toFloat()
        val nextRoad = roadName ?: this.roadName
        val metaChanged = this.overLimit != isOverLimit ||
            this.speedLimitKmh != limitKmh ||
            this.roadName != nextRoad
        val speedChanged = this.targetSpeedKmh != clamped
        if (!speedChanged && !metaChanged) return

        this.overLimit = isOverLimit
        this.speedLimitKmh = limitKmh
        this.roadName = nextRoad
        speedTextPaint.color = if (isOverLimit) alertColor else textPrimaryColor

        if (!speedChanged) {
            invalidate()
            return
        }

        this.targetSpeedKmh = clamped
        speedAnimator?.cancel()

        val start = displayedSpeedKmh
        if (abs(clamped - start) < 0.05f || !isAttachedToWindow) {
            displayedSpeedKmh = clamped
            invalidate()
            return
        }

        speedAnimator = UiAnimator.animateFloat(
            view = this,
            from = start,
            to = clamped,
            durationMs = ANIMATION_DURATION_MS,
            interpolator = gaugeInterpolator,
            onUpdate = { value ->
                displayedSpeedKmh = value
                invalidate()
            }
        )
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        speedAnimator?.cancel()
        speedAnimator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val activeColor = resolveArcColor(displayedSpeedKmh, overLimit)
        when (style) {
            SpeedometerStyle.ARC_RING -> drawArcRing(canvas, w, h, activeColor)
            SpeedometerStyle.CLASSIC_NEEDLE -> drawClassicNeedle(canvas, w, h, activeColor)
            SpeedometerStyle.DIGITAL_MINIMAL -> drawDigitalMinimal(canvas, w, h, activeColor)
            SpeedometerStyle.SEGMENTED_RING -> drawSegmentedRing(canvas, w, h, activeColor)
            SpeedometerStyle.HALF_DIAL -> drawHalfDial(canvas, w, h, activeColor)
            SpeedometerStyle.RISING_BARS -> drawRisingBars(canvas, w, h, activeColor)
            SpeedometerStyle.LIMIT_FOCUS -> drawLimitFocus(canvas, w, h)
        }
    }

    // 1. Arc ring (signature DriveDeck 240° gauge)
    private fun drawArcRing(canvas: Canvas, w: Float, h: Float, activeColor: Int) {
        val diameter = min(w, h) * 0.80f
        val radius = diameter / 2f
        val cx = w / 2f
        val cy = h * 0.52f

        val strokeWidth = (diameter * 0.058f).coerceIn(6f, 22f)
        trackPaint.strokeCap = Paint.Cap.ROUND
        trackPaint.strokeWidth = strokeWidth
        progressPaint.strokeCap = Paint.Cap.ROUND
        progressPaint.strokeWidth = strokeWidth
        progressGlowPaint.strokeCap = Paint.Cap.ROUND
        progressGlowPaint.strokeWidth = strokeWidth * 1.9f

        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        // Outer radial ticks
        val tickCount = 24
        val tickInner = radius + strokeWidth * 0.9f
        val tickMinor = tickInner + diameter * 0.025f
        val tickMajor = tickInner + diameter * 0.045f
        tickPaint.color = tickColor
        tickPaint.strokeWidth = (diameter * 0.009f).coerceAtLeast(1.3f)

        for (i in 0..tickCount) {
            val rad = Math.toRadians((START_ANGLE + SWEEP_ANGLE * i / tickCount).toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            val outer = if (i % 4 == 0) tickMajor else tickMinor
            canvas.drawLine(cx + tickInner * cosA, cy + tickInner * sinA, cx + outer * cosA, cy + outer * sinA, tickPaint)
        }

        canvas.drawArc(arcRect, START_ANGLE, SWEEP_ANGLE, false, trackPaint)

        val fraction = (displayedSpeedKmh / maxSpeedKmh.toFloat()).coerceIn(0f, 1f)
        if (fraction > 0f) {
            progressPaint.color = activeColor
            progressGlowPaint.color = ColorUtils.setAlphaComponent(activeColor, GLOW_ALPHA)
            val sweep = SWEEP_ANGLE * fraction
            canvas.drawArc(arcRect, START_ANGLE, sweep, false, progressGlowPaint)
            canvas.drawArc(arcRect, START_ANGLE, sweep, false, progressPaint)
        }

        speedTextPaint.textAlign = Paint.Align.CENTER
        speedTextPaint.textSize = diameter * 0.34f
        val baseline = cy + speedTextPaint.textSize * 0.16f
        canvas.drawText(displayedSpeedKmh.roundToInt().toString(), cx, baseline, speedTextPaint)

        unitTextPaint.textAlign = Paint.Align.CENTER
        unitTextPaint.textSize = diameter * 0.095f
        canvas.drawText("km/h", cx, baseline + unitTextPaint.textSize * 1.45f, unitTextPaint)

        scaleLabelPaint.textAlign = Paint.Align.CENTER
        scaleLabelPaint.textSize = diameter * 0.078f
        val labelR = radius * 0.94f
        val leftRad = Math.toRadians((START_ANGLE - 12f).toDouble())
        val rightRad = Math.toRadians((START_ANGLE + SWEEP_ANGLE + 12f).toDouble())
        canvas.drawText("0", cx + labelR * cos(leftRad).toFloat(), cy + labelR * sin(leftRad).toFloat() + scaleLabelPaint.textSize * 0.8f, scaleLabelPaint)
        canvas.drawText(maxSpeedKmh.toString(), cx + labelR * cos(rightRad).toFloat(), cy + labelR * sin(rightRad).toFloat() + scaleLabelPaint.textSize * 0.8f, scaleLabelPaint)
    }

    // 2. Classic needle (analog dial with red zone 200-240 & crisp digital bottom readout)
    private fun drawClassicNeedle(canvas: Canvas, w: Float, h: Float, activeColor: Int) {
        val diameter = min(w, h) * 0.86f
        val radius = diameter / 2f
        val cx = w / 2f
        val cy = h * 0.51f

        // Subtle outer dial ring
        bezelPaint.strokeWidth = (diameter * 0.01f).coerceAtLeast(1.5f)
        canvas.drawCircle(cx, cy, radius, bezelPaint)

        // Red zone arc from 200 to 240 km/h
        val redRadius = radius * 0.92f
        arcRect.set(cx - redRadius, cy - redRadius, cx + redRadius, cy + redRadius)
        redZonePaint.strokeWidth = (diameter * 0.022f).coerceAtLeast(2.5f)
        val redStart = START_ANGLE + SWEEP_ANGLE * (200f / maxSpeedKmh)
        val redSweep = SWEEP_ANGLE * (40f / maxSpeedKmh)
        canvas.drawArc(arcRect, redStart, redSweep, false, redZonePaint)

        // Major & minor ticks + numeric dial labels (every 20 km/h)
        val totalTicks = 24 // every 10 km/h
        val tickOuter = radius * 0.90f
        scaleLabelPaint.textAlign = Paint.Align.CENTER
        scaleLabelPaint.textSize = (diameter * 0.068f).coerceAtLeast(7f)

        for (i in 0..totalTicks) {
            val speedVal = i * 10
            val angleDeg = START_ANGLE + SWEEP_ANGLE * (speedVal.toFloat() / maxSpeedKmh)
            val rad = Math.toRadians(angleDeg.toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            val isMajor = speedVal % 20 == 0
            val tickInner = tickOuter - (if (isMajor) diameter * 0.065f else diameter * 0.032f)

            tickPaint.color = if (speedVal >= 200) alertColor else if (isMajor) textPrimaryColor else tickColor
            tickPaint.strokeWidth = if (isMajor) (diameter * 0.013f).coerceAtLeast(1.8f) else (diameter * 0.008f).coerceAtLeast(1f)
            canvas.drawLine(cx + tickInner * cosA, cy + tickInner * sinA, cx + tickOuter * cosA, cy + tickOuter * sinA, tickPaint)

            if (isMajor && diameter >= 120f) {
                val labelR = tickInner - diameter * 0.075f
                val fm = scaleLabelPaint.fontMetrics
                val ly = cy + labelR * sinA - (fm.ascent + fm.descent) / 2f
                canvas.drawText(speedVal.toString(), cx + labelR * cosA, ly, scaleLabelPaint)
            }
        }

        // Smooth animated needle
        val fraction = (displayedSpeedKmh / maxSpeedKmh.toFloat()).coerceIn(0f, 1f)
        val needleRad = Math.toRadians((START_ANGLE + SWEEP_ANGLE * fraction).toDouble())
        val cosN = cos(needleRad).toFloat()
        val sinN = sin(needleRad).toFloat()
        val tipLen = radius * 0.78f
        val tailLen = radius * 0.16f

        progressGlowPaint.color = ColorUtils.setAlphaComponent(activeColor, 85)
        progressGlowPaint.strokeWidth = (diameter * 0.034f).coerceAtLeast(4f)
        canvas.drawLine(cx - tailLen * cosN, cy - tailLen * sinN, cx + tipLen * cosN, cy + tipLen * sinN, progressGlowPaint)

        progressPaint.color = activeColor
        progressPaint.strokeWidth = (diameter * 0.017f).coerceAtLeast(2.2f)
        canvas.drawLine(cx - tailLen * cosN, cy - tailLen * sinN, cx + tipLen * cosN, cy + tipLen * sinN, progressPaint)

        // Center hollow pivot cap
        val pivotR = (diameter * 0.055f).coerceAtLeast(4f)
        fillPaint.color = panelBgColor
        canvas.drawCircle(cx, cy, pivotR, fillPaint)
        progressPaint.strokeWidth = (diameter * 0.016f).coerceAtLeast(2f)
        canvas.drawCircle(cx, cy, pivotR, progressPaint)

        // Digital speed readout tucked at the bottom gap
        speedTextPaint.textAlign = Paint.Align.CENTER
        speedTextPaint.textSize = diameter * 0.18f
        val numY = cy + radius * 0.56f
        canvas.drawText(displayedSpeedKmh.roundToInt().toString(), cx, numY, speedTextPaint)

        unitTextPaint.textAlign = Paint.Align.CENTER
        unitTextPaint.textSize = diameter * 0.068f
        canvas.drawText("km/h", cx, numY + unitTextPaint.textSize * 1.35f, unitTextPaint)
    }

    // 3. Digital minimal (huge number + slim progress bar + speed limit tick)
    private fun drawDigitalMinimal(canvas: Canvas, w: Float, h: Float, activeColor: Int) {
        val padH = w * 0.08f
        val barWidth = (w - padH * 2f).coerceAtLeast(20f)
        val cx = w / 2f

        val bigSize = min(w * 0.42f, h * 0.46f)
        speedTextPaint.textAlign = Paint.Align.CENTER
        speedTextPaint.textSize = bigSize
        val numY = h * 0.46f
        canvas.drawText(displayedSpeedKmh.roundToInt().toString(), cx, numY, speedTextPaint)

        unitTextPaint.textAlign = Paint.Align.CENTER
        unitTextPaint.textSize = (bigSize * 0.22f).coerceAtLeast(10f)
        canvas.drawText("km/h", cx, numY + unitTextPaint.textSize * 1.45f, unitTextPaint)

        // Slim horizontal rounded bar
        val barH = (h * 0.042f).coerceIn(5f, 12f)
        val barY = h * 0.74f
        val barRadius = barH / 2f

        barRect.set(padH, barY, padH + barWidth, barY + barH)
        fillPaint.color = trackColor
        canvas.drawRoundRect(barRect, barRadius, barRadius, fillPaint)

        val fraction = (displayedSpeedKmh / maxSpeedKmh.toFloat()).coerceIn(0f, 1f)
        if (fraction > 0f) {
            val activeW = (barWidth * fraction).coerceAtLeast(barH)
            barRect.set(padH, barY, padH + activeW, barY + barH)
            fillPaint.color = activeColor
            canvas.drawRoundRect(barRect, barRadius, barRadius, fillPaint)
        }

        // Speed limit red notch + label directly on the bar
        val limit = speedLimitKmh
        if (limit != null && limit in 10..maxSpeedKmh) {
            val lx = padH + barWidth * (limit.toFloat() / maxSpeedKmh)
            tickPaint.color = alertColor
            tickPaint.strokeWidth = (barH * 0.35f).coerceAtLeast(2f)
            canvas.drawLine(lx, barY - barH * 0.55f, lx, barY + barH * 1.55f, tickPaint)

            scaleLabelPaint.textAlign = Paint.Align.CENTER
            scaleLabelPaint.textSize = (h * 0.055f).coerceIn(8f, 13f)
            canvas.drawText("limit: $limit", lx.coerceIn(padH + 28f, w - padH - 28f), barY - barH * 1.0f, scaleLabelPaint)
        }

        // 0 & 240 endpoints
        scaleLabelPaint.textSize = (h * 0.062f).coerceIn(9f, 14f)
        val labelY = barY + barH + scaleLabelPaint.textSize * 1.5f
        scaleLabelPaint.textAlign = Paint.Align.LEFT
        canvas.drawText("0", padH, labelY, scaleLabelPaint)
        scaleLabelPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(maxSpeedKmh.toString(), padH + barWidth, labelY, scaleLabelPaint)
    }

    // 4. Segmented ring (32 discrete sports-cluster LED blocks)
    private fun drawSegmentedRing(canvas: Canvas, w: Float, h: Float, activeColor: Int) {
        val diameter = min(w, h) * 0.80f
        val radius = diameter / 2f
        val cx = w / 2f
        val cy = h * 0.54f

        val segments = 32
        val fraction = (displayedSpeedKmh / maxSpeedKmh.toFloat()).coerceIn(0f, 1f)
        val litCount = (fraction * segments).roundToInt()

        val innerR = radius * 0.80f
        val outerR = radius * 1.00f
        tickPaint.strokeCap = Paint.Cap.BUTT
        tickPaint.strokeWidth = (diameter * 0.030f).coerceIn(3f, 10f)

        for (i in 0 until segments) {
            val angleDeg = START_ANGLE + (SWEEP_ANGLE * i / (segments - 1))
            val rad = Math.toRadians(angleDeg.toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()

            val isLit = i < litCount
            tickPaint.color = if (isLit) activeColor else trackColor
            canvas.drawLine(cx + innerR * cosA, cy + innerR * sinA, cx + outerR * cosA, cy + outerR * sinA, tickPaint)
        }
        tickPaint.strokeCap = Paint.Cap.ROUND

        speedTextPaint.textAlign = Paint.Align.CENTER
        speedTextPaint.textSize = diameter * 0.32f
        val baseline = cy + speedTextPaint.textSize * 0.16f
        canvas.drawText(displayedSpeedKmh.roundToInt().toString(), cx, baseline, speedTextPaint)

        unitTextPaint.textAlign = Paint.Align.CENTER
        unitTextPaint.textSize = diameter * 0.092f
        canvas.drawText("km/h", cx, baseline + unitTextPaint.textSize * 1.45f, unitTextPaint)
    }

    // 5. Half dial (wide 180° top arch with glowing indicator dot at the tip)
    private fun drawHalfDial(canvas: Canvas, w: Float, h: Float, activeColor: Int) {
        val diameter = min(w * 0.82f, h * 1.18f)
        val radius = diameter / 2f
        val cx = w / 2f
        val cy = h * 0.72f

        val strokeWidth = (diameter * 0.068f).coerceIn(7f, 22f)
        trackPaint.strokeCap = Paint.Cap.ROUND
        trackPaint.strokeWidth = strokeWidth
        progressPaint.strokeCap = Paint.Cap.ROUND
        progressPaint.strokeWidth = strokeWidth
        progressGlowPaint.strokeCap = Paint.Cap.ROUND
        progressGlowPaint.strokeWidth = strokeWidth * 1.85f

        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        // Outer ticks along 180° arch
        val tickCount = 12
        val tickInner = radius + strokeWidth * 0.85f
        val tickOuter = tickInner + diameter * 0.036f
        tickPaint.color = tickColor
        tickPaint.strokeWidth = (diameter * 0.009f).coerceAtLeast(1.3f)

        for (i in 0..tickCount) {
            val rad = Math.toRadians((180f + 180f * i / tickCount).toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            canvas.drawLine(cx + tickInner * cosA, cy + tickInner * sinA, cx + tickOuter * cosA, cy + tickOuter * sinA, tickPaint)
        }

        canvas.drawArc(arcRect, 180f, 180f, false, trackPaint)

        val fraction = (displayedSpeedKmh / maxSpeedKmh.toFloat()).coerceIn(0f, 1f)
        if (fraction > 0f) {
            val sweep = 180f * fraction
            progressPaint.color = activeColor
            progressGlowPaint.color = ColorUtils.setAlphaComponent(activeColor, GLOW_ALPHA)
            canvas.drawArc(arcRect, 180f, sweep, false, progressGlowPaint)
            canvas.drawArc(arcRect, 180f, sweep, false, progressPaint)

            // Sleek dark-cored indicator knob at the tip of the arc
            val tipRad = Math.toRadians((180f + sweep).toDouble())
            val tx = cx + radius * cos(tipRad).toFloat()
            val ty = cy + radius * sin(tipRad).toFloat()
            fillPaint.color = panelBgColor
            canvas.drawCircle(tx, ty, strokeWidth * 0.48f, fillPaint)
            progressPaint.strokeWidth = (strokeWidth * 0.24f).coerceAtLeast(2f)
            canvas.drawCircle(tx, ty, strokeWidth * 0.56f, progressPaint)
        }

        speedTextPaint.textAlign = Paint.Align.CENTER
        speedTextPaint.textSize = diameter * 0.30f
        val numY = cy - radius * 0.14f
        canvas.drawText(displayedSpeedKmh.roundToInt().toString(), cx, numY, speedTextPaint)

        unitTextPaint.textAlign = Paint.Align.CENTER
        unitTextPaint.textSize = diameter * 0.088f
        canvas.drawText("km/h", cx, numY + unitTextPaint.textSize * 1.45f, unitTextPaint)

        scaleLabelPaint.textAlign = Paint.Align.CENTER
        scaleLabelPaint.textSize = diameter * 0.072f
        val endY = cy + scaleLabelPaint.textSize * 1.65f
        canvas.drawText("0", cx - radius, endY, scaleLabelPaint)
        canvas.drawText(maxSpeedKmh.toString(), cx + radius, endY, scaleLabelPaint)
    }

    // 6. Rising bars (signal-bar equalizer ramp + top numeric speed & limit badge)
    private fun drawRisingBars(canvas: Canvas, w: Float, h: Float, activeColor: Int) {
        val padH = w * 0.07f
        val usableW = (w - padH * 2f).coerceAtLeast(30f)

        // Top row: Big speed left + unit + optional LIMIT right
        val numSize = min(w * 0.30f, h * 0.34f)
        speedTextPaint.textAlign = Paint.Align.LEFT
        speedTextPaint.textSize = numSize
        val numY = h * 0.42f
        val speedStr = displayedSpeedKmh.roundToInt().toString()
        canvas.drawText(speedStr, padH, numY, speedTextPaint)

        val numW = speedTextPaint.measureText(speedStr)
        unitTextPaint.textAlign = Paint.Align.LEFT
        unitTextPaint.textSize = (numSize * 0.26f).coerceAtLeast(9f)
        canvas.drawText("km/h", padH + numW + 6f, numY - 2f, unitTextPaint)

        val limit = speedLimitKmh
        if (limit != null) {
            scaleLabelPaint.textAlign = Paint.Align.RIGHT
            scaleLabelPaint.textSize = (numSize * 0.18f).coerceAtLeast(8f)
            canvas.drawText("LIMIT", w - padH, numY - numSize * 0.42f, scaleLabelPaint)

            val limitPaintSize = (numSize * 0.42f).coerceAtLeast(11f)
            speedTextPaint.textAlign = Paint.Align.RIGHT
            speedTextPaint.textSize = limitPaintSize
            canvas.drawText(limit.toString(), w - padH, numY - numSize * 0.04f, speedTextPaint)
        }

        // 28 rising vertical signal bars
        val barCount = 28
        val fraction = (displayedSpeedKmh / maxSpeedKmh.toFloat()).coerceIn(0f, 1f)
        val litBars = (fraction * barCount).roundToInt()

        val gap = usableW * 0.012f
        val barW = ((usableW - gap * (barCount - 1)) / barCount).coerceAtLeast(2f)
        val baselineY = h * 0.84f
        val minBarH = h * 0.07f
        val maxBarH = h * 0.30f
        val corner = (barW * 0.35f).coerceAtLeast(1f)

        for (i in 0 until barCount) {
            val t = i.toFloat() / (barCount - 1).toFloat()
            val barH = minBarH + (maxBarH - minBarH) * t
            val x = padH + i * (barW + gap)
            barRect.set(x, baselineY - barH, x + barW, baselineY)
            fillPaint.color = if (i < litBars) activeColor else trackColor
            canvas.drawRoundRect(barRect, corner, corner, fillPaint)
        }

        // Red limit tick underneath ramp
        if (limit != null && limit in 10..maxSpeedKmh) {
            val lx = padH + usableW * (limit.toFloat() / maxSpeedKmh)
            tickPaint.color = alertColor
            tickPaint.strokeWidth = 2.5f
            canvas.drawLine(lx, baselineY + 4f, lx, baselineY + 12f, tickPaint)
        }

        // 0 & 240 labels
        scaleLabelPaint.textSize = (h * 0.058f).coerceIn(8f, 13f)
        val labelY = baselineY + scaleLabelPaint.textSize * 1.45f
        scaleLabelPaint.textAlign = Paint.Align.LEFT
        canvas.drawText("0", padH, labelY, scaleLabelPaint)
        scaleLabelPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(maxSpeedKmh.toString(), w - padH, labelY, scaleLabelPaint)
    }

    // 7. Limit focus (Over-limit alert header, huge crisp digits, centered speed limit sign & road)
    private fun drawLimitFocus(canvas: Canvas, w: Float, h: Float) {
        val cx = w / 2f
        val padV = if (isPreview) h * 0.06f else h * 0.02f
        val innerH = (h - padV * 2f).coerceAtLeast(40f)
        val top = padV

        // In picker preview cards, render the red-rimmed alert card directly inside the preview
        if (isPreview && overLimit) {
            val inset = 2f
            val corner = min(w, h) * 0.09f
            barRect.set(inset, inset, w - inset, h - inset)
            fillPaint.color = panelOverLimitBgColor
            canvas.drawRoundRect(barRect, corner, corner, fillPaint)
            cardBorderPaint.strokeWidth = (min(w, h) * 0.012f).coerceIn(1.5f, 3f)
            canvas.drawRoundRect(barRect, corner, corner, cardBorderPaint)
        }

        // Top over-limit warning or calm within-limit status
        val limit = speedLimitKmh
        val roundedSpeed = displayedSpeedKmh.roundToInt()
        val alertSize = (innerH * 0.064f).coerceIn(9.5f, 18f)
        alertLabelPaint.textSize = alertSize
        val alertY = top + innerH * 0.09f
        if (overLimit && limit != null) {
            val overBy = (roundedSpeed - limit).coerceAtLeast(1)
            alertLabelPaint.color = alertColor
            alertLabelPaint.typeface = boldTypeface
            canvas.drawText("Over limit by $overBy", cx, alertY, alertLabelPaint)
        } else {
            alertLabelPaint.color = ColorUtils.setAlphaComponent(textSecondaryColor, 185)
            alertLabelPaint.typeface = normalTypeface
            canvas.drawText("Within limit", cx, alertY, alertLabelPaint)
        }

        // Giant crisp speed readout (keeps high-contrast primary text even when over limit)
        val bigSize = min(w * 0.48f, innerH * 0.37f)
        val prevColor = speedTextPaint.color
        speedTextPaint.color = textPrimaryColor
        speedTextPaint.textAlign = Paint.Align.CENTER
        speedTextPaint.textSize = bigSize
        val speedBaseline = top + innerH * 0.45f
        canvas.drawText(roundedSpeed.toString(), cx, speedBaseline, speedTextPaint)
        speedTextPaint.color = prevColor

        // "km/h" unit directly underneath
        val unitSize = (bigSize * 0.21f).coerceIn(9.5f, 22f)
        unitTextPaint.textAlign = Paint.Align.CENTER
        unitTextPaint.textSize = unitSize
        val unitBaseline = speedBaseline + unitSize * 1.32f
        canvas.drawText("km/h", cx, unitBaseline, unitTextPaint)

        // Centered circular Speed Limit road sign
        val signDiameter = min(w * 0.36f, innerH * 0.25f).coerceAtLeast(26f)
        val signRadius = signDiameter / 2f
        val ringStroke = (signDiameter * 0.14f).coerceAtLeast(3f)
        val roadSize = (innerH * 0.056f).coerceIn(8.5f, 15f)

        val desiredSignCy = max(top + innerH * 0.74f, unitBaseline + signRadius + innerH * 0.045f)
        val maxSignCy = h - padV - roadSize * 1.85f - signRadius
        val signCy = min(desiredSignCy, maxSignCy)

        fillPaint.color = signWhiteColor
        canvas.drawCircle(cx, signCy, signRadius - ringStroke * 0.45f, fillPaint)

        signRingPaint.strokeWidth = ringStroke
        canvas.drawCircle(cx, signCy, signRadius - ringStroke * 0.5f, signRingPaint)

        val limitText = limit?.toString() ?: "--"
        signNumPaint.textSize = if (limitText.length >= 3) signDiameter * 0.35f else signDiameter * 0.45f
        val fm = signNumPaint.fontMetrics
        val signTextY = signCy - (fm.ascent + fm.descent) / 2f
        canvas.drawText(limitText, cx, signTextY, signNumPaint)

        // Road name directly beneath the speed limit sign
        roadTextPaint.textSize = roadSize
        val maxRoadW = (w * 0.88f).coerceAtLeast(20f)
        val ellipsizedRoad = TextUtils.ellipsize(
            roadName,
            roadTextPaint,
            maxRoadW,
            TextUtils.TruncateAt.END
        ).toString()
        val roadBaseline = (signCy + signRadius + roadSize * 1.42f).coerceAtMost(h - padV - 2f)
        canvas.drawText(ellipsizedRoad, cx, roadBaseline, roadTextPaint)
    }

    private fun resolveArcColor(speedKmh: Float, isOverLimit: Boolean): Int {
        if (isOverLimit) return alertColor
        return when {
            speedKmh <= 60f -> accentColor
            speedKmh <= 90f -> {
                val t = (speedKmh - 60f) / 30f
                ColorUtils.blendARGB(accentColor, cruiseGreenColor, t)
            }
            speedKmh <= 120f -> {
                val t = (speedKmh - 90f) / 30f
                ColorUtils.blendARGB(cruiseGreenColor, fastAmberColor, t)
            }
            speedKmh <= 160f -> {
                val t = (speedKmh - 120f) / 40f
                ColorUtils.blendARGB(fastAmberColor, alertColor, t)
            }
            else -> alertColor
        }
    }

    companion object {
        private const val START_ANGLE = 150f
        private const val SWEEP_ANGLE = 240f
        private const val DEFAULT_MAX_SPEED = 240
        private const val ANIMATION_DURATION_MS = 850L
        private const val GLOW_ALPHA = 77
    }
}
