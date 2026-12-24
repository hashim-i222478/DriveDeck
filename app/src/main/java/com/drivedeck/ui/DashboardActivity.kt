package com.drivedeck.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.drivedeck.R
import com.drivedeck.databinding.ActivityDashboardBinding
import com.drivedeck.service.DriveDeckService
import com.drivedeck.state.DashboardState
import com.drivedeck.ui.overlays.AppsDrawerController
import com.drivedeck.ui.overlays.SettingsDiagnosticsController
import com.drivedeck.ui.overlays.VehicleOverlayController
import com.drivedeck.util.AppLauncherHelper
import com.drivedeck.util.VolumeController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Single immersive landscape car-dashboard Activity (also registered as a Car Home Launcher).
 * Thin UI host: binds to [DriveDeckService], renders immutable [DashboardState] snapshots at <=1 Hz,
 * and delegates overlays/actions.
 */
class DashboardActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDashboardBinding
    private lateinit var renderer: DashboardRenderer
    private lateinit var volumeController: VolumeController
    private lateinit var appsDrawerController: AppsDrawerController
    private lateinit var settingsController: SettingsDiagnosticsController
    private lateinit var vehicleController: VehicleOverlayController

    private var activeTab: DockTab = DockTab.MAP
    private var currentState: DashboardState = DashboardState.initialLive()

    private var driveDeckService: DriveDeckService? = null
    private var isServiceBound = false

    private val stateListener = DriveDeckService.StateListener { state ->
        currentState = state
        renderer.render(state)
        if (activeTab == DockTab.VEHICLE) {
            vehicleController.updateState(state)
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val service = (binder as? DriveDeckService.LocalBinder)?.getService() ?: return
            driveDeckService = service
            isServiceBound = true
            service.ensureLocationStarted()
            service.addStateListener(stateListener)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            driveDeckService = null
            isServiceBound = false
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val locationOk = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            hasFineLocationPermission()
        if (locationOk) {
            startAndBindService()
            driveDeckService?.ensureLocationStarted()
        } else {
            Toast.makeText(
                this,
                "Location permission is required for live GPS speed & trips",
                Toast.LENGTH_LONG
            ).show()
        }
    }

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
        vehicleController = VehicleOverlayController(
            context = this,
            onResetTrip = { driveDeckService?.saveAndResetTrip() },
            getSavedTrips = { driveDeckService?.getSavedTrips().orEmpty() },
            onClose = { closeOverlay() }
        )

        setupInteractions()
        setupBackNavigation()

        renderer.highlightDockTab(DockTab.MAP)
        renderer.render(currentState)
        updateClock()

        requestRequiredPermissionsIfNeeded()
    }

    override fun onStart() {
        super.onStart()
        volumeController.attach()
        clockHandler.post(clockTicker)
        startAndBindService()
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveFullscreen()
        volumeController.syncFromSystem()
        driveDeckService?.ensureLocationStarted()
    }

    override fun onStop() {
        super.onStop()
        clockHandler.removeCallbacks(clockTicker)
        volumeController.detach()
        unbindDriveDeckService()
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

    private fun requestRequiredPermissionsIfNeeded() {
        val needed = ArrayList<String>(2)
        if (!hasFineLocationPermission()) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    private fun hasFineLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun startAndBindService() {
        val intent = Intent(this, DriveDeckService::class.java)
        if (hasFineLocationPermission()) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            startService(intent)
        }
        if (!isServiceBound) {
            bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        }
    }

    private fun unbindDriveDeckService() {
        driveDeckService?.removeStateListener(stateListener)
        if (isServiceBound) {
            runCatching { unbindService(serviceConnection) }
            isServiceBound = false
            driveDeckService = null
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
            if (activeTab == DockTab.VEHICLE) {
                closeOverlay()
            } else {
                showOverlay(
                    DockTab.VEHICLE,
                    vehicleController.createView(binding.overlayHost, currentState)
                )
            }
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
            }
        })
    }

    private fun showOverlay(tab: DockTab, overlayView: View) {
        vehicleController.clear()
        activeTab = tab
        binding.overlayHost.removeAllViews()
        binding.overlayHost.addView(overlayView)
        binding.overlayHost.visibility = View.VISIBLE
        renderer.highlightDockTab(tab)
    }

    private fun closeOverlay() {
        vehicleController.clear()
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
