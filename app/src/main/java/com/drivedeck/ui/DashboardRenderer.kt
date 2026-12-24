package com.drivedeck.ui

import android.content.Context
import android.view.View
import androidx.core.content.ContextCompat
import com.drivedeck.R
import com.drivedeck.databinding.ActivityDashboardBinding
import com.drivedeck.state.DashboardState
import java.util.Locale

/**
 * Pure stateless renderer that binds an immutable [DashboardState] snapshot to the dashboard views.
 */
class DashboardRenderer(
    private val context: Context,
    private val binding: ActivityDashboardBinding
) {

    fun render(state: DashboardState) {
        renderTopBar(state)
        renderLeftPanel(state)
        renderCenterPanel(state)
        renderRightPanel(state)
    }

    private fun renderTopBar(state: DashboardState) {
        val top = binding.topBar
        top.tvWeather.text = state.weather.formatTopBar()

        if (state.location.hasFix) {
            top.dotGps.setBackgroundResource(R.drawable.dot_status_green)
            top.tvGpsStatus.text = if (state.location.satellitesUsed > 0) {
                context.getString(R.string.gps_satellites_fmt, state.location.satellitesUsed)
            } else {
                context.getString(R.string.gps_locked)
            }
        } else {
            top.dotGps.setBackgroundResource(R.drawable.dot_status_muted)
            top.tvGpsStatus.text = context.getString(R.string.gps_searching)
        }

        if (state.connectivity.phonePaired) {
            top.dotPhone.setBackgroundResource(R.drawable.dot_status_blue)
            top.tvPhoneStatus.text = context.getString(R.string.phone_paired)
        } else {
            top.dotPhone.setBackgroundResource(R.drawable.dot_status_muted)
            top.tvPhoneStatus.text = context.getString(R.string.phone_not_paired)
        }
    }

    private fun renderLeftPanel(state: DashboardState) {
        val left = binding.panelLeft
        left.speedometerView.setSpeed(
            speedKmh = state.location.speedKmh,
            isOverLimit = state.isOverSpeedLimit
        )
        left.tvTripDistance.text = String.format(Locale.US, "%.1f km", state.trip.distanceKm)
        left.tvAvgSpeed.text = "${state.trip.averageSpeedKmh} km/h"
        left.speedLimitSign.setLimit(state.speedLimit.limitKmh)
        left.tvRoadName.text = state.speedLimit.roadName
    }

    private fun renderCenterPanel(state: DashboardState) {
        val center = binding.panelCenter
        val route = state.route
        val routeVisibility = if (route.isActive) View.VISIBLE else View.GONE
        center.turnCard.visibility = routeVisibility
        center.etaCard.visibility = routeVisibility

        if (route.isActive) {
            center.tvTurnDistance.text = formatTurnDistance(route.nextTurnDistanceMeters)
            center.tvTurnStreet.text = route.nextTurnInstruction
            center.tvEtaMinutes.text = "${route.remainingMinutes} min"
            center.tvEtaDistance.text = String.format(Locale.US, "%.1f km", route.remainingDistanceKm)
            center.tvEtaArrival.text = context.getString(R.string.arrive_fmt, route.arrivalTimeLabel)
        }
    }

    private fun renderRightPanel(state: DashboardState) {
        val right = binding.panelRight
        val media = state.media

        right.tvTrackTitle.text = media.title
        right.tvTrackSubtitle.text = media.subtitle
        right.tvMediaElapsed.text = formatMinSec(media.positionSec)
        right.tvMediaDuration.text = formatMinSec(media.durationSec)

        val progress = if (media.durationSec > 0) {
            ((media.positionSec.toFloat() / media.durationSec.toFloat()) * 1000f).toInt()
                .coerceIn(0, 1000)
        } else {
            0
        }
        right.mediaProgressBar.progress = progress
        right.btnMediaPlayPause.setImageResource(
            if (media.isPlaying) R.drawable.ic_media_pause else R.drawable.ic_media_play
        )

        right.tvMaxSpeed.text = "${state.trip.maxSpeedKmh} km/h"
        right.tvDriveTime.text = formatHoursMinutes(state.trip.movingTimeMinutes)
        right.tvHeading.text = "${state.location.compassCardinal} ${state.location.bearingDeg}°"
    }

    fun highlightDockTab(activeTab: DockTab) {
        val dock = binding.bottomDock
        val accent = ContextCompat.getColor(context, R.color.accent_blue)
        val normalIcon = ContextCompat.getColor(context, R.color.text_primary)
        val normalText = ContextCompat.getColor(context, R.color.text_secondary)

        val items = listOf(
            Triple(DockTab.MAP, dock.dockMap, Pair(dock.ivDockMap, dock.tvDockMap)),
            Triple(DockTab.MEDIA, dock.dockMedia, Pair(dock.ivDockMedia, dock.tvDockMedia)),
            Triple(DockTab.PHONE, dock.dockPhone, Pair(dock.ivDockPhone, dock.tvDockPhone)),
            Triple(DockTab.VEHICLE, dock.dockVehicle, Pair(dock.ivDockVehicle, dock.tvDockVehicle)),
            Triple(DockTab.APPS, dock.dockApps, Pair(dock.ivDockApps, dock.tvDockApps)),
            Triple(DockTab.SETTINGS, dock.dockSettings, Pair(dock.ivDockSettings, dock.tvDockSettings))
        )

        for ((tab, container, iconAndText) in items) {
            val selected = tab == activeTab
            container.isSelected = selected
            iconAndText.first.setColorFilter(if (selected) accent else normalIcon)
            iconAndText.second.setTextColor(if (selected) accent else normalText)
        }
    }

    private fun formatTurnDistance(meters: Int): String {
        return if (meters >= 1000) {
            String.format(Locale.US, "%.1f km", meters / 1000.0)
        } else {
            "$meters m"
        }
    }

    private fun formatMinSec(totalSec: Int): String {
        val safe = totalSec.coerceAtLeast(0)
        val m = safe / 60
        val s = safe % 60
        return String.format(Locale.US, "%d:%02d", m, s)
    }

    private fun formatHoursMinutes(totalMinutes: Int): String {
        val safe = totalMinutes.coerceAtLeast(0)
        val h = safe / 60
        val m = safe % 60
        return String.format(Locale.US, "%d:%02d", h, m)
    }
}

enum class DockTab {
    MAP, MEDIA, PHONE, VEHICLE, APPS, SETTINGS
}
