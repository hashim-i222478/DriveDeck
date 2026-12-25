package com.drivedeck.ui.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import com.drivedeck.R
import com.drivedeck.ui.anim.UiAnimator
import kotlin.math.abs
import kotlin.math.min

/**
 * Smooth Canvas compass dial with N/E/S/W cardinal markers and an animated sky-blue arrow.
 */
class CompassView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val ringColor = ContextCompat.getColor(context, R.color.stroke_floating)
    private val arrowColor = ContextCompat.getColor(context, R.color.accent_blue)
    private val textColor = ContextCompat.getColor(context, R.color.text_primary)

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ringColor
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textColor
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = arrowColor
    }

    private val arrowPath = Path()
    private var targetBearingDeg: Float = 0f
    private var displayedBearingDeg: Float = 0f
    private var animator: UiAnimator.Cancelable? = null
    private val interpolator = DecelerateInterpolator(1.3f)

    fun setBearing(bearingDeg: Int) {
        val normalized = ((bearingDeg % 360) + 360) % 360f
        if (abs(normalized - targetBearingDeg) < 0.5f) return
        targetBearingDeg = normalized

        animator?.cancel()
        val start = displayedBearingDeg
        val delta = shortestAngleDelta(start, normalized)
        if (abs(delta) < 0.5f || !isAttachedToWindow) {
            displayedBearingDeg = normalized
            invalidate()
            return
        }

        animator = UiAnimator.animateFloat(
            view = this,
            from = 0f,
            to = 1f,
            durationMs = 650L,
            interpolator = interpolator,
            onUpdate = { t ->
                displayedBearingDeg = ((start + delta * t) % 360f + 360f) % 360f
                invalidate()
            }
        )
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val diameter = min(w, h) * 0.86f
        val radius = diameter / 2f
        val cx = w / 2f
        val cy = h / 2f

        // Outer compass bezel
        ringPaint.strokeWidth = (diameter * 0.015f).coerceIn(2f, 4f)
        canvas.drawCircle(cx, cy, radius, ringPaint)

        // Cardinal letters N, E, S, W inside the bezel
        val labelSize = (diameter * 0.095f).coerceIn(13f, 26f)
        labelPaint.textSize = labelSize
        val fm = labelPaint.fontMetrics
        val vCenterOffset = -(fm.ascent + fm.descent) / 2f
        val padFromEdge = labelSize * 1.15f
        val insetR = radius - padFromEdge

        canvas.drawText("N", cx, cy - insetR + vCenterOffset, labelPaint)
        canvas.drawText("S", cx, cy + insetR + vCenterOffset, labelPaint)
        canvas.drawText("W", cx - insetR, cy + vCenterOffset, labelPaint)
        canvas.drawText("E", cx + insetR, cy + vCenterOffset, labelPaint)

        // Rotated navigation arrow pointing toward current heading
        val arrowLen = radius * 0.44f
        val arrowHalfW = radius * 0.25f
        val notchY = radius * 0.14f

        canvas.save()
        canvas.rotate(displayedBearingDeg, cx, cy)
        arrowPath.reset()
        arrowPath.moveTo(cx, cy - arrowLen)
        arrowPath.lineTo(cx + arrowHalfW, cy + arrowLen * 0.72f)
        arrowPath.lineTo(cx, cy + notchY)
        arrowPath.lineTo(cx - arrowHalfW, cy + arrowLen * 0.72f)
        arrowPath.close()
        canvas.drawPath(arrowPath, arrowPaint)
        canvas.restore()
    }

    private fun shortestAngleDelta(from: Float, to: Float): Float {
        var delta = (to - from) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return delta
    }
}
