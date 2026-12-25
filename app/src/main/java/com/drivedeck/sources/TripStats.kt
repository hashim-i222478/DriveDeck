package com.drivedeck.sources

import com.drivedeck.state.TripSnapshot
import com.drivedeck.util.GeoMath
import kotlin.math.roundToInt

/**
 * Persisted summary record for a completed trip saved to the lightweight flat log file.
 */
data class SavedTripRecord(
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val distanceKm: Double,
    val movingTimeMs: Long,
    val averageSpeedKmh: Int,
    val maxSpeedKmh: Int
)

/**
 * Tracks live trip telemetry following DriveDeck's drift-free rules:
 * - Distance accumulates ONLY while moving and only between accepted good fixes (< 20 m)
 * - Moving time accumulates ONLY while moving, so stops/red lights do not drag down average speed
 * - Average speed = distance / movingTime
 */
class TripStats(
    initialDistanceMeters: Double = 0.0,
    initialMovingTimeMs: Long = 0L,
    initialMaxSpeedKmh: Int = 0,
    initialStartedAtEpochMs: Long = System.currentTimeMillis()
) {
    private var distanceMeters: Double = initialDistanceMeters.coerceAtLeast(0.0)
    private var movingTimeMs: Long = initialMovingTimeMs.coerceAtLeast(0L)
    private var stoppedTimeMs: Long = 0L
    private var maxSpeedKmh: Int = initialMaxSpeedKmh.coerceAtLeast(0)
    private var startedAtEpochMs: Long = initialStartedAtEpochMs

    private var lastMovingFix: FilteredFix? = null
    private var lastStationaryElapsedMs: Long = 0L

    fun onFix(fix: FilteredFix) {
        if (!fix.isMoving) {
            // Break the segment while stationary so GPS drift at red lights cannot add distance
            lastMovingFix = null
            if ((distanceMeters > 0.0 || movingTimeMs > 0L) && lastStationaryElapsedMs > 0L) {
                val dtMs = fix.elapsedRealtimeMs - lastStationaryElapsedMs
                if (dtMs in MIN_DELTA_MS..MAX_DELTA_MS) {
                    stoppedTimeMs += dtMs
                }
            }
            lastStationaryElapsedMs = fix.elapsedRealtimeMs
            return
        }
        lastStationaryElapsedMs = 0L

        if (fix.displaySpeedKmh > maxSpeedKmh) {
            maxSpeedKmh = fix.displaySpeedKmh
        }

        val prev = lastMovingFix
        if (prev != null) {
            val dtMs = fix.elapsedRealtimeMs - prev.elapsedRealtimeMs
            if (dtMs in MIN_DELTA_MS..MAX_DELTA_MS) {
                val stepMeters = GeoMath.haversineMeters(
                    prev.latitude,
                    prev.longitude,
                    fix.latitude,
                    fix.longitude
                )
                val impliedKmh = (stepMeters / (dtMs / 1000.0)) * 3.6
                if (stepMeters >= MIN_MOVING_STEP_METERS && impliedKmh <= MAX_SEGMENT_SPEED_KMH) {
                    distanceMeters += stepMeters
                    movingTimeMs += dtMs
                }
            }
        }

        lastMovingFix = fix
    }

    fun snapshot(): TripSnapshot {
        val distanceKm = distanceMeters / 1000.0
        val avgKmh = if (movingTimeMs >= 1_000L && distanceMeters > 0.0) {
            val hours = movingTimeMs / 3_600_000.0
            (distanceKm / hours).roundToInt()
        } else {
            0
        }
        return TripSnapshot(
            distanceKm = distanceKm,
            averageSpeedKmh = avgKmh,
            maxSpeedKmh = maxSpeedKmh,
            movingTimeMinutes = (movingTimeMs / 60_000L).toInt(),
            stoppedTimeMinutes = (stoppedTimeMs / 60_000L).toInt()
        )
    }

    fun rawDistanceMeters(): Double = distanceMeters
    fun rawMovingTimeMs(): Long = movingTimeMs
    fun rawMaxSpeedKmh(): Int = maxSpeedKmh
    fun startedAtEpochMs(): Long = startedAtEpochMs

    /** Builds a record to persist before clearing, or null if the trip was trivial (< 100 m). */
    fun toSavedRecord(endedAtEpochMs: Long = System.currentTimeMillis()): SavedTripRecord? {
        if (distanceMeters < MIN_SAVEABLE_DISTANCE_METERS) return null
        val snap = snapshot()
        return SavedTripRecord(
            startedAtEpochMs = startedAtEpochMs,
            endedAtEpochMs = endedAtEpochMs,
            distanceKm = snap.distanceKm,
            movingTimeMs = movingTimeMs,
            averageSpeedKmh = snap.averageSpeedKmh,
            maxSpeedKmh = snap.maxSpeedKmh
        )
    }

    fun reset(nowEpochMs: Long = System.currentTimeMillis()) {
        distanceMeters = 0.0
        movingTimeMs = 0L
        stoppedTimeMs = 0L
        maxSpeedKmh = 0
        startedAtEpochMs = nowEpochMs
        lastMovingFix = null
        lastStationaryElapsedMs = 0L
    }

    companion object {
        private const val MIN_DELTA_MS = 100L
        private const val MAX_DELTA_MS = 10_000L
        private const val MAX_SEGMENT_SPEED_KMH = 300.0
        private const val MIN_MOVING_STEP_METERS = 0.5
        private const val MIN_SAVEABLE_DISTANCE_METERS = 100.0
    }
}
