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
import android.view.animation.DecelerateInterpolator
import com.drivedeck.ui.anim.UiAnimator
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.drivedeck.R
import com.drivedeck.databinding.OverlayAppsDrawerBinding
import com.drivedeck.storage.PrefsStore
import com.drivedeck.util.AppLauncherHelper
import com.drivedeck.util.InstalledApp
import java.util.concurrent.Executors

/**
 * Modern, theme-aware Installed Apps drawer supporting both Classic (Dark/Light) and Volt Drive.
 * Includes live search filtering, app count badge, squircle icon halos, and staggered entry.
 */
class AppsDrawerController(
    private val context: Context,
    private val onAppLaunched: () -> Unit,
    private val onClose: () -> Unit
) {
    private val prefsStore = PrefsStore(context)
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var cachedApps: List<InstalledApp>? = null

    fun createView(parent: ViewGroup): View {
        val binding = OverlayAppsDrawerBinding.inflate(LayoutInflater.from(context), parent, false)
        val isVolt = prefsStore.isVoltThemeEnabled()

        if (isVolt) {
            binding.appsDrawerRoot.setBackgroundResource(R.drawable.bg_volt_card)
            binding.appsSearchPill.setBackgroundResource(R.drawable.bg_volt_pill_btn)
            binding.btnCloseApps.setBackgroundResource(R.drawable.bg_volt_pill_btn)
            binding.tvAppsCountBadge.setBackgroundResource(R.drawable.bg_badge_volt)
            binding.tvAppsCountBadge.setTextColor(Color.parseColor("#D4FF3F"))
        } else {
            binding.appsDrawerRoot.setBackgroundResource(R.drawable.bg_panel_card)
            binding.appsSearchPill.setBackgroundResource(R.drawable.bg_inner_card)
            binding.btnCloseApps.setBackgroundResource(R.drawable.bg_inner_card)
            binding.tvAppsCountBadge.setBackgroundResource(R.drawable.bg_badge_blue)
            binding.tvAppsCountBadge.setTextColor(ContextCompat.getColor(context, R.color.accent_blue))
        }

        binding.btnCloseApps.setOnClickListener { onClose() }

        val widthDp = context.resources.configuration.screenWidthDp
        val spanCount = when {
            widthDp >= 1100 -> 6
            widthDp >= 860 -> 5
            else -> 4
        }
        val adapter = AppsAdapter(
            isVolt = isVolt,
            onClick = { app ->
                if (AppLauncherHelper.launchPackage(context, app.packageName)) {
                    onAppLaunched()
                }
            }
        )
        binding.rvApps.layoutManager = GridLayoutManager(context, spanCount)
        binding.rvApps.adapter = adapter

        fun applyFilter(query: String) {
            val all = cachedApps.orEmpty()
            val trimmed = query.trim()
            val filtered = if (trimmed.isEmpty()) {
                all
            } else {
                all.filter { it.label.contains(trimmed, ignoreCase = true) }
            }
            adapter.submit(filtered)
            binding.tvAppsCountBadge.text = if (filtered.size == 1) "1 app" else "${filtered.size} apps"
        }

        binding.btnClearAppFilter.setOnClickListener {
            binding.etAppFilter.setText("")
        }

        binding.etAppFilter.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val text = s?.toString().orEmpty()
                binding.btnClearAppFilter.visibility = if (text.isNotEmpty()) View.VISIBLE else View.GONE
                applyFilter(text)
            }
        })

        val cached = cachedApps
        if (cached != null) {
            applyFilter("")
        }

        executor.execute {
            val fresh = AppLauncherHelper.loadLaunchableApps(context)
            cachedApps = fresh
            mainHandler.post {
                applyFilter(binding.etAppFilter.text?.toString().orEmpty())
            }
        }

        return binding.root
    }

    fun release() {
        executor.shutdownNow()
    }

    private class AppsAdapter(
        private val isVolt: Boolean,
        private val onClick: (InstalledApp) -> Unit
    ) : RecyclerView.Adapter<AppsAdapter.Holder>() {

        private var items: List<InstalledApp> = emptyList()
        private val enterInterpolator = DecelerateInterpolator(1.6f)
        private val animatedPositions = HashSet<Int>(24)

        fun submit(newItems: List<InstalledApp>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_app_tile, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val app = items[position]
            holder.root.setBackgroundResource(
                if (isVolt) R.drawable.bg_app_tile_volt else R.drawable.bg_app_tile_classic
            )
            holder.halo.setBackgroundResource(
                if (isVolt) R.drawable.bg_volt_pill_btn else R.drawable.bg_app_icon_halo
            )
            holder.icon.setImageDrawable(app.icon)
            holder.label.text = app.label
            holder.root.setOnClickListener { onClick(app) }

            if (position < 18 && animatedPositions.add(position)) {
                val density = holder.root.resources.displayMetrics.density
                holder.root.alpha = 0f
                holder.root.translationY = 12f * density
                holder.root.scaleX = 0.94f
                holder.root.scaleY = 0.94f
                UiAnimator.animateView(holder.root)
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setStartDelay((position % 6) * 20L)
                    .setDuration(220L)
                    .setInterpolator(enterInterpolator)
                    .start()
            }
        }

        override fun getItemCount(): Int = items.size

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val root: View = view.findViewById(R.id.appTileRoot)
            val halo: View = view.findViewById(R.id.appIconHalo)
            val icon: ImageView = view.findViewById(R.id.ivAppIcon)
            val label: TextView = view.findViewById(R.id.tvAppLabel)
        }
    }
}
