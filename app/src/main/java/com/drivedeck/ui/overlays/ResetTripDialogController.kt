package com.drivedeck.ui.overlays

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.drivedeck.databinding.OverlayResetTripBinding
import com.drivedeck.state.TripSnapshot
import java.util.Locale

/**
 * Custom themed confirmation dialog for resetting the active trip.
 * Displays the current trip telemetry before confirming and matches DriveDeck's Dark/Light UI.
 */
class ResetTripDialogController(
    private val context: Context,
    private val onConfirmReset: () -> Unit,
    private val onCancel: () -> Unit
) {
    fun createView(parent: ViewGroup, trip: TripSnapshot): View {
        val binding = OverlayResetTripBinding.inflate(
            LayoutInflater.from(context),
            parent,
            false
        )

        val willSave = trip.distanceKm >= 0.1
        binding.tvResetSubtitle.text = if (willSave) {
            String.format(Locale.US, "Saves %.1f km to Trip History and resets all stats to 0", trip.distanceKm)
        } else {
            "Trips under 0.1 km aren't saved · Resets all stats to 0"
        }

        binding.tvResetTripDist.text = String.format(Locale.US, "%.1f km", trip.distanceKm)
        binding.tvResetTripAvg.text = "${trip.averageSpeedKmh} km/h"
        binding.tvResetTripMax.text = "${trip.maxSpeedKmh} km/h"
        val hours = trip.movingTimeMinutes / 60
        val mins = trip.movingTimeMinutes % 60
        binding.tvResetTripTime.text = String.format(Locale.US, "%d:%02d", hours, mins)

        binding.btnCancelReset.setOnClickListener { onCancel() }
        binding.btnConfirmReset.setOnClickListener { onConfirmReset() }

        return binding.root
    }
}
