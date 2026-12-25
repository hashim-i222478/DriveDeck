package com.drivedeck.ui.overlays

import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.drivedeck.R
import com.drivedeck.databinding.OverlayTripsClassicBinding
import com.drivedeck.databinding.OverlayTripsVoltBinding
import com.drivedeck.sources.SavedTripRecord
import com.drivedeck.state.DashboardState
import com.drivedeck.storage.PrefsStore
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Dual-theme Trips & Live Telemetry overlay:
 * - Classic (Dark & Light): 2-column card layout with centered speed hero, 2x2 drive stats,
 *   sky-blue Save CTA, 3-column summary header, elevated trip cards, and Show earlier / Clear log footer.
 * - Volt Drive: full-bleed dark translucent scrim over live map, giant light-weight speed hero,
 *   acid-lime GPS status, translucent table-style history card, and unified bottom current-drive dock.
 */
class VehicleOverlayController(
    private val context: Context,
    private val prefsStore: PrefsStore,
    private val onResetTrip: () -> SavedTripRecord?,
    private val getSavedTrips: () -> List<SavedTripRecord>,
    private val onClearHistory: () -> Unit,
    private val onClose: () -> Unit
) {
    private var classicBinding: OverlayTripsClassicBinding? = null
    private var voltBinding: OverlayTripsVoltBinding? = null
    private var tripsAdapter: SavedTripsAdapter? = null
    private var showAllTrips: Boolean = false

    private val timeOnlyFormat = SimpleDateFormat("h:mm a", Locale.ENGLISH)
    private val dateTimeFormat = SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH)

    fun createView(parent: ViewGroup, currentState: DashboardState): View {
        clear()
        showAllTrips = false
        val isVolt = prefsStore.isVoltThemeEnabled()
        val inflater = LayoutInflater.from(context)

        val adapter = SavedTripsAdapter(
            isVolt = isVolt,
            formatTimestamp = { epochMs -> formatRelativeTimestamp(epochMs) }
        )
        tripsAdapter = adapter

        if (isVolt) {
            val b = OverlayTripsVoltBinding.inflate(inflater, parent, false)
            voltBinding = b
            b.rvVoltSavedTrips.layoutManager = LinearLayoutManager(context)
            b.rvVoltSavedTrips.adapter = adapter

            b.btnCloseVoltTrips.setOnClickListener {
                clear()
                onClose()
            }
            b.btnVoltResetTrip.setOnClickListener { handleSaveAndReset() }
            b.btnVoltClearHistory.setOnClickListener { handleClearHistory() }
            b.btnVoltToggleEarlier.setOnClickListener {
                showAllTrips = !showAllTrips
                renderSavedTrips()
            }

            updateState(currentState)
            renderSavedTrips()
            return b.root
        } else {
            val b = OverlayTripsClassicBinding.inflate(inflater, parent, false)
            classicBinding = b
            b.rvClassicSavedTrips.layoutManager = LinearLayoutManager(context)
            b.rvClassicSavedTrips.adapter = adapter

            b.btnCloseClassicTrips.setOnClickListener {
                clear()
                onClose()
            }
            b.btnClassicResetTrip.setOnClickListener { handleSaveAndReset() }
            b.btnClassicClearHistory.setOnClickListener { handleClearHistory() }
            b.btnClassicToggleEarlier.setOnClickListener {
                showAllTrips = !showAllTrips
                renderSavedTrips()
            }

            updateState(currentState)
            renderSavedTrips()
            return b.root
        }
    }

    fun updateState(state: DashboardState) {
        val loc = state.location
        val trip = state.trip

        val speedText = loc.speedKmh.toString()
        val distText = String.format(Locale.US, "%.1f km", trip.distanceKm)
        val movingText = "${trip.movingTimeMinutes / 60}h ${trip.movingTimeMinutes % 60}m"
        val avgText = "${trip.averageSpeedKmh} km/h"
        val maxText = "${trip.maxSpeedKmh} km/h"

        val gpsStatusText = if (loc.hasFix) {
            if (loc.satellitesVisible > 0) {
                "GPS locked · ${loc.satellitesUsed} of ${loc.satellitesVisible} satellites"
            } else {
                "GPS locked"
            }
        } else {
            "Waiting for GPS fix · ${loc.satellitesUsed} of ${loc.satellitesVisible} satellites"
        }

        val coordsText = buildString {
            append("${loc.compassCardinal} ${loc.bearingDeg}°")
            loc.accuracyMeters?.let {
                append(String.format(Locale.US, " · ±%.1f m", it))
            }
            if (loc.latitude != null && loc.longitude != null) {
                append(String.format(Locale.US, " · %.5f, %.5f", loc.latitude, loc.longitude))
            }
        }

        classicBinding?.let { b ->
            b.tvClassicGpsStatus.text = gpsStatusText
            b.tvClassicLiveSpeed.text = speedText
            b.tvClassicLiveDist.text = distText
            b.tvClassicLiveMovingTime.text = movingText
            b.tvClassicLiveAvg.text = avgText
            b.tvClassicLiveMax.text = maxText
            b.tvClassicGpsCoords.text = coordsText
        }

        voltBinding?.let { b ->
            b.tvVoltLiveSpeed.text = speedText
            b.tvVoltGpsStatus.text = gpsStatusText
            b.tvVoltGpsCoords.text = coordsText
            b.tvVoltLiveDist.text = distText
            b.tvVoltLiveMovingTime.text = movingText
            b.tvVoltLiveAvg.text = avgText
            b.tvVoltLiveMax.text = maxText
        }
    }

    fun clear() {
        classicBinding = null
        voltBinding = null
        tripsAdapter = null
    }

    private fun handleSaveAndReset() {
        val saved = onResetTrip()
        val msg = if (saved != null) {
            String.format(Locale.US, "Saved %.1f km trip and reset", saved.distanceKm)
        } else {
            "Current trip reset"
        }
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        renderSavedTrips()
    }

    private fun handleClearHistory() {
        onClearHistory()
        showAllTrips = false
        Toast.makeText(context, "Trip history cleared", Toast.LENGTH_SHORT).show()
        renderSavedTrips()
    }

    private fun renderSavedTrips() {
        val trips = getSavedTrips()
        val totalDist = trips.sumOf { it.distanceKm }
        val topSpeed = trips.maxOfOrNull { it.maxSpeedKmh } ?: 0
        val topSpeedSuspect = topSpeed >= SUSPECT_GPS_SPEED_KMH
        val topSpeedLabel = if (topSpeedSuspect) "Top speed, check GPS" else "Top speed"
        val distText = String.format(Locale.US, "%.1f km", totalDist)
        val topSpeedText = "$topSpeed km/h"

        val hiddenCount = (trips.size - INITIAL_VISIBLE_TRIPS).coerceAtLeast(0)
        val visibleTrips = if (showAllTrips || hiddenCount == 0) {
            trips
        } else {
            trips.take(INITIAL_VISIBLE_TRIPS)
        }
        val toggleText = if (showAllTrips) {
            "Show fewer drives"
        } else {
            val noun = if (hiddenCount == 1) "drive" else "drives"
            "Show $hiddenCount earlier $noun"
        }

        classicBinding?.let { b ->
            b.tvClassicSummaryCount.text = trips.size.toString()
            b.tvClassicSummaryDist.text = distText
            b.tvClassicSummaryTopLabel.text = topSpeedLabel
            b.tvClassicSummaryTopSpeed.text = topSpeedText

            b.btnClassicClearHistory.visibility = if (trips.isEmpty()) View.GONE else View.VISIBLE
            b.btnClassicToggleEarlier.visibility = if (hiddenCount > 0) View.VISIBLE else View.GONE
            b.btnClassicToggleEarlier.text = toggleText
            b.classicFooterRow.visibility = if (trips.isEmpty()) View.GONE else View.VISIBLE

            if (trips.isEmpty()) {
                b.rvClassicSavedTrips.visibility = View.GONE
                b.tvClassicEmptyTrips.visibility = View.VISIBLE
            } else {
                b.rvClassicSavedTrips.visibility = View.VISIBLE
                b.tvClassicEmptyTrips.visibility = View.GONE
                tripsAdapter?.submit(visibleTrips)
            }
        }

        voltBinding?.let { b ->
            val driveWord = if (trips.size == 1) "drive" else "drives"
            b.tvVoltSummaryCount.text = "${trips.size} $driveWord"
            b.tvVoltSummaryDist.text = distText
            b.tvVoltSummaryTopLabel.text = topSpeedLabel
            b.tvVoltSummaryTopSpeed.text = topSpeedText

            b.btnVoltClearHistory.visibility = if (trips.isEmpty()) View.GONE else View.VISIBLE
            b.btnVoltToggleEarlier.visibility = if (hiddenCount > 0) View.VISIBLE else View.GONE
            b.btnVoltToggleEarlier.text = toggleText

            if (trips.isEmpty()) {
                b.rvVoltSavedTrips.visibility = View.GONE
                b.tvVoltEmptyTrips.visibility = View.VISIBLE
            } else {
                b.rvVoltSavedTrips.visibility = View.VISIBLE
                b.tvVoltEmptyTrips.visibility = View.GONE
                tripsAdapter?.submit(visibleTrips)
            }
        }
    }

    private fun formatRelativeTimestamp(epochMs: Long): String {
        val target = Calendar.getInstance().apply { timeInMillis = epochMs }
        val today = Calendar.getInstance()
        val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val date = Date(epochMs)

        return when {
            sameDay(target, today) -> "Today, ${timeOnlyFormat.format(date)}"
            sameDay(target, yesterday) -> "Yesterday, ${timeOnlyFormat.format(date)}"
            else -> dateTimeFormat.format(date)
        }
    }

    private fun sameDay(a: Calendar, b: Calendar): Boolean {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    private class SavedTripsAdapter(
        private val isVolt: Boolean,
        private val formatTimestamp: (Long) -> String
    ) : RecyclerView.Adapter<SavedTripsAdapter.Holder>() {

        private var items: List<SavedTripRecord> = emptyList()

        fun submit(next: List<SavedTripRecord>) {
            items = next
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val layoutRes = if (isVolt) {
                R.layout.item_saved_trip_volt
            } else {
                R.layout.item_saved_trip_classic
            }
            val view = LayoutInflater.from(parent.context).inflate(layoutRes, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            val ctx = holder.itemView.context

            holder.distance.text = String.format(Locale.US, "%.1f km", item.distanceKm)
            holder.date.text = formatTimestamp(item.startedAtEpochMs)

            val totalMins = (item.movingTimeMs / 60_000L).toInt()
            holder.time.text = if (totalMins >= 60) {
                "${totalMins / 60}h ${totalMins % 60}m"
            } else {
                "$totalMins min"
            }
            holder.avg.text = "${item.averageSpeedKmh} km/h"
            holder.max.text = "${item.maxSpeedKmh} km/h"

            val suspect = item.maxSpeedKmh >= SUSPECT_GPS_SPEED_KMH
            if (suspect) {
                holder.max.setTextColor(AMBER_WARN_COLOR)
                holder.maxLabel.text = "Max, check GPS"
            } else {
                val normalColor = if (isVolt) {
                    Color.WHITE
                } else {
                    ContextCompat.getColor(ctx, R.color.text_primary)
                }
                holder.max.setTextColor(normalColor)
                holder.maxLabel.text = "Max"
            }

            holder.divider?.visibility = if (position == items.lastIndex) View.GONE else View.VISIBLE
        }

        override fun getItemCount(): Int = items.size

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val distance: TextView = view.findViewById(R.id.tvTripItemDistance)
            val date: TextView = view.findViewById(R.id.tvTripItemDate)
            val time: TextView = view.findViewById(R.id.tvTripItemTime)
            val avg: TextView = view.findViewById(R.id.tvTripItemAvg)
            val max: TextView = view.findViewById(R.id.tvTripItemMax)
            val maxLabel: TextView = view.findViewById(R.id.tvTripItemMaxLabel)
            val divider: View? = view.findViewById(R.id.tripItemDivider)
        }
    }

    companion object {
        private const val INITIAL_VISIBLE_TRIPS = 4
        private const val SUSPECT_GPS_SPEED_KMH = 180
        private val AMBER_WARN_COLOR = Color.parseColor("#F59E0B")
    }
}
