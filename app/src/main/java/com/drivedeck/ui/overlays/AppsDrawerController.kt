package com.drivedeck.ui.overlays

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.drivedeck.R
import com.drivedeck.databinding.OverlayAppsDrawerBinding
import com.drivedeck.util.AppLauncherHelper
import com.drivedeck.util.InstalledApp
import java.util.concurrent.Executors

/**
 * Displays all user-launchable apps installed on the Dellson car panel in a fast landscape grid.
 */
class AppsDrawerController(
    private val context: Context,
    private val onAppLaunched: () -> Unit,
    private val onClose: () -> Unit
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var cachedApps: List<InstalledApp>? = null

    fun createView(parent: ViewGroup): View {
        val binding = OverlayAppsDrawerBinding.inflate(LayoutInflater.from(context), parent, false)
        binding.btnCloseApps.setOnClickListener { onClose() }

        val spanCount = if (context.resources.displayMetrics.widthPixels >= 1200) 6 else 5
        val adapter = AppsAdapter { app ->
            if (AppLauncherHelper.launchPackage(context, app.packageName)) {
                onAppLaunched()
            }
        }
        binding.rvApps.layoutManager = GridLayoutManager(context, spanCount)
        binding.rvApps.adapter = adapter

        val cached = cachedApps
        if (cached != null) {
            adapter.submit(cached)
        }

        executor.execute {
            val fresh = AppLauncherHelper.loadLaunchableApps(context)
            cachedApps = fresh
            mainHandler.post { adapter.submit(fresh) }
        }

        return binding.root
    }

    fun release() {
        executor.shutdownNow()
    }

    private class AppsAdapter(
        private val onClick: (InstalledApp) -> Unit
    ) : RecyclerView.Adapter<AppsAdapter.Holder>() {

        private var items: List<InstalledApp> = emptyList()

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
            holder.icon.setImageDrawable(app.icon)
            holder.label.text = app.label
            holder.itemView.setOnClickListener { onClick(app) }
        }

        override fun getItemCount(): Int = items.size

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.ivAppIcon)
            val label: TextView = view.findViewById(R.id.tvAppLabel)
        }
    }
}
