package com.drivedeck.ui.views

/**
 * Available speedometer gauge designs selectable via long-press on the speedometer or in Settings.
 */
enum class SpeedometerStyle(
    val storageKey: String,
    val title: String,
    val description: String
) {
    ARC_RING("arc_ring", "Arc ring", "Clean glowing arc. Easy to read."),
    CLASSIC_NEEDLE("classic_needle", "Classic needle", "Analog dial with redline zone."),
    DIGITAL_MINIMAL("digital_minimal", "Digital minimal", "Huge digits and a slim bar."),
    SEGMENTED_RING("segmented_ring", "Segmented ring", "Lit LED blocks, sports cluster."),
    HALF_DIAL("half_dial", "Half dial", "Wide 180° top arch."),
    RISING_BARS("rising_bars", "Rising bars", "Signal ramp bars as speed climbs."),
    LIMIT_FOCUS("limit_focus", "Limit focus", "Big digits, limit sign & alert.");

    companion object {
        fun fromKey(key: String?): SpeedometerStyle {
            return entries.firstOrNull { it.storageKey == key } ?: ARC_RING
        }
    }
}
