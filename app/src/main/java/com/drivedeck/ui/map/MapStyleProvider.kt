package com.drivedeck.ui.map

import android.content.Context
import org.maplibre.android.maps.Style
import java.io.File

/**
 * Resolves either OpenFreeMap's online dark style or a self-contained offline Protomaps
 * dark vector style backed by a local `pakistan.pmtiles` archive via `pmtiles://file://`.
 */
object MapStyleProvider {

    const val ONLINE_GOOGLE_NIGHT_ASSET = "asset://map_style_google_night.json"
    const val ONLINE_DAY_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
    const val DEFAULT_PMTILES_FILENAME = "pakistan.pmtiles"

    fun defaultOfflineMapFile(context: Context): File {
        val baseDir = context.getExternalFilesDir(null) ?: context.filesDir
        val mapsDir = File(baseDir, "maps")
        if (!mapsDir.exists()) {
            mapsDir.mkdirs()
        }
        return File(mapsDir, DEFAULT_PMTILES_FILENAME)
    }

    fun resolveOfflineFile(context: Context, customPath: String?): File {
        val trimmed = customPath?.trim().orEmpty()
        return if (trimmed.isNotEmpty()) File(trimmed) else defaultOfflineMapFile(context)
    }

    fun hasOfflineMap(context: Context, customPath: String?): Boolean {
        val file = resolveOfflineFile(context, customPath)
        return file.exists() && file.isFile && file.length() > 0L
    }

    fun buildStyle(
        context: Context,
        preferOffline: Boolean,
        customPath: String?,
        isDarkTheme: Boolean = true
    ): Pair<Style.Builder, Boolean> {
        if (preferOffline) {
            val file = resolveOfflineFile(context, customPath)
            if (file.exists() && file.isFile && file.length() > 0L) {
                val styleJson = buildOfflineProtomapsJson(file.absolutePath, isDarkTheme)
                return Style.Builder().fromJson(styleJson) to true
            }
        }
        val uri = if (isDarkTheme) ONLINE_GOOGLE_NIGHT_ASSET else ONLINE_DAY_STYLE_URL
        return Style.Builder().fromUri(uri) to false
    }

    /**
     * Minimal zero-network vector style compatible with Protomaps v3/v4 PMTiles builds,
     * supporting both Night and Daylight palettes without requiring remote glyph servers.
     */
    private fun buildOfflineProtomapsJson(absolutePath: String, isDark: Boolean): String {
        val normalizedPath = absolutePath.replace("\\", "/")
        val pmtilesUri = "pmtiles://file://$normalizedPath"
        val bg = if (isDark) "#0E141B" else "#EEF2F6"
        val park = if (isDark) "#13261E" else "#C8E6C9"
        val water = if (isDark) "#0A1E30" else "#90CAF9"
        val bldg = if (isDark) "#151D26" else "#DCE3EB"
        val rMinor = if (isDark) "#202A36" else "#FFFFFF"
        val rMed = if (isDark) "#2C394A" else "#F8FAFC"
        val rMajor = if (isDark) "#3A4B61" else "#FFE082"
        val rHwy = if (isDark) "#B58238" else "#FFB74D"

        return """
            {
              "version": 8,
              "name": "DriveDeck Offline",
              "sources": {
                "protomaps": {
                  "type": "vector",
                  "url": "$pmtilesUri"
                }
              },
              "layers": [
                {
                  "id": "background",
                  "type": "background",
                  "paint": { "background-color": "$bg" }
                },
                {
                  "id": "earth",
                  "type": "fill",
                  "source": "protomaps",
                  "source-layer": "earth",
                  "paint": { "fill-color": "$bg" }
                },
                {
                  "id": "parks",
                  "type": "fill",
                  "source": "protomaps",
                  "source-layer": "landuse",
                  "filter": ["any",
                    ["in", "kind", "park", "forest", "grass", "garden", "recreation_ground", "wood"],
                    ["in", "pmap:kind", "park", "forest", "grass", "garden", "recreation_ground"]
                  ],
                  "paint": { "fill-color": "$park" }
                },
                {
                  "id": "water",
                  "type": "fill",
                  "source": "protomaps",
                  "source-layer": "water",
                  "paint": { "fill-color": "$water" }
                },
                {
                  "id": "buildings",
                  "type": "fill",
                  "source": "protomaps",
                  "source-layer": "buildings",
                  "minzoom": 13,
                  "paint": {
                    "fill-color": "$bldg",
                    "fill-opacity": 0.85
                  }
                },
                {
                  "id": "roads_minor",
                  "type": "line",
                  "source": "protomaps",
                  "source-layer": "roads",
                  "filter": ["any",
                    ["in", "kind", "minor_road", "other", "path", "service"],
                    ["in", "pmap:kind", "minor_road", "other"]
                  ],
                  "layout": { "line-cap": "round", "line-join": "round" },
                  "paint": {
                    "line-color": "$rMinor",
                    "line-width": ["interpolate", ["linear"], ["zoom"], 12, 1.0, 16, 4.0]
                  }
                },
                {
                  "id": "roads_medium",
                  "type": "line",
                  "source": "protomaps",
                  "source-layer": "roads",
                  "filter": ["any",
                    ["in", "kind", "medium_road"],
                    ["in", "pmap:kind", "medium_road"]
                  ],
                  "layout": { "line-cap": "round", "line-join": "round" },
                  "paint": {
                    "line-color": "$rMed",
                    "line-width": ["interpolate", ["linear"], ["zoom"], 10, 1.5, 16, 6.5]
                  }
                },
                {
                  "id": "roads_major",
                  "type": "line",
                  "source": "protomaps",
                  "source-layer": "roads",
                  "filter": ["any",
                    ["in", "kind", "major_road"],
                    ["in", "pmap:kind", "major_road"]
                  ],
                  "layout": { "line-cap": "round", "line-join": "round" },
                  "paint": {
                    "line-color": "$rMajor",
                    "line-width": ["interpolate", ["linear"], ["zoom"], 8, 1.8, 16, 9.0]
                  }
                },
                {
                  "id": "roads_highway",
                  "type": "line",
                  "source": "protomaps",
                  "source-layer": "roads",
                  "filter": ["any",
                    ["in", "kind", "highway"],
                    ["in", "pmap:kind", "highway"]
                  ],
                  "layout": { "line-cap": "round", "line-join": "round" },
                  "paint": {
                    "line-color": "$rHwy",
                    "line-width": ["interpolate", ["linear"], ["zoom"], 6, 2.0, 16, 11.0]
                  }
                }
              ]
            }
        """.trimIndent()
    }
}
