package com.drivedeck.storage

import android.content.Context
import android.content.SharedPreferences

data class ActiveTripBackup(
    val distanceMeters: Double,
    val movingTimeMs: Long,
    val maxSpeedKmh: Int,
    val startedAtEpochMs: Long
)

/**
 * Lightweight SharedPreferences store for active trip persistence and app settings.
 */
class PrefsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveActiveTrip(
        distanceMeters: Double,
        movingTimeMs: Long,
        maxSpeedKmh: Int,
        startedAtEpochMs: Long
    ) {
        prefs.edit()
            .putLong(KEY_TRIP_DIST_BITS, java.lang.Double.doubleToRawLongBits(distanceMeters))
            .putLong(KEY_TRIP_MOVING_MS, movingTimeMs)
            .putInt(KEY_TRIP_MAX_SPEED, maxSpeedKmh)
            .putLong(KEY_TRIP_STARTED_AT, startedAtEpochMs)
            .apply()
    }

    fun loadActiveTrip(): ActiveTripBackup {
        val distBits = prefs.getLong(KEY_TRIP_DIST_BITS, 0L)
        val dist = if (distBits == 0L) 0.0 else java.lang.Double.longBitsToDouble(distBits)
        val started = prefs.getLong(KEY_TRIP_STARTED_AT, System.currentTimeMillis())
        return ActiveTripBackup(
            distanceMeters = dist.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
            movingTimeMs = prefs.getLong(KEY_TRIP_MOVING_MS, 0L).coerceAtLeast(0L),
            maxSpeedKmh = prefs.getInt(KEY_TRIP_MAX_SPEED, 0).coerceAtLeast(0),
            startedAtEpochMs = started
        )
    }

    companion object {
        private const val PREFS_NAME = "drivedeck_prefs"
        private const val KEY_TRIP_DIST_BITS = "trip_distance_bits"
        private const val KEY_TRIP_MOVING_MS = "trip_moving_ms"
        private const val KEY_TRIP_MAX_SPEED = "trip_max_speed"
        private const val KEY_TRIP_STARTED_AT = "trip_started_at"
    }
}
