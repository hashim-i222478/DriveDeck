package com.drivedeck.sources

import com.drivedeck.util.GeoMath
import kotlin.math.roundToInt

/**
 * Raw GPS sample decoupled from android.location.Location for deterministic unit testing.
 */
data class RawGpsFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val speedMps: Float?,
    val bearingDeg: Float?,
    val elapsedRealtimeMs: Long
)

/**
 * Cleaned, filtered fix ready for UI display and trip accumulation.
 */
data class FilteredFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val speedKmh: Double,
    val displaySpeedKmh: Int,
    val bearingDeg: Int,
    val compassCardinal: String,
    val isMoving: Boolean,
    val elapsedRealtimeMs: Long
)

/**
 * Implements DriveDeck's GPS filtering rules:
 * - Reject fixes with accuracy > 20 m (or invalid <= 0 m)
 * - Light EMA speed smoothing, snapping speeds < 1 km/h cleanly to 0
 * - Update heading only while moving; hold last valid heading when stopped
 */
class GpsFilter(
    private val maxAccuracyMeters: Float = MAX_ACCURACY_METERS,
    private val zeroClampKmh: Double = ZERO_CLAMP_KMH,
    private val movingSpeedKmh: Double = MOVING_SPEED_KMH,
    private val headingUpdateSpeedKmh: Double = HEADING_UPDATE_SPEED_KMH,
    private val smoothingAlpha: Double = SMOOTHING_ALPHA
) {
    private var lastAcceptedFix: RawGpsFix? = null
    private var smoothedSpeedKmh: Double = 0.0
    private var stickyBearingDeg: Double = 0.0

    fun process(raw: RawGpsFix): FilteredFix? {
        if (!raw.accuracyMeters.isFinite() || raw.accuracyMeters <= 0f || raw.accuracyMeters > maxAccuracyMeters) {
            return null
        }

        val prev = lastAcceptedFix
        val dtSec = if (prev != null) (raw.elapsedRealtimeMs - prev.elapsedRealtimeMs) / 1000.0 else 0.0
        val rawSpeedKmh = resolveSpeedKmh(raw, prev, dtSec)

        // Snap near-zero speeds cleanly to 0 so traffic lights never show lingering 1–2 km/h drift
        smoothedSpeedKmh = if (rawSpeedKmh < zeroClampKmh) {
            0.0
        } else if (smoothedSpeedKmh == 0.0) {
            rawSpeedKmh
        } else {
            smoothingAlpha * rawSpeedKmh + (1.0 - smoothingAlpha) * smoothedSpeedKmh
        }

        if (smoothedSpeedKmh < zeroClampKmh) {
            smoothedSpeedKmh = 0.0
        }

        val isMoving = smoothedSpeedKmh >= movingSpeedKmh

        // Hold last valid bearing when stopped; update only while moving reliably.
        // Some GPS receivers & emulators report a placeholder 0.0f bearing when unset; fall back
        // to displacement bearing if displacement clearly disagrees with due North.
        if (smoothedSpeedKmh >= headingUpdateSpeedKmh) {
            val sensorBearing = raw.bearingDeg?.takeIf { it.isFinite() }
            val displacementBearing = if (prev != null) {
                val distM = GeoMath.haversineMeters(prev.latitude, prev.longitude, raw.latitude, raw.longitude)
                if (distM >= 3.0) {
                    GeoMath.bearingDegrees(prev.latitude, prev.longitude, raw.latitude, raw.longitude)
                } else {
                    null
                }
            } else {
                null
            }

            if (sensorBearing != null && (sensorBearing != 0f || displacementBearing == null)) {
                stickyBearingDeg = GeoMath.normalizeDegrees(sensorBearing.toDouble())
            } else if (displacementBearing != null) {
                stickyBearingDeg = displacementBearing
            }
        }

        lastAcceptedFix = raw

        val roundedBearing = GeoMath.normalizeDegrees(stickyBearingDeg).roundToInt() % 360
        return FilteredFix(
            latitude = raw.latitude,
            longitude = raw.longitude,
            accuracyMeters = raw.accuracyMeters,
            speedKmh = smoothedSpeedKmh,
            displaySpeedKmh = smoothedSpeedKmh.roundToInt(),
            bearingDeg = roundedBearing,
            compassCardinal = GeoMath.bearingToCardinal(stickyBearingDeg),
            isMoving = isMoving,
            elapsedRealtimeMs = raw.elapsedRealtimeMs
        )
    }

    fun resetSpeedOnSignalLoss() {
        smoothedSpeedKmh = 0.0
        lastAcceptedFix = null
    }

    private fun resolveSpeedKmh(raw: RawGpsFix, prev: RawGpsFix?, dtSec: Double): Double {
        // If consecutive >=0.8s fixes have virtually zero position change (< 0.3 m),
        // the vehicle is stationary even if an emulator or GPS receiver repeats a stale Doppler speed.
        if (prev != null && dtSec >= 0.8) {
            val distM = GeoMath.haversineMeters(prev.latitude, prev.longitude, raw.latitude, raw.longitude)
            if (distM < MIN_POSITION_DELTA_METERS) {
                return 0.0
            }
            val mps = raw.speedMps
            if (mps != null && mps.isFinite() && mps >= 0f) {
                return (mps * 3.6).coerceAtMost(MAX_PLAUSIBLE_KMH)
            }
            if (dtSec <= 5.0) {
                val computedKmh = (distM / dtSec) * 3.6
                if (computedKmh <= MAX_PLAUSIBLE_KMH) {
                    return computedKmh
                }
            }
            return 0.0
        }

        val mps = raw.speedMps
        if (mps != null && mps.isFinite() && mps >= 0f) {
            return (mps * 3.6).coerceAtMost(MAX_PLAUSIBLE_KMH)
        }
        return 0.0
    }

    companion object {
        const val MAX_ACCURACY_METERS = 20f
        const val ZERO_CLAMP_KMH = 1.0
        const val MOVING_SPEED_KMH = 1.5
        const val HEADING_UPDATE_SPEED_KMH = 3.0
        const val SMOOTHING_ALPHA = 0.45
        const val MAX_PLAUSIBLE_KMH = 300.0
        const val MIN_POSITION_DELTA_METERS = 0.3
    }
}
