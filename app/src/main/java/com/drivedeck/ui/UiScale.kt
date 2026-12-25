package com.drivedeck.ui

import android.content.Context
import android.content.res.Configuration
import com.drivedeck.storage.PrefsStore
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Resolution-aware automotive UI scale presets applied via [Configuration.densityDpi].
 * Automatically scales fonts, icons, buttons, dialogs, and MapLibre map labels proportionally
 * for arm's-length car head-unit legibility (including low-DPI 1280x720 and 2000x1200 panels).
 */
enum class UiScale(
    val storageKey: String,
    val title: String,
    val subtitle: String,
    val targetLandscapeWidthDp: Float
) {
    STANDARD(
        storageKey = "standard",
        title = "Standard",
        subtitle = "Compact density (100% on 720p)",
        targetLandscapeWidthDp = 1280f
    ),
    CAR_LARGE(
        storageKey = "car_large",
        title = "Large",
        subtitle = "Car panel readable (+30% on 720p)",
        targetLandscapeWidthDp = 980f
    ),
    CAR_XL(
        storageKey = "car_xl",
        title = "XL",
        subtitle = "Extra-large car text & icons (+50%)",
        targetLandscapeWidthDp = 860f
    );

    companion object {
        fun fromKey(key: String?): UiScale {
            return entries.firstOrNull { it.storageKey == key } ?: CAR_LARGE
        }

        fun wrapContext(base: Context): Context {
            val scale = fromKey(PrefsStore(base).getUiScaleKey())
            val metrics = base.resources.displayMetrics
            val longEdgePx = max(metrics.widthPixels, metrics.heightPixels).toFloat()
            if (longEdgePx <= 0f) return base

            val targetDensity = (longEdgePx / scale.targetLandscapeWidthDp).coerceIn(0.85f, 3.5f)
            val targetDpi = (targetDensity * 160f).roundToInt()

            val config = Configuration(base.resources.configuration)
            if (config.densityDpi == targetDpi) return base
            config.densityDpi = targetDpi
            config.fontScale = 1.0f
            return base.createConfigurationContext(config)
        }
    }
}
