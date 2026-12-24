package com.drivedeck.state

/**
 * Single immutable snapshot rendered by [com.drivedeck.ui.DashboardActivity] at most once per second.
 * In Phase 0 this is populated with a design preview snapshot; Phases 1–5 feed each sub-model from
 * DriveDeckService's live sources without changing the UI contract.
 */
data class DashboardState(
    val location: LocationSnapshot,
    val trip: TripSnapshot,
    val speedLimit: SpeedLimitSnapshot,
    val route: RouteSnapshot,
    val media: MediaSnapshot,
    val weather: WeatherSnapshot,
    val connectivity: ConnectivitySnapshot,
    val isPreviewMode: Boolean = false
) {
    val isOverSpeedLimit: Boolean
        get() {
            val limit = speedLimit.limitKmh ?: return false
            return location.speedKmh > limit
        }

    companion object {
        fun phase0Preview(): DashboardState = DashboardState(
            location = LocationSnapshot(
                speedKmh = 78,
                bearingDeg = 42,
                compassCardinal = "NE",
                satellitesUsed = 12,
                hasFix = true
            ),
            trip = TripSnapshot(
                distanceKm = 42.6,
                averageSpeedKmh = 48,
                maxSpeedKmh = 96,
                movingTimeMinutes = 34
            ),
            speedLimit = SpeedLimitSnapshot(
                limitKmh = 60,
                roadName = "Kashmir Highway",
                isManualOverride = false
            ),
            route = RouteSnapshot(
                isActive = true,
                nextTurnDistanceMeters = 350,
                nextTurnInstruction = "Turn right onto Jinnah Ave",
                remainingMinutes = 18,
                remainingDistanceKm = 9.4,
                arrivalTimeLabel = "14:42"
            ),
            media = MediaSnapshot(
                title = "Midnight Roads",
                subtitle = "Lo-fi Collective · Evening Drive",
                positionSec = 84,
                durationSec = 222,
                isPlaying = true,
                activePackageName = null
            ),
            weather = WeatherSnapshot(
                temperatureC = 19,
                conditionLabel = "Clear",
                cityName = "Islamabad"
            ),
            connectivity = ConnectivitySnapshot(
                phonePaired = true
            ),
            isPreviewMode = true
        )
    }
}

data class LocationSnapshot(
    val speedKmh: Int,
    val bearingDeg: Int,
    val compassCardinal: String,
    val satellitesUsed: Int,
    val hasFix: Boolean
)

data class TripSnapshot(
    val distanceKm: Double,
    val averageSpeedKmh: Int,
    val maxSpeedKmh: Int,
    val movingTimeMinutes: Int
)

data class SpeedLimitSnapshot(
    val limitKmh: Int?,
    val roadName: String,
    val isManualOverride: Boolean
)

data class RouteSnapshot(
    val isActive: Boolean,
    val nextTurnDistanceMeters: Int,
    val nextTurnInstruction: String,
    val remainingMinutes: Int,
    val remainingDistanceKm: Double,
    val arrivalTimeLabel: String
)

data class MediaSnapshot(
    val title: String,
    val subtitle: String,
    val positionSec: Int,
    val durationSec: Int,
    val isPlaying: Boolean,
    val activePackageName: String?
)

data class WeatherSnapshot(
    val temperatureC: Int?,
    val conditionLabel: String,
    val cityName: String
) {
    fun formatTopBar(): String {
        val temp = temperatureC?.let { "${it}°C" } ?: "--°C"
        return "$temp · $conditionLabel · $cityName"
    }
}

data class ConnectivitySnapshot(
    val phonePaired: Boolean
)
