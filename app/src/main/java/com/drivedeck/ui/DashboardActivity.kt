package com.drivedeck.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.drivedeck.R
import com.drivedeck.databinding.ActivityDashboardBinding
import com.drivedeck.state.DashboardState
import com.drivedeck.ui.overlays.AppsDrawerController
import com.drivedeck.ui.overlays.SettingsDiagnosticsController
import com.drivedeck.util.AppLauncherHelper
import com.drivedeck.util.VolumeController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Single immersive landscape car-dashboard Activity (also registered as a Car Home Launcher).
 * Thin UI host: renders immutable [DashboardState] snapshots and delegates overlays/actions.
 */
class DashboardActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDashboardBinding
    private lateinit var renderer: DashboardRenderer
    private lateinit var volumeController: VolumeController
    private lateinit var appsDrawerController: AppsDrawerController
    private lateinit var settingsController: SettingsDiagnosticsController

    private var activeTab: DockTab = DockTab.MAP
    private var currentState: DashboardState = DashboardState.phase0Preview()

    private val clockHandler = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("EEE d MMM", Locale.ENGLISH)

    private val clockTicker = object : Runnable {
        override fun run() {
            updateClock()
            clockHandler.postDelayed(this, 15_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        binding = ActivityDashboardBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyImmersiveFullscreen()

        renderer = DashboardRenderer(this, binding)
        volumeController = VolumeController(
            context = this,
            seekBar = binding.bottomDock.seekBarVolume,
            valueLabel = binding.bottomDock.tvVolumeValue
        )
        appsDrawerController = AppsDrawerController(
            context = this,
            onAppLaunched = { closeOverlay() },
            onClose = { closeOverlay() }
        )
        settingsController = SettingsDiagnosticsController(
            context = this,
            onClose = { closeOverlay() }
        )

        setupInteractions()
        setupBackNavigation()

        renderer.highlightDockTab(DockTab.MAP)
        renderer.render(currentState)
        updateClock()
    }

    override fun onStart() {
        super.onStart()
        volumeController.attach()
        clockHandler.post(clockTicker)
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveFullscreen()
        volumeController.syncFromSystem()
    }

    override fun onStop() {
        super.onStop()
        clockHandler.removeCallbacks(clockTicker)
        volumeController.detach()
    }

    override fun onDestroy() {
        super.onDestroy()
        appsDrawerController.release()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveFullscreen()
        }
    }

    private fun applyImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, binding.root)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun updateClock() {
        val now = Date()
        binding.topBar.tvClock.text = timeFormat.format(now)
        binding.topBar.tvDate.text = dateFormat.format(now)
    }

    private fun setupInteractions() {
        val dock = binding.bottomDock

        dock.dockMap.setOnClickListener {
            closeOverlay()
        }

        dock.dockMedia.setOnClickListener {
            val activePkg = currentState.media.activePackageName
            if (activePkg != null && AppLauncherHelper.launchPackage(this, activePkg)) {
                return@setOnClickListener
            }
            showPhasePlaceholder(3)
        }

        dock.dockPhone.setOnClickListener {
            if (!AppLauncherHelper.launchDialer(this)) {
                Toast.makeText(this, "No phone dialer found on panel", Toast.LENGTH_SHORT).show()
            }
        }

        dock.dockVehicle.setOnClickListener {
            // Phase 1 will populate live trip logs & reset controls here.
            showOverlay(DockTab.SETTINGS, settingsController.createView(binding.overlayHost))
        }

        dock.dockApps.setOnClickListener {
            if (activeTab == DockTab.APPS) {
                closeOverlay()
            } else {
                showOverlay(DockTab.APPS, appsDrawerController.createView(binding.overlayHost))
            }
        }

        dock.dockSettings.setOnClickListener {
            if (activeTab == DockTab.SETTINGS) {
                closeOverlay()
            } else {
                showOverlay(DockTab.SETTINGS, settingsController.createView(binding.overlayHost))
            }
        }

        dock.btnWhereTo.setOnClickListener { showPhasePlaceholder(4) }
        binding.panelLeft.speedLimitContainer.setOnClickListener { showPhasePlaceholder(5) }
        binding.panelCenter.btnZoomIn.setOnClickListener { showPhasePlaceholder(2) }
        binding.panelCenter.btnZoomOut.setOnClickListener { showPhasePlaceholder(2) }
        binding.panelCenter.btnRecenter.setOnClickListener { showPhasePlaceholder(2) }
        binding.panelRight.btnMediaPrev.setOnClickListener { showPhasePlaceholder(3) }
        binding.panelRight.btnMediaPlayPause.setOnClickListener { showPhasePlaceholder(3) }
        binding.panelRight.btnMediaNext.setOnClickListener { showPhasePlaceholder(3) }

        binding.overlayHost.setOnClickListener { closeOverlay() }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.overlayHost.visibility == View.VISIBLE) {
                    closeOverlay()
                }
                // Intentionally stay on home dashboard when acting as Car Home Launcher.
            }
        })
    }

    private fun showOverlay(tab: DockTab, overlayView: View) {
        activeTab = tab
        binding.overlayHost.removeAllViews()
        binding.overlayHost.addView(overlayView)
        binding.overlayHost.visibility = View.VISIBLE
        renderer.highlightDockTab(tab)
    }

    private fun closeOverlay() {
        activeTab = DockTab.MAP
        binding.overlayHost.removeAllViews()
        binding.overlayHost.visibility = View.GONE
        renderer.highlightDockTab(DockTab.MAP)
    }

    private fun showPhasePlaceholder(phaseNumber: Int) {
        Toast.makeText(
            this,
            getString(R.string.phase0_placeholder_toast, phaseNumber),
            Toast.LENGTH_SHORT
        ).show()
    }
}
