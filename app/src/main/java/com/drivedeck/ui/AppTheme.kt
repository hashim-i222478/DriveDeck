package com.drivedeck.ui

/**
 * Top-level visual dashboard themes sharing 100% of DriveDeck's core services and features.
 */
enum class AppTheme(
    val storageKey: String,
    val title: String,
    val subtitle: String,
    val usesNightMode: Boolean
) {
    CLASSIC_DARK(
        storageKey = "classic_dark",
        title = "Classic Dark",
        subtitle = "3-panel dashboard + Google Night map",
        usesNightMode = true
    ),
    CLASSIC_LIGHT(
        storageKey = "classic_light",
        title = "Classic Light",
        subtitle = "3-panel daylight dashboard + bright map",
        usesNightMode = false
    ),
    VOLT_DRIVE(
        storageKey = "volt_drive",
        title = "Volt Drive",
        subtitle = "Full-bleed map + acid-lime split HUD",
        usesNightMode = true
    );

    companion object {
        fun fromKey(key: String?): AppTheme {
            return entries.firstOrNull { it.storageKey == key } ?: CLASSIC_DARK
        }
    }
}
