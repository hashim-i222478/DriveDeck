package com.drivedeck.ui.overlays

import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.drivedeck.R
import com.drivedeck.databinding.OverlayFocusModeBinding
import com.drivedeck.sources.ManeuverType
import com.drivedeck.state.DashboardState
import java.util.Locale

/**
 * Pure-black, amber-accented Simplified Focus Display for distraction-free night or highway driving.
 */
class FocusModeController(
    private val context: Context,
    private val onExitToDashboard: () -> Unit,
    private val onOpenFullMap: () -> Unit,
    private val onPlayPause: () -> Unit,
    private val onNext: () -> Unit
) {
    private var binding: OverlayFocusModeBinding? = null

    fun isActive(): Boolean = binding != null

    fun createView(parent: ViewGroup, state: DashboardState, clockText: String): View {
        val b = OverlayFocusModeBinding.inflate(LayoutInflater.from(context), parent, false)
        binding = b

        b.btnFocusExit.setOnClickListener { onExitToDashboard() }
        b.btnFocusFullMap.setOnClickListener { onOpenFullMap() }
        b.btnFocusPlayPause.setOnClickListener { onPlayPause() }
        b.btnFocusNext.setOnClickListener { onNext() }

        updateClock(clockText)
        updateState(state)
        return b.root
    }

    fun clear() {
        binding = null
    }

    fun updateClock(clockText: String) {
        if (clockText.isNotBlank()) {
            binding?.tvFocusClock?.text = clockText
        }
    }

    fun updateState(state: DashboardState) {
        val b = binding ?: return

        // Top-right temperature
        val temp = state.weather.temperatureC
        b.tvFocusTemp.text = if (temp != null) "$temp°C" else "--°C"

        // Left: Giant speed + speed limit
        val speed = state.location.speedKmh
        val limit = state.speedLimit.limitKmh
        b.tvFocusSpeed.text = speed.toString()
        b.tvFocusSpeed.setTextColor(
            if (state.isOverSpeedLimit) Color.parseColor("#EF4444") else Color.parseColor("#FFB347")
        )
        b.tvFocusSpeedMeta.text = when {
            limit != null && state.isOverSpeedLimit -> "km/h · limit $limit (${speed - limit} over)"
            limit != null -> "km/h · limit $limit"
            else -> "km/h"
        }

        // Right: Turn instruction when navigating, or live trip/road summary when idle
        val route = state.route
        if (route.isActive) {
            b.ivFocusManeuver.setImageResource(resolveManeuverIcon(route.maneuver))
            b.tvFocusPrimaryRight.text = if (route.isRouting) {
                "Routing…"
            } else {
                formatTurnDistance(route.nextTurnDistanceMeters)
            }
            b.tvFocusSecondaryRight.text = route.nextTurnInstruction
        } else {
            b.ivFocusManeuver.setImageResource(R.drawable.ic_nav_map)
            b.tvFocusPrimaryRight.text = String.format(Locale.US, "%.1f km", state.trip.distanceKm)
            b.tvFocusSecondaryRight.text = state.speedLimit.roadName
        }

        // Bottom-left: Track + ETA (or artist/subtitle)
        val media = state.media
        b.tvFocusTrack.text = media.title
        b.tvFocusSubMeta.text = if (route.isActive && !route.isRouting) {
            "${route.remainingMinutes} min left · arrive ${route.arrivalTimeLabel}"
        } else {
            media.subtitle
        }

        // Bottom-right: Play/Pause label
        b.btnFocusPlayPause.text = if (media.isPlaying) "Pause" else "Play"
    }

    private fun resolveManeuverIcon(maneuver: ManeuverType): Int = when (maneuver) {
        ManeuverType.LEFT, ManeuverType.SLIGHT_LEFT -> R.drawable.ic_turn_left
        ManeuverType.RIGHT, ManeuverType.SLIGHT_RIGHT -> R.drawable.ic_turn_right
        ManeuverType.ROUNDABOUT -> R.drawable.ic_turn_roundabout
        ManeuverType.UTURN -> R.drawable.ic_turn_uturn
        ManeuverType.ARRIVE -> R.drawable.ic_turn_arrive
        ManeuverType.STRAIGHT -> R.drawable.ic_turn_straight
    }

    private fun formatTurnDistance(meters: Int): String {
        return if (meters >= 1000) {
            String.format(Locale.US, "%.1f km", meters / 1000.0)
        } else {
            "$meters m"
        }
    }
}
