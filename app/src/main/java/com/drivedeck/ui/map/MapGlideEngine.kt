package com.drivedeck.ui.map

import com.drivedeck.util.GeoMath
import kotlin.math.abs

/**
 * Pure 60 FPS position & bearing interpolation engine with EMA-smoothed GPS cadence and
 * gentle velocity dead-reckoning (coasting) for real-world car GPS receivers.
 *
 * Designed to be driven by [android.view.Choreographer] + wall-clock [SystemClock.elapsedRealtime]
 * so motion stays silky smooth even when a car head unit sets Animator Duration Scale to 0x,
 * and never pauses step-by-step when real GPS intervals jitter between 0.8 s and 2.5 s.
 */
class MapGlideEngine {

    enum class FixAction {
        /** Snap immediately (first fix or jump > 500 m). */
        SNAP,
        /** Start or continue 60 FPS frame loop. */
        ANIMATE,
        /** Position/bearing unchanged and stationary — no frame loop needed. */
        IDLE
    }

    data class GlideSample(
        val latitude: Double,
        val longitude: Double,
        val bearingDeg: Double,
        val isFinished: Boolean
    )

    private var hasPosition: Boolean = false
    private var currentLat: Double = 0.0
    private var currentLon: Double = 0.0
    private var currentBearing: Double = 0.0

    private var segmentStartMs: Long = 0L
    private var segmentDurationMs: Long = DEFAULT_GLIDE_MS
    private var startLat: Double = 0.0
    private var startLon: Double = 0.0
    private var startBearing: Double = 0.0
    private var endLat: Double = 0.0
    private var endLon: Double = 0.0
    private var endBearing: Double = 0.0
    private var bearingDelta: Double = 0.0

    private var coastVelLatPerSec: Double = 0.0
    private var coastVelLonPerSec: Double = 0.0
    private var effectiveMaxCoastSec: Double = 0.0
    private var canCoast: Boolean = false

    private var lastFixArrivalMs: Long = 0L
    private var smoothedIntervalMs: Double = DEFAULT_GLIDE_MS.toDouble()

    fun currentLatitude(): Double? = if (hasPosition) currentLat else null
    fun currentLongitude(): Double? = if (hasPosition) currentLon else null
    fun currentBearing(): Double = currentBearing
    fun targetLatitude(): Double? = if (hasPosition) endLat else null
    fun targetLongitude(): Double? = if (hasPosition) endLon else null

    /**
     * Feeds a new accepted GPS fix at [nowMs] (monotonic milliseconds).
     * Returns whether the caller should snap immediately, run the 60 FPS loop, or stay idle.
     */
    fun onNewFix(
        lat: Double,
        lon: Double,
        bearingDeg: Double,
        speedKmh: Int,
        nowMs: Long
    ): FixAction {
        val normalizedBearing = GeoMath.normalizeDegrees(bearingDeg)

        if (!hasPosition) {
            snapInternal(lat, lon, normalizedBearing, nowMs)
            return FixAction.SNAP
        }

        // Advance rendered state to exact current frame time so the new segment starts seamlessly
        // from wherever the puck currently sits on screen (zero backward jump or hitch).
        sample(nowMs)

        val jumpMeters = GeoMath.haversineMeters(currentLat, currentLon, lat, lon)
        if (jumpMeters > MAX_GLIDE_JUMP_METERS) {
            snapInternal(lat, lon, normalizedBearing, nowMs)
            return FixAction.SNAP
        }

        // Track real-world GPS cadence with an EMA so irregular car head-unit fixes (e.g. 1.5–2.2 s)
        // smoothly expand the glide window instead of hitting a wall and freezing.
        if (lastFixArrivalMs > 0L) {
            val rawDtMs = nowMs - lastFixArrivalMs
            if (rawDtMs in MIN_VALID_DT_MS..MAX_VALID_DT_MS) {
                smoothedIntervalMs = (
                    INTERVAL_EMA_ALPHA * rawDtMs +
                        (1.0 - INTERVAL_EMA_ALPHA) * smoothedIntervalMs
                    ).coerceIn(MIN_GLIDE_MS.toDouble(), MAX_GLIDE_MS.toDouble())
            } else if (rawDtMs > MAX_VALID_DT_MS) {
                smoothedIntervalMs = DEFAULT_GLIDE_MS.toDouble()
            }
        }
        lastFixArrivalMs = nowMs

        val deltaAngle = shortestAngleDelta(currentBearing, normalizedBearing)
        if (jumpMeters < MIN_RENDER_DELTA_METERS && abs(deltaAngle) < MIN_BEARING_DELTA_DEG) {
            endLat = lat
            endLon = lon
            endBearing = normalizedBearing
            canCoast = false
            coastVelLatPerSec = 0.0
            coastVelLonPerSec = 0.0
            return FixAction.IDLE
        }

        val isMoving = speedKmh >= COAST_MIN_SPEED_KMH
        val durationMs = if (isMoving || jumpMeters >= 1.5) {
            (smoothedIntervalMs * DURATION_BUFFER_FACTOR).toLong()
                .coerceIn(MIN_GLIDE_MS, MAX_BUFFERED_GLIDE_MS)
        } else {
            SETTLE_GLIDE_MS
        }

        startLat = currentLat
        startLon = currentLon
        startBearing = currentBearing
        endLat = lat
        endLon = lon
        endBearing = normalizedBearing
        bearingDelta = deltaAngle
        segmentStartMs = nowMs
        segmentDurationMs = durationMs

        // Prepare C1-continuous velocity dead-reckoning for delayed fixes while moving
        if (isMoving && jumpMeters >= MIN_COAST_DISPLACEMENT_METERS) {
            val dtSec = (durationMs / 1000.0).coerceAtLeast(0.5)
            val rawVelLat = (endLat - startLat) / dtSec
            val rawVelLon = (endLon - startLon) / dtSec
            val segSpeedMps = jumpMeters / dtSec
            val reportedSpeedMps = (speedKmh / 3.6).coerceAtLeast(1.0)
            // Never coast faster than reported vehicle speed (prevents overshoot after catch-up)
            val speedScale = if (segSpeedMps > reportedSpeedMps && segSpeedMps > 0.01) {
                reportedSpeedMps / segSpeedMps
            } else {
                1.0
            }
            val effectiveSpeedMps = (segSpeedMps * speedScale).coerceAtLeast(0.5)
            coastVelLatPerSec = rawVelLat * speedScale
            coastVelLonPerSec = rawVelLon * speedScale
            // Integral of linearly decaying speed v*(1 - t/T) over [0, T] is 0.5 * v * T.
            // Cap T so total coast distance never exceeds MAX_COAST_METERS.
            val distanceCappedSec = (2.0 * MAX_COAST_METERS) / effectiveSpeedMps
            effectiveMaxCoastSec = minOf(MAX_COAST_MS / 1000.0, distanceCappedSec)
            canCoast = effectiveMaxCoastSec > 0.05
        } else {
            coastVelLatPerSec = 0.0
            coastVelLonPerSec = 0.0
            effectiveMaxCoastSec = 0.0
            canCoast = false
        }

        return FixAction.ANIMATE
    }

    /**
     * Evaluates the interpolated (or gently coasting) car position and bearing at [nowMs].
     */
    fun sample(nowMs: Long): GlideSample {
        if (!hasPosition) {
            return GlideSample(0.0, 0.0, 0.0, isFinished = true)
        }

        val elapsedMs = (nowMs - segmentStartMs).coerceAtLeast(0L)
        if (elapsedMs < segmentDurationMs && segmentDurationMs > 0L) {
            val t = elapsedMs.toDouble() / segmentDurationMs.toDouble()
            currentLat = startLat + (endLat - startLat) * t
            currentLon = startLon + (endLon - startLon) * t
            currentBearing = GeoMath.normalizeDegrees(startBearing + bearingDelta * t)
            return GlideSample(currentLat, currentLon, currentBearing, isFinished = false)
        }

        if (canCoast && effectiveMaxCoastSec > 0.0) {
            val coastSec = (elapsedMs - segmentDurationMs) / 1000.0
            val clampedSec = coastSec.coerceIn(0.0, effectiveMaxCoastSec)
            // Smooth ease-out deceleration: velocity matches segment velocity at t=0 and decays to 0
            val effectiveTime = clampedSec - (clampedSec * clampedSec) / (2.0 * effectiveMaxCoastSec)
            currentLat = endLat + coastVelLatPerSec * effectiveTime
            currentLon = endLon + coastVelLonPerSec * effectiveTime
            currentBearing = endBearing
            val finished = coastSec >= effectiveMaxCoastSec
            return GlideSample(currentLat, currentLon, currentBearing, isFinished = finished)
        }

        currentLat = endLat
        currentLon = endLon
        currentBearing = endBearing
        return GlideSample(currentLat, currentLon, currentBearing, isFinished = true)
    }

    private fun snapInternal(lat: Double, lon: Double, bearing: Double, nowMs: Long) {
        hasPosition = true
        currentLat = lat
        currentLon = lon
        currentBearing = bearing
        startLat = lat
        startLon = lon
        startBearing = bearing
        endLat = lat
        endLon = lon
        endBearing = bearing
        bearingDelta = 0.0
        segmentStartMs = nowMs
        segmentDurationMs = 0L
        coastVelLatPerSec = 0.0
        coastVelLonPerSec = 0.0
        effectiveMaxCoastSec = 0.0
        canCoast = false
        lastFixArrivalMs = nowMs
        smoothedIntervalMs = DEFAULT_GLIDE_MS.toDouble()
    }

    companion object {
        const val DEFAULT_GLIDE_MS = 1_000L
        const val MIN_GLIDE_MS = 500L
        const val MAX_GLIDE_MS = 2_500L
        const val MAX_BUFFERED_GLIDE_MS = 2_700L
        const val SETTLE_GLIDE_MS = 450L
        const val DURATION_BUFFER_FACTOR = 1.08
        const val INTERVAL_EMA_ALPHA = 0.35

        const val MIN_VALID_DT_MS = 200L
        const val MAX_VALID_DT_MS = 4_000L

        const val MAX_GLIDE_JUMP_METERS = 500.0
        const val MIN_RENDER_DELTA_METERS = 0.05
        const val MIN_BEARING_DELTA_DEG = 0.25

        const val COAST_MIN_SPEED_KMH = 4
        const val MIN_COAST_DISPLACEMENT_METERS = 1.0
        const val MAX_COAST_MS = 1_500L
        const val MAX_COAST_METERS = 30.0

        /** Shortest-arc angular delta in [-180, +180] so 355° -> 5° rotates +10°, not -350°. */
        fun shortestAngleDelta(fromDeg: Double, toDeg: Double): Double {
            var delta = (toDeg - fromDeg) % 360.0
            if (delta > 180.0) delta -= 360.0
            if (delta < -180.0) delta += 360.0
            return delta
        }
    }
}
