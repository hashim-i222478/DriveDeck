package com.drivedeck.sources

import com.drivedeck.state.WeatherSnapshot
import com.drivedeck.storage.PrefsStore
import com.drivedeck.util.GeoMath
import com.drivedeck.util.HttpClient
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Pure WMO weather code mapper for Open-Meteo responses (JVM unit-testable).
 */
object WeatherCodeMapper {
    fun describe(wmoCode: Int): String = when (wmoCode) {
        0 -> "Clear"
        1 -> "Mainly Clear"
        2 -> "Partly Cloudy"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        51, 53, 55, 56, 57 -> "Drizzle"
        61, 63, 65, 66, 67 -> "Rain"
        71, 73, 75, 77 -> "Snow"
        80, 81, 82 -> "Showers"
        85, 86 -> "Snow Showers"
        95, 96, 99 -> "Thunderstorm"
        else -> "Clear"
    }
}

/**
 * Fetches live temperature & sky condition from Open-Meteo (free, no key, non-commercial)
 * every 30 minutes (or after moving > 25 km), plus resolves & caches city name via Nominatim.
 */
class WeatherSource(
    private val prefsStore: PrefsStore,
    private val onStateChanged: () -> Unit
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val isFetching = AtomicBoolean(false)

    @Volatile
    private var currentSnapshot: WeatherSnapshot = loadInitialCached()

    @Volatile
    private var lastFetchEpochMs: Long = prefsStore.getWeatherFetchedAtMs()

    @Volatile
    private var lastFetchLat: Double? = prefsStore.getWeatherLat()

    @Volatile
    private var lastFetchLon: Double? = prefsStore.getWeatherLon()

    fun onLocationFix(lat: Double, lon: Double, nowEpochMs: Long = System.currentTimeMillis()) {
        val expired = (nowEpochMs - lastFetchEpochMs) >= REFRESH_INTERVAL_MS
        val prevLat = lastFetchLat
        val prevLon = lastFetchLon
        val movedCity = prevLat == null || prevLon == null ||
            GeoMath.haversineMeters(prevLat, prevLon, lat, lon) >= CITY_CHANGE_METERS
        val needsLatinCity = currentSnapshot.cityName.any { it.code > 127 }

        if (!expired && !movedCity && !needsLatinCity) return
        if (!isFetching.compareAndSet(false, true)) return

        executor.execute {
            try {
                val url = String.format(
                    Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code&timezone=auto",
                    lat,
                    lon
                )
                val res = runCatching { HttpClient.get(url) }.getOrNull() ?: return@execute
                if (!res.isSuccessful || res.body.isBlank()) return@execute

                val root = JSONObject(res.body)
                val current = root.optJSONObject("current") ?: return@execute
                val tempDouble = current.optDouble("temperature_2m", Double.NaN)
                if (!tempDouble.isFinite()) return@execute
                val tempC = tempDouble.roundToInt()
                val wmoCode = current.optInt("weather_code", 0)
                val condition = WeatherCodeMapper.describe(wmoCode)

                val city = if (movedCity || needsLatinCity || currentSnapshot.cityName == DEFAULT_PLACEHOLDER_CITY) {
                    fetchCityName(lat, lon) ?: currentSnapshot.cityName
                } else {
                    currentSnapshot.cityName
                }

                val updated = WeatherSnapshot(
                    temperatureC = tempC,
                    conditionLabel = condition,
                    cityName = city
                )
                currentSnapshot = updated
                lastFetchEpochMs = System.currentTimeMillis()
                lastFetchLat = lat
                lastFetchLon = lon

                prefsStore.saveWeatherCache(
                    tempC = tempC,
                    condition = condition,
                    city = city,
                    lat = lat,
                    lon = lon,
                    fetchedAtMs = lastFetchEpochMs
                )
                onStateChanged()
            } finally {
                isFetching.set(false)
            }
        }
    }

    fun snapshot(): WeatherSnapshot = currentSnapshot

    fun release() {
        executor.shutdownNow()
    }

    private fun loadInitialCached(): WeatherSnapshot {
        val cached = prefsStore.loadWeatherCache()
        return if (cached != null) {
            WeatherSnapshot(
                temperatureC = cached.tempC,
                conditionLabel = cached.condition,
                cityName = cached.city
            )
        } else {
            WeatherSnapshot(
                temperatureC = null,
                conditionLabel = "Waiting for GPS",
                cityName = DEFAULT_PLACEHOLDER_CITY
            )
        }
    }

    private fun fetchCityName(lat: Double, lon: Double): String? {
        val url = String.format(
            Locale.US,
            "https://nominatim.openstreetmap.org/reverse?lat=%.4f&lon=%.4f&format=jsonv2&zoom=10&accept-language=en",
            lat,
            lon
        )
        val res = runCatching {
            HttpClient.get(url, headers = mapOf("Accept-Language" to "en"))
        }.getOrNull() ?: return null
        if (!res.isSuccessful || res.body.isBlank()) return null
        return runCatching {
            val address = JSONObject(res.body).optJSONObject("address") ?: return@runCatching null
            address.optString("city").takeIf { it.isNotBlank() }
                ?: address.optString("town").takeIf { it.isNotBlank() }
                ?: address.optString("county").takeIf { it.isNotBlank() }
                ?: address.optString("state").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    companion object {
        private const val REFRESH_INTERVAL_MS = 30L * 60L * 1_000L
        private const val CITY_CHANGE_METERS = 25_000.0
        private const val DEFAULT_PLACEHOLDER_CITY = "DriveDeck"
    }
}
