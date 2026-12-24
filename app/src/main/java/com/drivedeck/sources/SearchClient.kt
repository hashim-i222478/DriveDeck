package com.drivedeck.sources

import com.drivedeck.util.HttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

enum class PlaceSource {
    RECENT, PHOTON, NOMINATIM
}

data class PlaceResult(
    val name: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double,
    val source: PlaceSource
)

/**
 * Pure JSON parsers for Photon & Nominatim responses (JVM unit-testable without network).
 */
object SearchParsers {

    fun parsePhotonResponse(json: String): List<PlaceResult> {
        val results = ArrayList<PlaceResult>()
        val root = JSONObject(json)
        val features = root.optJSONArray("features") ?: return results
        for (i in 0 until features.length()) {
            val feature = features.optJSONObject(i) ?: continue
            val geom = feature.optJSONObject("geometry") ?: continue
            val coords = geom.optJSONArray("coordinates") ?: continue
            if (coords.length() < 2) continue
            val lon = coords.optDouble(0, Double.NaN)
            val lat = coords.optDouble(1, Double.NaN)
            if (!lat.isFinite() || !lon.isFinite()) continue

            val props = feature.optJSONObject("properties") ?: JSONObject()
            val name = props.optString("name").takeIf { it.isNotBlank() }
                ?: props.optString("street").takeIf { it.isNotBlank() }
                ?: props.optString("city").takeIf { it.isNotBlank() }
                ?: continue

            val subtitleParts = listOf(
                props.optString("street"),
                props.optString("district"),
                props.optString("city"),
                props.optString("state"),
                props.optString("country")
            ).filter { it.isNotBlank() && !it.equals(name, ignoreCase = true) }
                .distinct()

            results.add(
                PlaceResult(
                    name = name,
                    subtitle = subtitleParts.joinToString(", "),
                    latitude = lat,
                    longitude = lon,
                    source = PlaceSource.PHOTON
                )
            )
        }
        return results
    }

    fun parseNominatimResponse(json: String): List<PlaceResult> {
        val results = ArrayList<PlaceResult>()
        val arr = JSONArray(json)
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val lat = obj.optString("lat").toDoubleOrNull() ?: continue
            val lon = obj.optString("lon").toDoubleOrNull() ?: continue
            val displayName = obj.optString("display_name")
            val primary = obj.optString("name").takeIf { it.isNotBlank() }
                ?: displayName.substringBefore(',').trim().ifEmpty { continue }
            val subtitle = displayName.substringAfter(',', "").trim()

            results.add(
                PlaceResult(
                    name = primary,
                    subtitle = subtitle,
                    latitude = lat,
                    longitude = lon,
                    source = PlaceSource.NOMINATIM
                )
            )
        }
        return results
    }
}

/**
 * Dual free-tier geocoding client following OSM usage policy strictly:
 * - Photon: debounced type-as-you-go suggestions biased near current GPS
 * - Nominatim: ONLY on explicit Enter/Submit, enforced at <= 1 req/sec with custom User-Agent
 */
class SearchClient {

    private val nominatimLock = Any()
    private var lastNominatimRequestMs = 0L

    fun autocompletePhoton(
        query: String,
        biasLat: Double?,
        biasLon: Double?,
        limit: Int = 6
    ): List<PlaceResult> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()

        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val url = buildString {
            append("https://photon.komoot.io/api/?q=").append(encoded)
            append("&limit=").append(limit)
            if (biasLat != null && biasLon != null) {
                append("&lat=").append(biasLat).append("&lon=").append(biasLon)
            }
        }
        val res = HttpClient.get(url)
        if (!res.isSuccessful || res.body.isBlank()) return emptyList()
        return runCatching { SearchParsers.parsePhotonResponse(res.body) }.getOrDefault(emptyList())
    }

    fun searchNominatim(
        query: String,
        biasLat: Double?,
        biasLon: Double?,
        limit: Int = 6
    ): List<PlaceResult> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()

        // Enforce Nominatim's strict <= 1 request/second policy across the entire app
        synchronized(nominatimLock) {
            val now = System.currentTimeMillis()
            val waitMs = NOMINATIM_MIN_INTERVAL_MS - (now - lastNominatimRequestMs)
            if (waitMs > 0L) {
                runCatching { Thread.sleep(waitMs) }
            }
            lastNominatimRequestMs = System.currentTimeMillis()
        }

        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val url = buildString {
            append("https://nominatim.openstreetmap.org/search?q=").append(encoded)
            append("&format=jsonv2&limit=").append(limit).append("&addressdetails=1")
            if (biasLat != null && biasLon != null) {
                // Soft viewbox bias (~1.5 deg around current location) without excluding wider Pakistan results
                val left = biasLon - 1.5
                val right = biasLon + 1.5
                val top = biasLat + 1.5
                val bottom = biasLat - 1.5
                append("&viewbox=").append(left).append(',').append(top)
                    .append(',').append(right).append(',').append(bottom)
            }
        }
        val res = HttpClient.get(url)
        if (!res.isSuccessful || res.body.isBlank()) return emptyList()
        return runCatching { SearchParsers.parseNominatimResponse(res.body) }.getOrDefault(emptyList())
    }

    companion object {
        private const val NOMINATIM_MIN_INTERVAL_MS = 1_100L
    }
}
