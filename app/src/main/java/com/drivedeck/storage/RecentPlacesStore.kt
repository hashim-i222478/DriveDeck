package com.drivedeck.storage

import android.content.Context
import android.content.SharedPreferences
import com.drivedeck.sources.PlaceResult
import com.drivedeck.sources.PlaceSource
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists recent search destinations locally in SharedPreferences (capped at 15 entries)
 * to eliminate redundant Photon/Nominatim lookups for frequent drives.
 */
class RecentPlacesStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): List<PlaceResult> {
        val raw = prefs.getString(KEY_RECENTS, null) ?: return emptyList()
        val list = ArrayList<PlaceResult>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").takeIf { it.isNotBlank() } ?: continue
                val subtitle = obj.optString("subtitle")
                val lat = obj.optDouble("lat", Double.NaN)
                val lon = obj.optDouble("lon", Double.NaN)
                if (!lat.isFinite() || !lon.isFinite()) continue
                list.add(
                    PlaceResult(
                        name = name,
                        subtitle = subtitle,
                        latitude = lat,
                        longitude = lon,
                        source = PlaceSource.RECENT
                    )
                )
            }
        }
        return list
    }

    fun save(place: PlaceResult) {
        val current = load().toMutableList()
        current.removeAll {
            it.name.equals(place.name, ignoreCase = true) &&
                kotlin.math.abs(it.latitude - place.latitude) < 0.001 &&
                kotlin.math.abs(it.longitude - place.longitude) < 0.001
        }
        current.add(0, place.copy(source = PlaceSource.RECENT))
        val trimmed = current.take(MAX_RECENTS)

        val arr = JSONArray()
        for (item in trimmed) {
            arr.put(
                JSONObject().apply {
                    put("name", item.name)
                    put("subtitle", item.subtitle)
                    put("lat", item.latitude)
                    put("lon", item.longitude)
                }
            )
        }
        prefs.edit().putString(KEY_RECENTS, arr.toString()).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_RECENTS).apply()
    }

    fun saveShortcut(slot: String, place: PlaceResult) {
        val obj = JSONObject().apply {
            put("name", place.name)
            put("subtitle", place.subtitle)
            put("lat", place.latitude)
            put("lon", place.longitude)
        }
        prefs.edit().putString(KEY_SHORTCUT_PREFIX + slot, obj.toString()).apply()
    }

    fun loadShortcut(slot: String): PlaceResult? {
        val raw = prefs.getString(KEY_SHORTCUT_PREFIX + slot, null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            val name = obj.optString("name").takeIf { it.isNotBlank() } ?: return@runCatching null
            val subtitle = obj.optString("subtitle")
            val lat = obj.optDouble("lat", Double.NaN)
            val lon = obj.optDouble("lon", Double.NaN)
            if (!lat.isFinite() || !lon.isFinite()) return@runCatching null
            PlaceResult(
                name = name,
                subtitle = subtitle,
                latitude = lat,
                longitude = lon,
                source = PlaceSource.RECENT
            )
        }.getOrNull()
    }

    companion object {
        private const val PREFS_NAME = "drivedeck_recents"
        private const val KEY_RECENTS = "recent_places_json"
        private const val KEY_SHORTCUT_PREFIX = "shortcut_place_"
        private const val MAX_RECENTS = 15
    }
}
