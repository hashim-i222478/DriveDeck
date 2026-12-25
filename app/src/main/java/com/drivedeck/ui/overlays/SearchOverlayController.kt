package com.drivedeck.ui.overlays

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.drivedeck.R
import com.drivedeck.databinding.OverlaySearchBinding
import com.drivedeck.sources.PlaceResult
import com.drivedeck.sources.SearchClient
import com.drivedeck.state.RouteSnapshot
import com.drivedeck.storage.PrefsStore
import com.drivedeck.storage.RecentPlacesStore
import com.drivedeck.util.GeoMath
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Modern split-screen destination search & live route preview overlay.
 * Left: "Where to?" pill, Home/Work/Fuel/Food shortcuts, Recents & live Photon/Nominatim results.
 * Right: Transparent over the live MapView, displaying a floating ETA + Start card on selection.
 */
class SearchOverlayController(
    private val context: Context,
    private val recentsStore: RecentPlacesStore,
    private val getBiasCoordinates: () -> Pair<Double?, Double?>,
    private val onPreviewDestination: (PlaceResult) -> Unit,
    private val onCancelPreview: () -> Unit,
    private val onConfirmStart: () -> Unit,
    private val onClose: (hadUnconfirmedPreview: Boolean) -> Unit
) {
    private val prefsStore = PrefsStore(context)
    private val searchClient = SearchClient()
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val requestSeq = AtomicInteger(0)

    private var binding: OverlaySearchBinding? = null
    private var pendingDebounce: Runnable? = null
    private var previewingPlace: PlaceResult? = null
    private var lastFittedRouteKey: String? = null
    private var onFitRoute: ((List<com.drivedeck.sources.RoutePoint>) -> Unit)? = null

    fun setRoutePreviewFitter(fitter: (List<com.drivedeck.sources.RoutePoint>) -> Unit) {
        onFitRoute = fitter
    }

    fun isActive(): Boolean = binding != null

    fun createView(parent: ViewGroup): View {
        val b = OverlaySearchBinding.inflate(LayoutInflater.from(context), parent, false)
        binding = b
        previewingPlace = null
        lastFittedRouteKey = null

        val isVolt = prefsStore.isVoltThemeEnabled()
        applyThemeStyling(b, isVolt)

        val adapter = ResultsAdapter(
            getBiasCoordinates = getBiasCoordinates,
            onClick = { place ->
                hideKeyboard(b.etSearchQuery)
                recentsStore.save(place)
                startPreview(b, place)
            },
            onLongClick = { place ->
                showSaveShortcutDialog(place)
            }
        )

        b.rvSearchResults.layoutManager = LinearLayoutManager(context)
        b.rvSearchResults.adapter = adapter

        fun showRecents() {
            val recents = recentsStore.load()
            adapter.submit(recents)
            b.tvSearchSection.text = if (recents.isEmpty()) "Type a destination" else "Recent"
            b.tvClearRecents.visibility = if (recents.isEmpty()) View.GONE else View.VISIBLE
        }

        fun runSearch(query: String, useNominatim: Boolean) {
            val trimmed = query.trim()
            if (trimmed.length < 2) {
                showRecents()
                return
            }
            val token = requestSeq.incrementAndGet()
            b.tvClearRecents.visibility = View.GONE
            b.tvSearchSection.text = if (useNominatim) "Searching OpenStreetMap…" else "Suggestions"
            val (biasLat, biasLon) = getBiasCoordinates()
            executor.execute {
                val results = runCatching {
                    if (useNominatim) {
                        searchClient.searchNominatim(trimmed, biasLat, biasLon)
                    } else {
                        searchClient.autocompletePhoton(trimmed, biasLat, biasLon)
                    }
                }.getOrDefault(emptyList())

                mainHandler.post {
                    if (requestSeq.get() != token) return@post
                    adapter.submit(results)
                    b.tvSearchSection.text = if (results.isEmpty()) {
                        "No places found for \"$trimmed\""
                    } else {
                        "Results"
                    }
                }
            }
        }

        showRecents()

        b.btnCloseSearch.setOnClickListener {
            hideKeyboard(b.etSearchQuery)
            onClose(previewingPlace != null)
        }

        b.tvClearRecents.setOnClickListener {
            recentsStore.clear()
            showRecents()
        }

        b.btnSubmitSearch.setOnClickListener {
            cancelDebounce()
            b.etSearchQuery.setText("")
            showRecents()
        }

        b.btnQuickFuel.setOnClickListener {
            hideKeyboard(b.etSearchQuery)
            b.etSearchQuery.setText("Fuel station")
            runSearch("petrol pump fuel", useNominatim = false)
        }

        b.btnQuickFood.setOnClickListener {
            hideKeyboard(b.etSearchQuery)
            b.etSearchQuery.setText("Food")
            runSearch("restaurant food", useNominatim = false)
        }

        b.btnQuickHome.setOnClickListener {
            val saved = recentsStore.loadShortcut("home")
            if (saved != null) {
                hideKeyboard(b.etSearchQuery)
                startPreview(b, saved)
            } else {
                Toast.makeText(
                    context,
                    "Search a place and long-press it to save as Home",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        b.btnQuickWork.setOnClickListener {
            val saved = recentsStore.loadShortcut("work")
            if (saved != null) {
                hideKeyboard(b.etSearchQuery)
                startPreview(b, saved)
            } else {
                Toast.makeText(
                    context,
                    "Search a place and long-press it to save as Work",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        b.btnPreviewCancel.setOnClickListener {
            previewingPlace = null
            lastFittedRouteKey = null
            b.searchPreviewCard.visibility = View.GONE
            onCancelPreview()
        }

        b.btnPreviewStart.setOnClickListener {
            previewingPlace = null
            onConfirmStart()
        }

        b.etSearchQuery.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                cancelDebounce()
                hideKeyboard(b.etSearchQuery)
                runSearch(b.etSearchQuery.text.toString(), useNominatim = true)
                true
            } else {
                false
            }
        }

        b.etSearchQuery.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString().orEmpty()
                b.btnSubmitSearch.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE
                cancelDebounce()
                if (query.trim().length < 2) {
                    showRecents()
                    return
                }
                val task = Runnable { runSearch(query, useNominatim = false) }
                pendingDebounce = task
                mainHandler.postDelayed(task, AUTOCOMPLETE_DEBOUNCE_MS)
            }
        })

        return b.root
    }

    fun updateRouteState(route: RouteSnapshot) {
        val b = binding ?: return
        val place = previewingPlace ?: return
        if (!route.isActive) return

        b.searchPreviewCard.visibility = View.VISIBLE
        b.tvPreviewDestName.text = place.name
        if (route.isRouting) {
            b.tvPreviewEta.text = "Routing…"
            b.tvPreviewMeta.text = "Calculating route to ${place.name}"
        } else {
            b.tvPreviewEta.text = "${route.remainingMinutes} min"
            b.tvPreviewMeta.text = String.format(
                Locale.US,
                "%.1f km · Arrive %s",
                route.remainingDistanceKm,
                route.arrivalTimeLabel
            )
            val key = "${route.routePoints.size}_${route.remainingDistanceKm}"
            if (route.routePoints.size >= 2 && lastFittedRouteKey != key) {
                lastFittedRouteKey = key
                onFitRoute?.invoke(route.routePoints)
            }
        }
    }

    fun clear() {
        cancelDebounce()
        binding = null
        previewingPlace = null
        lastFittedRouteKey = null
    }

    fun hasUnconfirmedPreview(): Boolean = previewingPlace != null

    private fun startPreview(b: OverlaySearchBinding, place: PlaceResult) {
        previewingPlace = place
        lastFittedRouteKey = null
        b.searchPreviewCard.visibility = View.VISIBLE
        b.tvPreviewDestName.text = place.name
        b.tvPreviewEta.text = "Routing…"
        b.tvPreviewMeta.text = "Previewing route on map…"
        onPreviewDestination(place)
    }

    private fun applyThemeStyling(b: OverlaySearchBinding, isVolt: Boolean) {
        if (isVolt) {
            b.searchLeftPanel.setBackgroundColor(Color.parseColor("#0A0B0D"))
            b.btnCloseSearch.setBackgroundResource(R.drawable.bg_volt_pill_btn)
            b.btnQuickHome.setBackgroundResource(R.drawable.bg_volt_pill_btn)
            b.btnQuickWork.setBackgroundResource(R.drawable.bg_volt_pill_btn)
            b.btnQuickFuel.setBackgroundResource(R.drawable.bg_volt_pill_btn)
            b.btnQuickFood.setBackgroundResource(R.drawable.bg_volt_pill_btn)
            val lime = Color.parseColor("#D4FF3F")
            b.ivQuickHome.setColorFilter(lime)
            b.ivQuickWork.setColorFilter(lime)
            b.ivQuickFuel.setColorFilter(lime)
            b.ivQuickFood.setColorFilter(lime)
            b.tvClearRecents.setTextColor(lime)
            b.searchPreviewCard.setBackgroundResource(R.drawable.bg_volt_card)
            b.btnPreviewCancel.setBackgroundResource(R.drawable.bg_volt_pill_btn)
            b.btnPreviewStart.setBackgroundResource(R.drawable.bg_search_start_volt)
            b.btnPreviewStart.setTextColor(Color.parseColor("#090B0E"))
        } else {
            b.searchLeftPanel.setBackgroundColor(ContextCompat.getColor(context, R.color.bg_panel))
            b.btnCloseSearch.setBackgroundResource(R.drawable.bg_inner_card)
            b.btnQuickHome.setBackgroundResource(R.drawable.bg_inner_card)
            b.btnQuickWork.setBackgroundResource(R.drawable.bg_inner_card)
            b.btnQuickFuel.setBackgroundResource(R.drawable.bg_inner_card)
            b.btnQuickFood.setBackgroundResource(R.drawable.bg_inner_card)
            val accent = ContextCompat.getColor(context, R.color.accent_blue)
            b.ivQuickHome.setColorFilter(accent)
            b.ivQuickWork.setColorFilter(accent)
            b.ivQuickFuel.setColorFilter(accent)
            b.ivQuickFood.setColorFilter(accent)
            b.tvClearRecents.setTextColor(accent)
            b.searchPreviewCard.setBackgroundResource(R.drawable.bg_floating_pill)
            b.btnPreviewCancel.setBackgroundResource(R.drawable.bg_inner_card)
            b.btnPreviewStart.setBackgroundResource(R.drawable.bg_search_start_classic)
            b.btnPreviewStart.setTextColor(ContextCompat.getColor(context, R.color.on_accent))
        }
    }

    private fun showSaveShortcutDialog(place: PlaceResult) {
        ThemedDialogHelper.showOptionList(
            context = context,
            title = place.name,
            subtitle = "Save quick shortcut for Search",
            options = listOf(
                ThemedDialogOption(title = "Save as Home", subtitle = "Quick 1-tap route to Home"),
                ThemedDialogOption(title = "Save as Work", subtitle = "Quick 1-tap route to Work")
            )
        ) { which ->
            val slot = if (which == 0) "home" else "work"
            recentsStore.saveShortcut(slot, place)
            val label = if (which == 0) "Home" else "Work"
            Toast.makeText(context, "Saved as $label", Toast.LENGTH_SHORT).show()
        }
    }

    private fun cancelDebounce() {
        pendingDebounce?.let { mainHandler.removeCallbacks(it) }
        pendingDebounce = null
    }

    private fun hideKeyboard(view: View) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    fun release() {
        cancelDebounce()
        executor.shutdownNow()
    }

    private class ResultsAdapter(
        private val getBiasCoordinates: () -> Pair<Double?, Double?>,
        private val onClick: (PlaceResult) -> Unit,
        private val onLongClick: (PlaceResult) -> Unit
    ) : RecyclerView.Adapter<ResultsAdapter.Holder>() {

        private var items: List<PlaceResult> = emptyList()

        fun submit(newItems: List<PlaceResult>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_search_result, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            holder.name.text = item.name
            holder.subtitle.text = item.subtitle.ifBlank {
                String.format(Locale.US, "%.4f, %.4f", item.latitude, item.longitude)
            }

            val (curLat, curLon) = getBiasCoordinates()
            holder.distance.text = if (curLat != null && curLon != null) {
                val meters = GeoMath.haversineMeters(curLat, curLon, item.latitude, item.longitude)
                if (meters >= 1000.0) {
                    String.format(Locale.US, "%.1f km", meters / 1000.0)
                } else {
                    "${meters.toInt()} m"
                }
            } else {
                "—"
            }

            holder.root.setOnClickListener { onClick(item) }
            holder.root.setOnLongClickListener {
                onLongClick(item)
                true
            }
        }

        override fun getItemCount(): Int = items.size

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val root: View = view.findViewById(R.id.searchItemRoot)
            val name: TextView = view.findViewById(R.id.tvPlaceName)
            val subtitle: TextView = view.findViewById(R.id.tvPlaceSubtitle)
            val distance: TextView = view.findViewById(R.id.tvPlaceDistance)
        }
    }

    companion object {
        private const val AUTOCOMPLETE_DEBOUNCE_MS = 450L
    }
}
