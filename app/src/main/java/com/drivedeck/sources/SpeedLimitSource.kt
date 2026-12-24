package com.drivedeck.sources

import android.os.SystemClock
import com.drivedeck.state.SpeedLimitSnapshot
import com.drivedeck.util.GeoMath
import com.drivedeck.util.HttpClient
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

data class RoadLimitInfo(
    val wayId: Long,
    val limitKmh: Int,
    val roadName: String,
    val isFromOsmTag: Boolean
)

/**
 * Pure OSM maxspeed & Pakistan road-type fallback parser (JVM unit-testable).
 */
object SpeedLimitRules {

    private val NON_DRIVABLE_HIGHWAYS = setOf(
        "footway", "path", "steps", "cycleway", "pedestrian", "bridleway", "track", "construction"
    )

    private val ROAD_PRIORITY = mapOf(
        "motorway" to 7,
        "trunk" to 6,
        "primary" to 5,
        "secondary" to 4,
        "tertiary" to 3,
        "motorway_link" to 3,
        "trunk_link" to 3,
        "primary_link" to 2,
        "unclassified" to 2,
        "residential" to 1,
        "service" to 0,
        "living_street" to 0
    )

    fun parseOsmMaxSpeed(raw: String?): Int? {
        val text = raw?.trim()?.lowercase(Locale.US).orEmpty()
        if (text.isEmpty() || text == "none" || text == "signals" || text == "variable") return null

        // National / implicit zone tags
        if (text.contains("motorway")) return 120
        if (text.contains("urban")) return 50
        if (text.contains("rural")) return 80

        val numericPart = Regex("""\d+""").find(text)?.value?.toIntOrNull() ?: return null
        val kmh = if (text.contains("mph")) {
            (numericPart * 1.60934).roundToInt()
        } else {
            numericPart
        }
        return kmh.takeIf { it in 10..180 }
    }

    /**
     * Pakistan-calibrated speed limit defaults when OSM `maxspeed` is missing.
     */
    fun defaultLimitForHighway(highway: String?): Int? {
        val type = highway?.trim()?.lowercase(Locale.US).orEmpty()
        if (type.isEmpty() || type in NON_DRIVABLE_HIGHWAYS) return null
        return when (type) {
            "motorway" -> 120
            "trunk" -> 80
            "motorway_link", "trunk_link", "primary", "primary_link" -> 60
            "secondary", "secondary_link", "tertiary", "tertiary_link" -> 50
            "residential", "unclassified", "service" -> 40
            "living_street" -> 20
            else -> 50
        }
    }

    fun isDrivableHighway(highway: String?): Boolean {
        val type = highway?.trim()?.lowercase(Locale.US).orEmpty()
        return type.isNotEmpty() && type !in NON_DRIVABLE_HIGHWAYS
    }

    fun priorityOf(highway: String?): Int {
        val type = highway?.trim()?.lowercase(Locale.US).orEmpty()
        return ROAD_PRIORITY[type] ?: 1
    }

    fun formatFallbackRoadName(highway: String?): String = when (highway?.lowercase(Locale.US)) {
        "motorway" -> "Motorway"
        "trunk" -> "Highway"
        "primary" -> "Main Road"
        "secondary", "tertiary" -> "City Road"
        "residential" -> "Residential Street"
        "service" -> "Service Road"
        else -> "Local Road"
    }
}

/**
 * Queries nearby OSM road metadata (Overpass API) only when moving into a new road segment,
 * caches by spatial cell (~150 m), applies Pakistan road-type fallbacks, and supports manual override.
 */
class SpeedLimitSource(
    private val onStateChanged: () -> Unit
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val isFetching = AtomicBoolean(false)

    // Lightweight bounded cell cache ("latCell:lonCell" -> RoadLimitInfo)
    private val cellCache = LinkedHashMap<String, RoadLimitInfo>(64, 0.75f, true)

    @Volatile
    private var lastQueryLat: Double? = null

    @Volatile
    private var lastQueryLon: Double? = null

    @Volatile
    private var lastQueryRealtimeMs: Long = -MIN_REQUERY_INTERVAL_MS

    @Volatile
    private var detectedInfo: RoadLimitInfo? = null

    @Volatile
    private var manualOverrideKmh: Int? = null

    fun onLocationFix(lat: Double, lon: Double, nowRealtimeMs: Long = SystemClock.elapsedRealtime()) {
        val cellKey = toGridKey(lat, lon)
        val cached = synchronized(cellCache) { cellCache[cellKey] }
        if (cached != null) {
            if (detectedInfo != cached) {
                detectedInfo = cached
                onStateChanged()
            }
            return
        }

        val prevLat = lastQueryLat
        val prevLon = lastQueryLon
        val movedEnough = prevLat == null || prevLon == null ||
            GeoMath.haversineMeters(prevLat, prevLon, lat, lon) >= MIN_REQUERY_DISTANCE_METERS
        val cooledDown = (nowRealtimeMs - lastQueryRealtimeMs) >= MIN_REQUERY_INTERVAL_MS

        if (!movedEnough || !cooledDown || isFetching.get()) return

        lastQueryLat = lat
        lastQueryLon = lon
        lastQueryRealtimeMs = nowRealtimeMs
        fetchRoadLimitAsync(lat, lon, cellKey)
    }

    fun setManualOverride(limitKmh: Int?) {
        manualOverrideKmh = limitKmh?.coerceIn(20, 140)
        onStateChanged()
    }

    fun getManualOverride(): Int? = manualOverrideKmh

    fun snapshot(): SpeedLimitSnapshot {
        val override = manualOverrideKmh
        val info = detectedInfo
        return if (override != null) {
            val baseRoad = info?.roadName?.takeIf { it.isNotBlank() } ?: "Manual override"
            SpeedLimitSnapshot(
                limitKmh = override,
                roadName = "$baseRoad · Manual",
                isManualOverride = true
            )
        } else if (info != null) {
            SpeedLimitSnapshot(
                limitKmh = info.limitKmh,
                roadName = info.roadName,
                isManualOverride = false
            )
        } else {
            SpeedLimitSnapshot(
                limitKmh = null,
                roadName = "Detecting road…",
                isManualOverride = false
            )
        }
    }

    fun release() {
        executor.shutdownNow()
    }

    private fun fetchRoadLimitAsync(lat: Double, lon: Double, cellKey: String) {
        if (!isFetching.compareAndSet(false, true)) return
        executor.execute {
            try {
                val parsed = fetchViaNominatimReverse(lat, lon)
                    ?: fetchViaOverpass(lat, lon)
                    ?: return@execute

                synchronized(cellCache) {
                    cellCache[cellKey] = parsed
                    if (cellCache.size > MAX_CACHE_ENTRIES) {
                        val oldestKey = cellCache.keys.firstOrNull()
                        if (oldestKey != null) cellCache.remove(oldestKey)
                    }
                }
                detectedInfo = parsed
                onStateChanged()
            } finally {
                isFetching.set(false)
            }
        }
    }

    /**
     * Fast (~250 ms) OSM road + maxspeed lookup via Nominatim reverse zoom=17 with extratags=1.
     * Throttled to at most once every 12 s and >= 140 m movement, well within Nominatim's 1 req/s limit.
     */
    private fun fetchViaNominatimReverse(lat: Double, lon: Double): RoadLimitInfo? {
        val url = String.format(
            Locale.US,
            "https://nominatim.openstreetmap.org/reverse?lat=%.6f&lon=%.6f&format=jsonv2&zoom=17&extratags=1&accept-language=en",
            lat,
            lon
        )
        val res = runCatching {
            HttpClient.get(url, headers = mapOf("Accept-Language" to "en"))
        }.getOrNull() ?: return null
        if (!res.isSuccessful || res.body.isBlank()) return null

        return runCatching {
            val root = JSONObject(res.body)
            val category = root.optString("category")
            val type = root.optString("type")
            val address = root.optJSONObject("address")
            val extra = root.optJSONObject("extratags")

            val highwayClass = if (category == "highway" && SpeedLimitRules.isDrivableHighway(type)) {
                type
            } else {
                "secondary"
            }

            val osmMax = SpeedLimitRules.parseOsmMaxSpeed(extra?.optString("maxspeed"))
            val fallback = SpeedLimitRules.defaultLimitForHighway(highwayClass) ?: 50
            val roadName = address?.optString("road")?.takeIf { it.isNotBlank() }
                ?: root.optString("name").takeIf { it.isNotBlank() }
                ?: SpeedLimitRules.formatFallbackRoadName(highwayClass)

            RoadLimitInfo(
                wayId = root.optLong("osm_id", 0L),
                limitKmh = osmMax ?: fallback,
                roadName = roadName,
                isFromOsmTag = osmMax != null
            )
        }.getOrNull()
    }

    private fun fetchViaOverpass(lat: Double, lon: Double): RoadLimitInfo? {
        val query = String.format(
            Locale.US,
            "[out:json][timeout:5];way(around:65,%.6f,%.6f)[\"highway\"];out tags center;",
            lat,
            lon
        )
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        for (endpoint in OVERPASS_ENDPOINTS) {
            val res = runCatching { HttpClient.get("$endpoint?data=$encodedQuery") }.getOrNull()
            if (res != null && res.isSuccessful && res.body.isNotBlank()) {
                val parsed = runCatching { parseOverpassBestRoad(res.body, lat, lon) }.getOrNull()
                if (parsed != null) return parsed
            }
        }
        return null
    }

    private fun parseOverpassBestRoad(json: String, carLat: Double, carLon: Double): RoadLimitInfo? {
        val root = JSONObject(json)
        val elements = root.optJSONArray("elements") ?: return null

        var bestInfo: RoadLimitInfo? = null
        var bestScore = Double.NEGATIVE_INFINITY

        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val tags = el.optJSONObject("tags") ?: continue
            val highway = tags.optString("highway")
            if (!SpeedLimitRules.isDrivableHighway(highway)) continue

            val osmMax = SpeedLimitRules.parseOsmMaxSpeed(tags.optString("maxspeed"))
            val fallbackMax = SpeedLimitRules.defaultLimitForHighway(highway) ?: continue
            val finalLimit = osmMax ?: fallbackMax

            val name = tags.optString("name").takeIf { it.isNotBlank() }
                ?: tags.optString("name:en").takeIf { it.isNotBlank() }
                ?: tags.optString("ref").takeIf { it.isNotBlank() }
                ?: SpeedLimitRules.formatFallbackRoadName(highway)

            val center = el.optJSONObject("center")
            val distPenalty = if (center != null) {
                val cLat = center.optDouble("lat", carLat)
                val cLon = center.optDouble("lon", carLon)
                GeoMath.haversineMeters(carLat, carLon, cLat, cLon) / 50.0
            } else {
                0.0
            }

            // Favor higher road classes & explicit maxspeed tags while respecting proximity
            val score = SpeedLimitRules.priorityOf(highway) * 3.0 +
                (if (osmMax != null) 1.5 else 0.0) - distPenalty

            if (score > bestScore) {
                bestScore = score
                bestInfo = RoadLimitInfo(
                    wayId = el.optLong("id", 0L),
                    limitKmh = finalLimit,
                    roadName = name,
                    isFromOsmTag = osmMax != null
                )
            }
        }
        return bestInfo
    }

    private fun toGridKey(lat: Double, lon: Double): String {
        // ~150 m grid cells (0.0014 deg lat ~= 155 m)
        val latCell = (lat / 0.0014).roundToInt()
        val lonCell = (lon / 0.0014).roundToInt()
        return "$latCell:$lonCell"
    }

    companion object {
        private val OVERPASS_ENDPOINTS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter"
        )
        private const val MIN_REQUERY_DISTANCE_METERS = 140.0
        private const val MIN_REQUERY_INTERVAL_MS = 12_000L
        private const val MAX_CACHE_ENTRIES = 120
    }
}
