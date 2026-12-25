package com.drivedeck.ui.views

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.drivedeck.R
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Modern glassmorphic album art fallback featuring an atmospheric radial glow,
 * brushed specular vinyl disc, frosted center medallion with music icon,
 * and a minimalist waveform accent. Zero per-frame allocations and full Dark/Light support.
 */
class VinylPlaceholderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val isDarkTheme: Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    private val accentColor = ContextCompat.getColor(context, R.color.accent_blue)
    private val indigoTint = Color.parseColor("#6366F1")
    private val musicIcon: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_nav_media)
        ?.mutate()
        ?.apply { setTint(if (isDarkTheme) Color.parseColor("#EAF5FF") else accentColor) }

    private val clipPath = Path()
    private val boundsRect = RectF()
    private val borderRect = RectF()
    private val barRect = RectF()
    private val sheenMatrix = Matrix()

    private val bgBasePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPrimaryPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowSecondaryPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val discShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val discBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val discSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val discRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val medallionFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val medallionRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val eqBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = if (isDarkTheme) Color.argb(38, 255, 255, 255) else Color.argb(36, 15, 23, 42)
    }

    private var cornerRadius: Float = 24f
    private var discCx: Float = 0f
    private var discCy: Float = 0f
    private var discRadius: Float = 0f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        val wf = w.toFloat()
        val hf = h.toFloat()
        val minDim = min(wf, hf)

        boundsRect.set(0f, 0f, wf, hf)
        cornerRadius = (minDim * 0.095f).coerceIn(14f, 28f)
        clipPath.reset()
        clipPath.addRoundRect(boundsRect, cornerRadius, cornerRadius, Path.Direction.CW)

        val borderInset = 1f
        borderRect.set(borderInset, borderInset, wf - borderInset, hf - borderInset)
        cardBorderPaint.strokeWidth = (minDim * 0.006f).coerceIn(1f, 2f)

        discCx = wf / 2f
        discCy = hf * 0.45f
        discRadius = minDim * 0.34f

        // 1. Diagonal atmospheric base gradient
        bgBasePaint.shader = LinearGradient(
            0f, 0f, wf, hf,
            if (isDarkTheme) Color.parseColor("#132030") else Color.parseColor("#ECF4FD"),
            if (isDarkTheme) Color.parseColor("#0A1018") else Color.parseColor("#D6E5F7"),
            Shader.TileMode.CLAMP
        )

        // 2. Soft ambient accent glow centered behind the disc
        glowPrimaryPaint.shader = RadialGradient(
            discCx,
            discCy,
            (minDim * 0.62f).coerceAtLeast(1f),
            intArrayOf(
                ColorUtils.setAlphaComponent(accentColor, if (isDarkTheme) 64 else 58),
                ColorUtils.setAlphaComponent(accentColor, if (isDarkTheme) 18 else 16),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )

        // 3. Subtle secondary indigo orb in top-right corner for glassmorphic depth
        glowSecondaryPaint.shader = RadialGradient(
            wf * 0.85f,
            hf * 0.14f,
            (minDim * 0.55f).coerceAtLeast(1f),
            intArrayOf(
                ColorUtils.setAlphaComponent(indigoTint, if (isDarkTheme) 48 else 36),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )

        // 4. Soft elevation shadow underneath the disc
        discShadowPaint.shader = RadialGradient(
            discCx,
            discCy + discRadius * 0.12f,
            (discRadius * 1.24f).coerceAtLeast(1f),
            intArrayOf(
                Color.argb(if (isDarkTheme) 145 else 46, 0, 0, 0),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.55f, 1f),
            Shader.TileMode.CLAMP
        )

        // 5. Sleek matte disc body gradient
        discBodyPaint.shader = LinearGradient(
            discCx - discRadius,
            discCy - discRadius,
            discCx + discRadius,
            discCy + discRadius,
            if (isDarkTheme) Color.parseColor("#1B2838") else Color.parseColor("#FFFFFF"),
            if (isDarkTheme) Color.parseColor("#0D141E") else Color.parseColor("#E3EEF9"),
            Shader.TileMode.CLAMP
        )

        // 6. Brushed metallic/vinyl diagonal specular sheen
        val sheenAlpha = if (isDarkTheme) 34 else 95
        val sheenColor = Color.argb(sheenAlpha, 255, 255, 255)
        val sweep = SweepGradient(
            discCx,
            discCy,
            intArrayOf(Color.TRANSPARENT, sheenColor, Color.TRANSPARENT, sheenColor, Color.TRANSPARENT),
            floatArrayOf(0f, 0.14f, 0.32f, 0.64f, 1f)
        )
        sheenMatrix.setRotate(-35f, discCx, discCy)
        sweep.setLocalMatrix(sheenMatrix)
        discSheenPaint.shader = sweep

        // 7. Center glass medallion gradient
        val medR = discRadius * 0.44f
        medallionFillPaint.shader = LinearGradient(
            discCx - medR,
            discCy - medR,
            discCx + medR,
            discCy + medR,
            ColorUtils.setAlphaComponent(accentColor, if (isDarkTheme) 88 else 56),
            ColorUtils.setAlphaComponent(accentColor, if (isDarkTheme) 34 else 22),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val minDim = min(width, height).toFloat()

        canvas.save()
        canvas.clipPath(clipPath)

        // Background + dual ambient mesh glows
        canvas.drawRect(boundsRect, bgBasePaint)
        canvas.drawRect(boundsRect, glowSecondaryPaint)
        canvas.drawRect(boundsRect, glowPrimaryPaint)

        // Soft drop shadow + circular matte disc + diagonal light sheen
        canvas.drawCircle(discCx, discCy + discRadius * 0.10f, discRadius * 1.20f, discShadowPaint)
        canvas.drawCircle(discCx, discCy, discRadius, discBodyPaint)
        canvas.drawCircle(discCx, discCy, discRadius, discSheenPaint)

        // Ultra-fine precision vinyl grooves
        groovePaint.strokeWidth = (minDim * 0.0045f).coerceAtLeast(1f)
        val grooveFactors = floatArrayOf(0.58f, 0.70f, 0.82f, 0.92f)
        val grooveColor = if (isDarkTheme) Color.WHITE else accentColor
        for (i in grooveFactors.indices) {
            groovePaint.color = ColorUtils.setAlphaComponent(grooveColor, if (isDarkTheme) 22 - i * 3 else 36 - i * 5)
            canvas.drawCircle(discCx, discCy, discRadius * grooveFactors[i], groovePaint)
        }

        // Crisp glass outer rim of the disc
        discRimPaint.strokeWidth = (minDim * 0.006f).coerceIn(1f, 2f)
        discRimPaint.color = if (isDarkTheme) {
            ColorUtils.setAlphaComponent(accentColor, 95)
        } else {
            ColorUtils.setAlphaComponent(accentColor, 110)
        }
        canvas.drawCircle(discCx, discCy, discRadius, discRimPaint)

        // Frosted center medallion + music icon
        val medR = discRadius * 0.44f
        canvas.drawCircle(discCx, discCy, medR, medallionFillPaint)
        medallionRingPaint.strokeWidth = (minDim * 0.007f).coerceIn(1.2f, 2.2f)
        medallionRingPaint.color = ColorUtils.setAlphaComponent(accentColor, if (isDarkTheme) 175 else 155)
        canvas.drawCircle(discCx, discCy, medR, medallionRingPaint)

        val icon = musicIcon
        if (icon != null) {
            val half = (medR * 0.50f).roundToInt()
            icon.setBounds(
                discCx.roundToInt() - half,
                discCy.roundToInt() - half,
                discCx.roundToInt() + half,
                discCy.roundToInt() + half
            )
            icon.draw(canvas)
        }

        // Minimalist symmetric 7-bar audio waveform pill at the bottom
        drawWaveformAccent(canvas, minDim)

        // Subtle glass inner edge highlight around the card
        canvas.drawRoundRect(borderRect, cornerRadius, cornerRadius, cardBorderPaint)

        canvas.restore()
    }

    private fun drawWaveformAccent(canvas: Canvas, minDim: Float) {
        val barHeights = floatArrayOf(0.32f, 0.58f, 0.85f, 1.0f, 0.72f, 0.48f, 0.28f)
        val barW = (minDim * 0.018f).coerceIn(2.5f, 5.5f)
        val gap = barW * 1.45f
        val totalW = barHeights.size * barW + (barHeights.size - 1) * gap
        val startX = discCx - totalW / 2f
        val centerY = height * 0.88f
        val maxH = (minDim * 0.085f).coerceIn(10f, 24f)
        val radius = barW / 2f

        for (i in barHeights.indices) {
            val bh = maxH * barHeights[i]
            val x = startX + i * (barW + gap)
            barRect.set(x, centerY - bh / 2f, x + barW, centerY + bh / 2f)
            val alpha = (95 + (115 * barHeights[i])).roundToInt().coerceIn(80, 210)
            eqBarPaint.color = ColorUtils.setAlphaComponent(accentColor, alpha)
            canvas.drawRoundRect(barRect, radius, radius, eqBarPaint)
        }
    }
}
