package com.drivedeck.state

import android.graphics.Bitmap
import com.drivedeck.sources.ManeuverType
import com.drivedeck.sources.RoutePoint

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
            return location.speedKmh > limit + OVER_LIMIT_TOLERANCE_KMH
        }

    companion object {
        private const val OVER_LIMIT_TOLERANCE_KMH = 3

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
                movingTimeMinutes = 0,
                stoppedTimeMinutes = 0
            ),
            speedLimit = SpeedLimitSnapshot(
                limitKmh = null,
                roadName = "Detecting road…",
                isManualOverride = false
            ),
            route = RouteSnapshot.inactive(),
            media = MediaSnapshot(
                title = "Not playing",
                subtitle = "Start Spotify or any music app",
                positionSec = 0,
                durationSec = 0,
                isPlaying = false,
                activePackageName = null,
                artwork = null,
                requiresNotificationAccess = false
            ),
            weather = WeatherSnapshot(
                temperatureC = null,
                conditionLabel = "Waiting for GPS",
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
    val hasFix: Boolean,
    val altitudeMeters: Int? = null,
    val fixTimestampMs: Long = 0L
)

data class TripSnapshot(
    val distanceKm: Double,
    val averageSpeedKmh: Int,
    val maxSpeedKmh: Int,
    val movingTimeMinutes: Int,
    val stoppedTimeMinutes: Int = 0
)

data class SpeedLimitSnapshot(
    val limitKmh: Int?,
    val roadName: String,
    val isManualOverride: Boolean
)

data class RouteSnapshot(
    val isActive: Boolean,
    val isRouting: Boolean = false,
    val destinationName: String = "",
    val nextTurnDistanceMeters: Int,
    val nextTurnInstruction: String,
    val maneuver: ManeuverType = ManeuverType.STRAIGHT,
    val remainingMinutes: Int,
    val remainingDistanceKm: Double,
    val arrivalTimeLabel: String,
    val routePoints: List<RoutePoint> = emptyList()
) {
    companion object {
        fun inactive(): RouteSnapshot = RouteSnapshot(
            isActive = false,
            isRouting = false,
            destinationName = "",
            nextTurnDistanceMeters = 0,
            nextTurnInstruction = "",
            maneuver = ManeuverType.STRAIGHT,
            remainingMinutes = 0,
            remainingDistanceKm = 0.0,
            arrivalTimeLabel = "",
            routePoints = emptyList()
        )
    }
}

data class QueueTrack(
    val queueId: Long,
    val title: String,
    val subtitle: String
)

data class MediaSnapshot(
    val title: String,
    val subtitle: String,
    val positionSec: Int,
    val durationSec: Int,
    val isPlaying: Boolean,
    val activePackageName: String?,
    val artwork: Bitmap? = null,
    val requiresNotificationAccess: Boolean = false,
    val queue: List<QueueTrack> = emptyList(),
    val shuffleEnabled: Boolean = false,
    val repeatEnabled: Boolean = false
)

data class WeatherForecastSlot(
    val timeLabel: String,
    val temperatureC: Int,
    val conditionLabel: String
)

data class WeatherSnapshot(
    val temperatureC: Int?,
    val conditionLabel: String,
    val cityName: String,
    val rainChancePercent: Int? = null,
    val sunsetLabel: String? = null,
    val forecastSlots: List<WeatherForecastSlot> = emptyList()
) {
    fun formatTopBar(): String {
        val temp = temperatureC?.let { "${it}°C" } ?: "--°C"
        return "$temp · $conditionLabel · $cityName"
    }
}

data class ConnectivitySnapshot(
    val phonePaired: Boolean
)
