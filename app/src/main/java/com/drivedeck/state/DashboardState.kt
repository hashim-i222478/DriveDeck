package com.drivedeck.state

/**
 * Single immutable snapshot rendered by [com.drivedeck.ui.DashboardActivity] at most once per second.
 * Owned exclusively by [com.drivedeck.service.DriveDeckService].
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
        /** Clean live starting state before the first GPS fix arrives. */
        fun initialLive(): DashboardState = DashboardState(
            location = LocationSnapshot(
                latitude = null,
                longitude = null,
                accuracyMeters = null,
                speedKmh = 0,
                bearingDeg = 0,
                compassCardinal = "N",
                satellitesUsed = 0,
                satellitesVisible = 0,
                hasFix = false
            ),
            trip = TripSnapshot(
                distanceKm = 0.0,
                averageSpeedKmh = 0,
                maxSpeedKmh = 0,
                movingTimeMinutes = 0
            ),
            speedLimit = SpeedLimitSnapshot(
                limitKmh = null,
                roadName = "Phase 5: OSM limits",
                isManualOverride = false
            ),
            route = RouteSnapshot(
                isActive = false,
                nextTurnDistanceMeters = 0,
                nextTurnInstruction = "",
                remainingMinutes = 0,
                remainingDistanceKm = 0.0,
                arrivalTimeLabel = ""
            ),
            media = MediaSnapshot(
                title = "Not playing",
                subtitle = "Media controls arrive in Phase 3",
                positionSec = 0,
                durationSec = 0,
                isPlaying = false,
                activePackageName = null
            ),
            weather = WeatherSnapshot(
                temperatureC = null,
                conditionLabel = "Weather in Phase 5",
                cityName = "DriveDeck"
            ),
            connectivity = ConnectivitySnapshot(
                phonePaired = false
            ),
            isPreviewMode = false
        )
    }
}

data class LocationSnapshot(
    val latitude: Double?,
    val longitude: Double?,
    val accuracyMeters: Float?,
    val speedKmh: Int,
    val bearingDeg: Int,
    val compassCardinal: String,
    val satellitesUsed: Int,
    val satellitesVisible: Int,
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
