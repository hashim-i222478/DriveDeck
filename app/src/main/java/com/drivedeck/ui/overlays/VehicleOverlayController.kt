package com.drivedeck.ui.overlays

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import com.drivedeck.R
import com.drivedeck.databinding.OverlayVehicleBinding
import com.drivedeck.sources.SavedTripRecord
import com.drivedeck.state.DashboardState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Displays live GPS/trip telemetry, saved trip history from the flat file,
 * and a one-tap Save & Reset Trip control.
 */
class VehicleOverlayController(
    private val context: Context,
    private val onResetTrip: () -> SavedTripRecord?,
    private val getSavedTrips: () -> List<SavedTripRecord>,
    private val onClose: () -> Unit
) {
    private var activeBinding: OverlayVehicleBinding? = null
    private val dateFormat = SimpleDateFormat("dd MMM HH:mm", Locale.ENGLISH)

    fun createView(parent: ViewGroup, currentState: DashboardState): View {
        val binding = OverlayVehicleBinding.inflate(LayoutInflater.from(context), parent, false)
        activeBinding = binding

        binding.btnCloseVehicle.setOnClickListener {
            activeBinding = null
            onClose()
        }

        binding.btnResetTrip.setOnClickListener {
            val saved = onResetTrip()
            val msg = if (saved != null) {
                String.format(Locale.US, "Saved %.1f km trip and reset", saved.distanceKm)
            } else {
                "Current trip reset"
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            renderSavedTrips(binding)
        }

        updateState(currentState)
        renderSavedTrips(binding)
        return binding.root
    }

    fun updateState(state: DashboardState) {
        val binding = activeBinding ?: return
        val loc = state.location
        val trip = state.trip
        val coords = if (loc.latitude != null && loc.longitude != null) {
            String.format(Locale.US, "%.5f, %.5f", loc.latitude, loc.longitude)
        } else {
            "--"
        }
        val accuracy = loc.accuracyMeters?.let { String.format(Locale.US, "±%.1f m", it) } ?: "--"

        binding.tvLiveTelemetry.text = buildString {
            appendLine("GPS Fix       : ${if (loc.hasFix) "LOCKED" else "SEARCHING"}")
            appendLine("Satellites    : ${loc.satellitesUsed} used / ${loc.satellitesVisible} visible")
            appendLine("Accuracy      : $accuracy (gate < 20 m)")
            appendLine("Coordinates   : $coords")
            appendLine("Speed         : ${loc.speedKmh} km/h")
            appendLine("Heading       : ${loc.compassCardinal} ${loc.bearingDeg}°")
            appendLine()
            appendLine("Trip Distance : ${String.format(Locale.US, "%.2f km", trip.distanceKm)}")
            appendLine("Moving Time   : ${trip.movingTimeMinutes / 60}h ${trip.movingTimeMinutes % 60}m")
            appendLine("Average Speed : ${trip.averageSpeedKmh} km/h")
            appendLine("Max Speed     : ${trip.maxSpeedKmh} km/h")
        }
    }

    fun clear() {
        activeBinding = null
    }

    private fun renderSavedTrips(binding: OverlayVehicleBinding) {
        val trips = getSavedTrips()
        if (trips.isEmpty()) {
            binding.tvSavedTrips.text = context.getString(R.string.vehicle_no_saved_trips)
            return
        }
        binding.tvSavedTrips.text = buildString {
            for (record in trips) {
                val whenStr = dateFormat.format(Date(record.startedAtEpochMs))
                val mins = (record.movingTimeMs / 60_000L).toInt()
                appendLine(
                    String.format(
                        Locale.US,
                        "%s  |  %.1f km  |  %d min  |  avg %d  |  max %d km/h",
                        whenStr,
                        record.distanceKm,
                        mins,
                        record.averageSpeedKmh,
                        record.maxSpeedKmh
                    )
                )
            }
        }
    }
}
