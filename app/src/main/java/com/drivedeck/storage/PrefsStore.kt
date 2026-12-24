package com.drivedeck.storage

import android.content.Context
import android.content.SharedPreferences

data class ActiveTripBackup(
    val distanceMeters: Double,
    val movingTimeMs: Long,
    val maxSpeedKmh: Int,
    val startedAtEpochMs: Long
)

data class WeatherCache(
    val tempC: Int,
    val condition: String,
    val city: String,
    val lat: Double,
    val lon: Double,
    val fetchedAtMs: Long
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

    fun isOfflineMapEnabled(): Boolean = prefs.getBoolean(KEY_MAP_OFFLINE_ENABLED, false)

    fun setOfflineMapEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MAP_OFFLINE_ENABLED, enabled).apply()
    }

    fun getOfflineMapPath(): String? = prefs.getString(KEY_MAP_OFFLINE_PATH, null)

    fun setOfflineMapPath(path: String?) {
        prefs.edit().putString(KEY_MAP_OFFLINE_PATH, path?.trim()?.ifEmpty { null }).apply()
    }

    fun getOrsApiKey(): String = prefs.getString(KEY_ORS_API_KEY, "").orEmpty().trim()

    fun setOrsApiKey(key: String) {
        prefs.edit().putString(KEY_ORS_API_KEY, key.trim()).apply()
    }

    fun isBootAutoStartEnabled(): Boolean = prefs.getBoolean(KEY_BOOT_AUTO_START, true)

    fun setBootAutoStartEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BOOT_AUTO_START, enabled).apply()
    }

    fun isDarkThemeEnabled(): Boolean = prefs.getBoolean(KEY_DARK_THEME_ENABLED, true)

    fun setDarkThemeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_THEME_ENABLED, enabled).apply()
    }

    fun getSpeedometerStyleKey(): String = prefs.getString(KEY_SPEEDOMETER_STYLE, "arc_ring").orEmpty()

    fun setSpeedometerStyleKey(key: String) {
        prefs.edit().putString(KEY_SPEEDOMETER_STYLE, key).apply()
    }

    fun saveWeatherCache(
        tempC: Int,
        condition: String,
        city: String,
        lat: Double,
        lon: Double,
        fetchedAtMs: Long
    ) {
        prefs.edit()
            .putBoolean(KEY_WEATHER_VALID, true)
            .putInt(KEY_WEATHER_TEMP, tempC)
            .putString(KEY_WEATHER_COND, condition)
            .putString(KEY_WEATHER_CITY, city)
            .putLong(KEY_WEATHER_LAT_BITS, java.lang.Double.doubleToRawLongBits(lat))
            .putLong(KEY_WEATHER_LON_BITS, java.lang.Double.doubleToRawLongBits(lon))
            .putLong(KEY_WEATHER_FETCHED_MS, fetchedAtMs)
            .apply()
    }

    fun loadWeatherCache(): WeatherCache? {
        if (!prefs.getBoolean(KEY_WEATHER_VALID, false)) return null
        val lat = java.lang.Double.longBitsToDouble(prefs.getLong(KEY_WEATHER_LAT_BITS, 0L))
        val lon = java.lang.Double.longBitsToDouble(prefs.getLong(KEY_WEATHER_LON_BITS, 0L))
        return WeatherCache(
            tempC = prefs.getInt(KEY_WEATHER_TEMP, 0),
            condition = prefs.getString(KEY_WEATHER_COND, "Clear").orEmpty(),
            city = prefs.getString(KEY_WEATHER_CITY, "DriveDeck").orEmpty(),
            lat = lat,
            lon = lon,
            fetchedAtMs = prefs.getLong(KEY_WEATHER_FETCHED_MS, 0L)
        )
    }

    fun getWeatherFetchedAtMs(): Long = prefs.getLong(KEY_WEATHER_FETCHED_MS, 0L)

    fun getWeatherLat(): Double? {
        if (!prefs.getBoolean(KEY_WEATHER_VALID, false)) return null
        return java.lang.Double.longBitsToDouble(prefs.getLong(KEY_WEATHER_LAT_BITS, 0L))
    }

    fun getWeatherLon(): Double? {
        if (!prefs.getBoolean(KEY_WEATHER_VALID, false)) return null
        return java.lang.Double.longBitsToDouble(prefs.getLong(KEY_WEATHER_LON_BITS, 0L))
    }

    companion object {
        private const val PREFS_NAME = "drivedeck_prefs"
        private const val KEY_TRIP_DIST_BITS = "trip_distance_bits"
        private const val KEY_TRIP_MOVING_MS = "trip_moving_ms"
        private const val KEY_TRIP_MAX_SPEED = "trip_max_speed"
        private const val KEY_TRIP_STARTED_AT = "trip_started_at"
        private const val KEY_MAP_OFFLINE_ENABLED = "map_offline_enabled"
        private const val KEY_MAP_OFFLINE_PATH = "map_offline_path"
        private const val KEY_ORS_API_KEY = "ors_api_key"
        private const val KEY_BOOT_AUTO_START = "boot_auto_start"
        private const val KEY_DARK_THEME_ENABLED = "dark_theme_enabled"
        private const val KEY_SPEEDOMETER_STYLE = "speedometer_style"
        private const val KEY_WEATHER_VALID = "weather_valid"
        private const val KEY_WEATHER_TEMP = "weather_temp"
        private const val KEY_WEATHER_COND = "weather_cond"
        private const val KEY_WEATHER_CITY = "weather_city"
        private const val KEY_WEATHER_LAT_BITS = "weather_lat_bits"
        private const val KEY_WEATHER_LON_BITS = "weather_lon_bits"
        private const val KEY_WEATHER_FETCHED_MS = "weather_fetched_ms"
    }
}
