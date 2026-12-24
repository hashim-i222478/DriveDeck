package com.drivedeck.ui.overlays

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.drivedeck.R
import com.drivedeck.databinding.OverlaySearchBinding
import com.drivedeck.sources.PlaceResult
import com.drivedeck.sources.PlaceSource
import com.drivedeck.sources.SearchClient
import com.drivedeck.storage.RecentPlacesStore
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Destination search overlay powered by:
 * 1. Local Recent Places (instant, zero network calls)
 * 2. Photon type-as-you-go autocomplete (450 ms debounce, biased to current GPS)
 * 3. Nominatim explicit search on Enter/Submit (<=1 req/s + custom User-Agent)
 */
class SearchOverlayController(
    private val context: Context,
    private val recentsStore: RecentPlacesStore,
    private val getBiasCoordinates: () -> Pair<Double?, Double?>,
    private val onDestinationSelected: (PlaceResult) -> Unit,
    private val onClose: () -> Unit
) {
    private val searchClient = SearchClient()
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val requestSeq = AtomicInteger(0)

    private var pendingDebounce: Runnable? = null

    fun createView(parent: ViewGroup): View {
        val binding = OverlaySearchBinding.inflate(LayoutInflater.from(context), parent, false)
        val adapter = ResultsAdapter { place ->
            hideKeyboard(binding.etSearchQuery)
            recentsStore.save(place)
            onDestinationSelected(place)
        }

        binding.rvSearchResults.layoutManager = LinearLayoutManager(context)
        binding.rvSearchResults.adapter = adapter

        fun showRecents() {
            val recents = recentsStore.load()
            adapter.submit(recents)
            binding.tvSearchSection.text = if (recents.isEmpty()) {
                "Type a destination or press Search"
            } else {
                "Recent destinations"
            }
            binding.tvClearRecents.visibility = if (recents.isEmpty()) View.GONE else View.VISIBLE
        }

        fun runSearch(query: String, useNominatim: Boolean) {
            val trimmed = query.trim()
            if (trimmed.length < 2) {
                showRecents()
                return
            }
            val token = requestSeq.incrementAndGet()
            binding.tvClearRecents.visibility = View.GONE
            binding.tvSearchSection.text = if (useNominatim) {
                "Searching OpenStreetMap (Nominatim)…"
            } else {
                "Suggestions…"
            }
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
                    binding.tvSearchSection.text = if (results.isEmpty()) {
                        "No places found for \"$trimmed\""
                    } else if (useNominatim) {
                        "Search results (Nominatim)"
                    } else {
                        "Suggestions (Photon)"
                    }
                }
            }
        }

        showRecents()

        binding.btnCloseSearch.setOnClickListener {
            hideKeyboard(binding.etSearchQuery)
            onClose()
        }

        binding.tvClearRecents.setOnClickListener {
            recentsStore.clear()
            showRecents()
        }

        binding.btnSubmitSearch.setOnClickListener {
            cancelDebounce()
            hideKeyboard(binding.etSearchQuery)
            runSearch(binding.etSearchQuery.text.toString(), useNominatim = true)
        }

        binding.etSearchQuery.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                cancelDebounce()
                hideKeyboard(binding.etSearchQuery)
                runSearch(binding.etSearchQuery.text.toString(), useNominatim = true)
                true
            } else {
                false
            }
        }

        binding.etSearchQuery.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                cancelDebounce()
                val text = s?.toString().orEmpty()
                if (text.trim().length < 2) {
                    requestSeq.incrementAndGet()
                    showRecents()
                    return
                }
                val task = Runnable { runSearch(text, useNominatim = false) }
                pendingDebounce = task
                mainHandler.postDelayed(task, PHOTON_DEBOUNCE_MS)
            }
        })

        binding.etSearchQuery.post {
            binding.etSearchQuery.requestFocus()
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(binding.etSearchQuery, InputMethodManager.SHOW_IMPLICIT)
        }

        return binding.root
    }

    fun release() {
        cancelDebounce()
        executor.shutdownNow()
    }

    private fun cancelDebounce() {
        pendingDebounce?.let { mainHandler.removeCallbacks(it) }
        pendingDebounce = null
    }

    private fun hideKeyboard(view: View) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private class ResultsAdapter(
        private val onClick: (PlaceResult) -> Unit
    ) : RecyclerView.Adapter<ResultsAdapter.Holder>() {

        private var items: List<PlaceResult> = emptyList()

        fun submit(next: List<PlaceResult>) {
            items = next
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
            holder.subtitle.text = item.subtitle.ifEmpty {
                String.format("%.4f, %.4f", item.latitude, item.longitude)
            }
            holder.badge.text = when (item.source) {
                PlaceSource.RECENT -> "Recent"
                PlaceSource.PHOTON -> "Suggest"
                PlaceSource.NOMINATIM -> "OSM"
            }
            holder.itemView.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val name: TextView = view.findViewById(R.id.tvPlaceName)
            val subtitle: TextView = view.findViewById(R.id.tvPlaceSubtitle)
            val badge: TextView = view.findViewById(R.id.tvPlaceBadge)
        }
    }

    companion object {
        private const val PHOTON_DEBOUNCE_MS = 450L
    }
}
