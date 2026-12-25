package com.drivedeck.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import com.drivedeck.R
import com.drivedeck.databinding.ActivityDashboardBinding
import com.drivedeck.sources.ManeuverType
import com.drivedeck.state.DashboardState
import com.drivedeck.ui.anim.UiAnimator
import com.drivedeck.ui.views.SpeedometerStyle
import java.util.Locale

/**
 * Pure stateless renderer that binds an immutable [DashboardState] snapshot to the dashboard views.
 */
class DashboardRenderer(
    private val context: Context,
    private val binding: ActivityDashboardBinding
) {
    private var lastArtwork: Bitmap? = null
    private var lastVoltArtwork: Bitmap? = null
    private var lastLeftPanelBgRes: Int = R.drawable.bg_panel_card
    private var isFullscreenMap: Boolean = false
    private var isVoltMode: Boolean = false
    private var isVoltTripExpanded: Boolean = false
    private var centerMode: CenterPanelMode = CenterPanelMode.MAP
    private val centerSlideInterpolator = DecelerateInterpolator(1.6f)

    fun setFullscreenMap(fullscreen: Boolean) {
        isFullscreenMap = fullscreen
    }

    fun setVoltMode(volt: Boolean) {
        isVoltMode = volt
    }

    fun setVoltTripExpanded(expanded: Boolean) {
        isVoltTripExpanded = expanded
    }

    fun setCenterPanelMode(mode: CenterPanelMode, animate: Boolean = false) {
        val previousMode = centerMode
        centerMode = mode
        val center = binding.panelCenter
        val tabs = listOf(
            CenterPanelMode.MAP to center.tabCenterMap,
            CenterPanelMode.TRIP to center.tabCenterTrip,
            CenterPanelMode.WEATHER to center.tabCenterWeather,
            CenterPanelMode.COMPASS to center.tabCenterCompass
        )
        val primary = ContextCompat.getColor(context, R.color.text_primary)
        val secondary = ContextCompat.getColor(context, R.color.text_secondary)
        for ((m, tv) in tabs) {
            val active = m == mode
            tv.isSelected = active
            tv.setTextColor(if (active) primary else secondary)
        }

        val targetMode = if (isFullscreenMap) CenterPanelMode.MAP else mode
        val layers = mapOf(
            CenterPanelMode.MAP to center.centerMapLayer,
            CenterPanelMode.TRIP to center.centerTripLayer,
            CenterPanelMode.WEATHER to center.centerWeatherLayer,
            CenterPanelMode.COMPASS to center.centerCompassLayer
        )

        val shouldAnimate = animate && !isFullscreenMap && previousMode != targetMode
        val direction = if (targetMode.ordinal >= previousMode.ordinal) 1f else -1f
        val slidePx = 26f * context.resources.displayMetrics.density

        for ((layerMode, view) in layers) {
            UiAnimator.cancel(view)
            if (layerMode == targetMode) {
                view.visibility = View.VISIBLE
                if (shouldAnimate) {
                    view.alpha = 0f
                    view.translationX = slidePx * direction
                    view.scaleX = 0.97f
                    view.scaleY = 0.97f
                    UiAnimator.animateView(view)
                        .alpha(1f)
                        .translationX(0f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(240L)
                        .setInterpolator(centerSlideInterpolator)
                        .start()
                } else {
                    view.alpha = 1f
                    view.translationX = 0f
                    view.scaleX = 1f
                    view.scaleY = 1f
                }
            } else if (shouldAnimate && layerMode == previousMode && view.visibility == View.VISIBLE) {
                UiAnimator.animateView(view)
                    .alpha(0f)
                    .translationX(-slidePx * 0.7f * direction)
                    .scaleX(0.98f)
                    .scaleY(0.98f)
                    .setDuration(180L)
                    .setInterpolator(centerSlideInterpolator)
                    .withEndAction {
                        val activeTarget = if (isFullscreenMap) CenterPanelMode.MAP else centerMode
                        if (layerMode != activeTarget) {
                            view.visibility = View.GONE
                            view.alpha = 1f
                            view.translationX = 0f
                            view.scaleX = 1f
                            view.scaleY = 1f
                        }
                    }
                    .start()
            } else {
                view.visibility = View.GONE
                view.alpha = 1f
                view.translationX = 0f
                view.scaleX = 1f
                view.scaleY = 1f
            }
        }
    }

    init {
        val radiusPx = 14f * context.resources.displayMetrics.density
        binding.panelRight.ivAlbumArt.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }
        binding.panelRight.ivAlbumArt.clipToOutline = true

        val voltArtRadiusPx = 12f * context.resources.displayMetrics.density
        binding.panelCenter.voltHud.voltMiniOrb.setCompactMode(true)
        binding.panelCenter.voltHud.voltMiniArtContainer.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, voltArtRadiusPx)
            }
        }
        binding.panelCenter.voltHud.voltMiniArtContainer.clipToOutline = true
    }

    fun render(state: DashboardState) {
        renderTopBar(state)
        renderLeftPanel(state)
        renderCenterPanel(state)
        renderRightPanel(state)
    }

    private fun renderTopBar(state: DashboardState) {
        binding.topBar.tvWeather.text = state.weather.formatTopBar()
    }

    private fun renderLeftPanel(state: DashboardState) {
        val left = binding.panelLeft
        left.speedometerView.setSpeed(
            speedKmh = state.location.speedKmh,
            isOverLimit = state.isOverSpeedLimit,
            limitKmh = state.speedLimit.limitKmh,
            roadName = state.speedLimit.roadName
        )

        val isLimitFocus = left.speedometerView.getStyle() == SpeedometerStyle.LIMIT_FOCUS
        left.speedLimitContainer.visibility = if (isLimitFocus) View.GONE else View.VISIBLE

        val desiredBgRes = if (isLimitFocus && state.isOverSpeedLimit) {
            R.drawable.bg_panel_card_over_limit
        } else {
            R.drawable.bg_panel_card
        }
        if (lastLeftPanelBgRes != desiredBgRes) {
            left.leftPanelRoot.setBackgroundResource(desiredBgRes)
            lastLeftPanelBgRes = desiredBgRes
        }

        left.tvTripDistance.text = String.format(Locale.US, "%.1f km", state.trip.distanceKm)
        left.tvAvgSpeed.text = "${state.trip.averageSpeedKmh} km/h"
        left.speedLimitSign.setLimit(state.speedLimit.limitKmh)
        left.tvRoadName.text = state.speedLimit.roadName
    }

    private fun renderCenterPanel(state: DashboardState) {
        val center = binding.panelCenter
        val route = state.route

        // Compact dashboard overlays (only visible when NOT in full-screen map mode)
        val compactRouteVis = if (!isFullscreenMap && route.isActive) View.VISIBLE else View.GONE
        center.turnCard.visibility = compactRouteVis
        center.etaCard.visibility = compactRouteVis

        if (route.isActive) {
            val iconRes = resolveManeuverIcon(route.maneuver)
            val distText = if (route.isRouting) "Routing…" else formatTurnDistance(route.nextTurnDistanceMeters)
            val etaMinText = if (route.isRouting) "--" else "${route.remainingMinutes} min"
            val distKmText = if (route.isRouting) {
                route.destinationName
            } else {
                String.format(Locale.US, "%.1f km", route.remainingDistanceKm)
            }

            center.ivTurnIcon.setImageResource(iconRes)
            center.tvTurnDistance.text = distText
            center.tvTurnStreet.text = route.nextTurnInstruction
            center.tvEtaMinutes.text = etaMinText
            center.tvEtaDistance.text = distKmText
            center.tvEtaArrival.text = context.getString(R.string.arrive_fmt, route.arrivalTimeLabel)

            // Full-screen HUD turn & ETA cards
            val hud = center.fullMapHud
            hud.fullTurnCard.visibility = View.VISIBLE
            hud.fullEtaCard.visibility = View.VISIBLE
            hud.ivFullTurnIcon.setImageResource(iconRes)
            hud.tvFullTurnDistance.text = distText
            hud.tvFullTurnStreet.text = route.nextTurnInstruction
            hud.tvFullEtaMinutes.text = etaMinText
            hud.tvFullEtaMeta.text = if (route.isRouting) {
                route.destinationName
            } else {
                "$distKmText · arrive ${route.arrivalTimeLabel}"
            }
        } else {
            center.fullMapHud.fullTurnCard.visibility = View.GONE
            center.fullMapHud.fullEtaCard.visibility = View.GONE
        }

        // Always keep Full-Screen HUD speed & mini-music live-synced
        val hud = center.fullMapHud
        val speed = state.location.speedKmh
        val limit = state.speedLimit.limitKmh
        val overBy = if (limit != null && speed > limit) speed - limit else 0

        hud.tvFullSpeed.text = speed.toString()
        hud.tvFullSpeed.setTextColor(
            ContextCompat.getColor(
                context,
                if (state.isOverSpeedLimit) R.color.alert_red else R.color.text_primary
            )
        )
        hud.tvFullSpeedSub.text = if (overBy > 0) "km/h · $overBy over" else "km/h"
        hud.fullSpeedLimitSign.setLimit(limit)

        val media = state.media
        hud.tvFullMusicTitle.text = media.title
        hud.tvFullMusicSubtitle.text = media.subtitle
        hud.btnFullMediaPlayPause.setImageResource(
            if (media.isPlaying) R.drawable.ic_media_pause else R.drawable.ic_media_play
        )

        // Center Trip / Weather / Compass card data
        renderCenterTrip(state)
        renderCenterWeather(state)
        renderCenterCompass(state)

        // Volt Drive HUD sync
        if (isVoltMode) {
            renderVoltHud(state)
        }
    }

    private fun renderVoltHud(state: DashboardState) {
        val v = binding.panelCenter.voltHud
        val route = state.route
        val speed = state.location.speedKmh
        val limit = state.speedLimit.limitKmh
        val overBy = if (limit != null && speed > limit) speed - limit else 0

        if (route.isActive) {
            v.voltTurnGroup.visibility = View.VISIBLE
            v.ivVoltTurnIcon.setImageResource(resolveManeuverIcon(route.maneuver))
            v.tvVoltTurnDistance.text =
                if (route.isRouting) "Routing…" else formatTurnDistance(route.nextTurnDistanceMeters)
            v.tvVoltTurnStreet.text = route.nextTurnInstruction
        } else {
            v.voltTurnGroup.visibility = View.GONE
        }

        v.tvVoltSpeed.text = speed.toString()
        v.voltSpeedLimitSign.setLimit(limit)
        if (state.isOverSpeedLimit && overBy > 0) {
            v.tvVoltLimitStatus.text = "$overBy over the limit"
            v.tvVoltLimitStatus.setTextColor(ContextCompat.getColor(context, R.color.alert_red))
        } else {
            v.tvVoltLimitStatus.text =
                if (limit != null) "Speed limit $limit" else context.getString(R.string.label_speed_limit)
            v.tvVoltLimitStatus.setTextColor(Color.parseColor("#9CA3AF"))
        }
        v.tvVoltRoadName.text = state.speedLimit.roadName

        val w = state.weather
        val tempLabel = w.temperatureC?.let { "${it}°" } ?: "--°"
        v.tvVoltWeather.text = "$tempLabel ${w.cityName}"

        // Trip card vs ETA pill on the right
        if (isVoltTripExpanded) {
            v.voltTripCard.visibility = View.VISIBLE
            v.voltEtaCard.visibility = View.GONE
        } else {
            v.voltTripCard.visibility = View.GONE
            v.voltEtaCard.visibility = if (route.isActive) View.VISIBLE else View.GONE
        }

        if (route.isActive) {
            v.tvVoltEtaMinutes.text = if (route.isRouting) "--" else "${route.remainingMinutes} min"
            v.tvVoltEtaMeta.text = if (route.isRouting) {
                route.destinationName
            } else {
                String.format(Locale.US, "%.1f km · %s", route.remainingDistanceKm, route.arrivalTimeLabel)
            }
        }

        val trip = state.trip
        v.tvVoltTripDistance.text = String.format(Locale.US, "%.1f", trip.distanceKm)
        v.tvVoltDriveTime.text = formatHoursMinutes(trip.movingTimeMinutes)
        v.tvVoltStoppedTime.text = formatHoursMinutes(trip.stoppedTimeMinutes)
        v.tvVoltAvgSpeed.text = trip.averageSpeedKmh.toString()
        v.tvVoltMaxSpeed.text = trip.maxSpeedKmh.toString()

        // Bottom unified media bar
        val media = state.media
        if (media.artwork != null) {
            if (lastVoltArtwork !== media.artwork) {
                v.ivVoltMiniArt.setImageBitmap(media.artwork)
                lastVoltArtwork = media.artwork
            }
            v.ivVoltMiniArt.visibility = View.VISIBLE
            v.voltMiniOrb.visibility = View.GONE
        } else {
            if (lastVoltArtwork != null) {
                v.ivVoltMiniArt.setImageDrawable(null)
                lastVoltArtwork = null
            }
            v.ivVoltMiniArt.visibility = View.GONE
            v.voltMiniOrb.visibility = View.VISIBLE
        }
        v.tvVoltTrackTitle.text = media.title
        v.tvVoltTrackSubtitle.text = media.subtitle
        v.btnVoltMediaPlayPause.setImageResource(
            if (media.isPlaying) R.drawable.ic_media_pause else R.drawable.ic_media_play
        )
    }

    private fun renderCenterTrip(state: DashboardState) {
        val center = binding.panelCenter
        val trip = state.trip
        center.tvCenterTripDist.text = String.format(Locale.US, "%.1f km", trip.distanceKm)
        center.tvCenterDriveTime.text = formatHoursMinutes(trip.movingTimeMinutes)
        center.tvCenterStoppedTime.text = formatHoursMinutes(trip.stoppedTimeMinutes)
        center.tvCenterAvgSpeed.text = "${trip.averageSpeedKmh} km/h"
        center.tvCenterMaxSpeed.text = "${trip.maxSpeedKmh} km/h"
    }

    private fun renderCenterWeather(state: DashboardState) {
        val center = binding.panelCenter
        val w = state.weather
        center.tvCenterWeatherCity.text = "${w.cityName} now"
        val tempStr = w.temperatureC?.let { "${it}°C" } ?: "--°C"
        center.tvCenterWeatherNow.text = "$tempStr ${w.conditionLabel}"
        center.ivCenterWeatherHero.setImageResource(resolveWeatherIcon(w.conditionLabel))

        val slotViews = listOf(
            Triple(center.tvForecastTime1, center.tvForecastTemp1, Pair(center.tvForecastCond1, center.ivForecastIcon1)),
            Triple(center.tvForecastTime2, center.tvForecastTemp2, Pair(center.tvForecastCond2, center.ivForecastIcon2)),
            Triple(center.tvForecastTime3, center.tvForecastTemp3, Pair(center.tvForecastCond3, center.ivForecastIcon3))
        )
        for (i in slotViews.indices) {
            val slot = w.forecastSlots.getOrNull(i)
            val (tTime, tTemp, condAndIcon) = slotViews[i]
            val (tCond, ivIcon) = condAndIcon
            if (slot != null) {
                tTime.text = slot.timeLabel
                tTemp.text = "${slot.temperatureC}°"
                tCond.text = slot.conditionLabel
                ivIcon.setImageResource(resolveWeatherIcon(slot.conditionLabel))
            } else {
                tTime.text = "--:--"
                tTemp.text = "--°"
                tCond.text = "—"
                ivIcon.setImageResource(R.drawable.ic_weather_clear)
            }
        }

        center.tvCenterRainChance.text = w.rainChancePercent?.let { "$it%" } ?: "--%"
        center.tvCenterSunset.text = w.sunsetLabel ?: "--:--"
    }

    private fun resolveWeatherIcon(conditionLabel: String): Int = when {
        conditionLabel.contains("Thunderstorm", ignoreCase = true) -> R.drawable.ic_weather_storm
        conditionLabel.contains("Snow", ignoreCase = true) -> R.drawable.ic_weather_snow
        conditionLabel.contains("Drizzle", ignoreCase = true) ||
            conditionLabel.contains("Rain", ignoreCase = true) ||
            conditionLabel.contains("Showers", ignoreCase = true) -> R.drawable.ic_weather_rain
        conditionLabel.contains("Fog", ignoreCase = true) -> R.drawable.ic_weather_fog
        conditionLabel.contains("Partly", ignoreCase = true) -> R.drawable.ic_weather_partly_cloudy
        conditionLabel.contains("Cloudy", ignoreCase = true) -> R.drawable.ic_weather_cloudy
        else -> R.drawable.ic_weather_clear
    }

    private fun renderCenterCompass(state: DashboardState) {
        val center = binding.panelCenter
        val loc = state.location
        center.centerCompassView.setBearing(loc.bearingDeg)
        center.tvCenterHeading.text = "${loc.compassCardinal} ${loc.bearingDeg}°"
        center.tvCenterAltitude.text = loc.altitudeMeters?.let { "$it m" } ?: "-- m"
    }

    private fun formatHoursMinutes(totalMinutes: Int): String {
        val safe = totalMinutes.coerceAtLeast(0)
        val h = safe / 60
        val m = safe % 60
        return String.format(Locale.US, "%d:%02d", h, m)
    }

    private fun resolveManeuverIcon(maneuver: ManeuverType): Int = when (maneuver) {
        ManeuverType.LEFT, ManeuverType.SLIGHT_LEFT -> R.drawable.ic_turn_left
        ManeuverType.RIGHT, ManeuverType.SLIGHT_RIGHT -> R.drawable.ic_turn_right
        ManeuverType.ROUNDABOUT -> R.drawable.ic_turn_roundabout
        ManeuverType.UTURN -> R.drawable.ic_turn_uturn
        ManeuverType.ARRIVE -> R.drawable.ic_turn_arrive
        ManeuverType.STRAIGHT -> R.drawable.ic_turn_straight
    }

    private fun renderRightPanel(state: DashboardState) {
        val right = binding.panelRight
        val media = state.media

        if (media.artwork != null) {
            if (lastArtwork !== media.artwork) {
                right.ivAlbumArt.setImageBitmap(media.artwork)
                lastArtwork = media.artwork
            }
            right.ivAlbumArt.visibility = View.VISIBLE
            right.vinylPlaceholder.visibility = View.GONE
        } else {
            if (lastArtwork != null) {
                right.ivAlbumArt.setImageDrawable(null)
                lastArtwork = null
            }
            right.ivAlbumArt.visibility = View.GONE
            right.vinylPlaceholder.visibility = View.VISIBLE
        }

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
}

enum class DockTab {
    MAP, MEDIA, PHONE, VEHICLE, APPS, SETTINGS
}

enum class CenterPanelMode(val storageKey: String) {
    MAP("map"),
    TRIP("trip"),
    WEATHER("weather"),
    COMPASS("compass");

    companion object {
        fun fromKey(key: String?): CenterPanelMode {
            return entries.firstOrNull { it.storageKey == key } ?: MAP
        }
    }
}
