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
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.drivedeck.R
import com.drivedeck.databinding.ActivityDashboardBinding
import com.drivedeck.service.DriveDeckService
import com.drivedeck.state.DashboardState
import com.drivedeck.storage.PrefsStore
import com.drivedeck.storage.RecentPlacesStore
import com.drivedeck.ui.map.MapController
import com.drivedeck.ui.overlays.AppsDrawerController
import com.drivedeck.ui.overlays.SearchOverlayController
import com.drivedeck.ui.overlays.SettingsDiagnosticsController
import com.drivedeck.ui.overlays.SpeedometerPickerController
import com.drivedeck.ui.overlays.VehicleOverlayController
import com.drivedeck.ui.views.SpeedometerStyle
import com.drivedeck.util.AppLauncherHelper
import com.drivedeck.util.VolumeController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Single immersive landscape car-dashboard Activity (also registered as a Car Home Launcher).
 * Thin UI host: binds to [DriveDeckService], renders immutable [DashboardState] snapshots at <=1 Hz,
 * and delegates map rendering, overlays, and actions to focused controllers.
 */
class DashboardActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDashboardBinding
    private lateinit var prefsStore: PrefsStore
    private lateinit var renderer: DashboardRenderer
    private lateinit var mapController: MapController
    private lateinit var volumeController: VolumeController
    private lateinit var appsDrawerController: AppsDrawerController
    private lateinit var settingsController: SettingsDiagnosticsController
    private lateinit var vehicleController: VehicleOverlayController
    private lateinit var searchController: SearchOverlayController
    private lateinit var speedometerPickerController: SpeedometerPickerController

    private var activeTab: DockTab = DockTab.MAP
    private var isClosingOverlay: Boolean = false
    private var currentState: DashboardState = DashboardState.initialLive()
    private val overlayEnterInterpolator = DecelerateInterpolator(1.6f)
    private val overlayExitInterpolator = AccelerateInterpolator(1.4f)

    private var driveDeckService: DriveDeckService? = null
    private var isServiceBound = false

    private val stateListener = DriveDeckService.StateListener { state ->
        currentState = state
        renderer.render(state)
        mapController.updateLocation(state.location)
        mapController.updateRoute(state.route)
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
    private val timeFormat = SimpleDateFormat("h:mm a", Locale.ENGLISH)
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

        prefsStore = PrefsStore(this)
        renderer = DashboardRenderer(this, binding)
        mapController = MapController(
            context = this,
            mapView = binding.panelCenter.mapView,
            prefsStore = prefsStore,
            onFollowStateChanged = { following -> updateRecenterButtonStyle(following) }
        )
        mapController.onCreate(savedInstanceState)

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
            prefsStore = prefsStore,
            onThemeToggled = { nextDark -> applyAppTheme(nextDark) },
            onOpenSpeedometerPicker = { openSpeedometerStylePicker() },
            onMapStylePreferenceChanged = { mapController.reloadStyle() },
            onOpenTripHistory = {
                showOverlay(
                    DockTab.SETTINGS,
                    vehicleController.createView(binding.overlayHost, currentState)
                )
            },
            onClose = { closeOverlay() }
        )
        speedometerPickerController = SpeedometerPickerController(
            context = this,
            getCurrentStyle = { SpeedometerStyle.fromKey(prefsStore.getSpeedometerStyleKey()) },
            onStyleSelected = { chosen ->
                prefsStore.setSpeedometerStyleKey(chosen.storageKey)
                val speedo = binding.panelLeft.speedometerView
                speedo.setStyle(chosen)
                speedo.animate().cancel()
                speedo.alpha = 0.45f
                speedo.scaleX = 0.90f
                speedo.scaleY = 0.90f
                speedo.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(240L)
                    .setInterpolator(overlayEnterInterpolator)
                    .start()
                closeOverlay()
                Toast.makeText(this, "Speedometer: ${chosen.title}", Toast.LENGTH_SHORT).show()
            },
            onClose = { closeOverlay() }
        )
        vehicleController = VehicleOverlayController(
            context = this,
            onResetTrip = { driveDeckService?.saveAndResetTrip() },
            getSavedTrips = { driveDeckService?.getSavedTrips().orEmpty() },
            onClose = { closeOverlay() }
        )
        searchController = SearchOverlayController(
            context = this,
            recentsStore = RecentPlacesStore(this),
            getBiasCoordinates = {
                Pair(currentState.location.latitude, currentState.location.longitude)
            },
            onDestinationSelected = { destination ->
                closeOverlay()
                driveDeckService?.startNavigation(destination)
            },
            onClose = { closeOverlay() }
        )

        setupInteractions()
        setupBackNavigation()

        binding.panelLeft.speedometerView.setStyle(
            SpeedometerStyle.fromKey(prefsStore.getSpeedometerStyleKey())
        )
        renderer.highlightDockTab(DockTab.MAP)
        renderer.render(currentState)
        updateRecenterButtonStyle(following = true)
        updateClock()

        requestRequiredPermissionsIfNeeded()
    }

    override fun onStart() {
        super.onStart()
        mapController.onStart()
        volumeController.attach()
        clockHandler.post(clockTicker)
        startAndBindService()
    }

    override fun onResume() {
        super.onResume()
        mapController.onResume()
        applyImmersiveFullscreen()
        volumeController.syncFromSystem()
        driveDeckService?.ensureLocationStarted()
        driveDeckService?.refreshMediaAndBluetooth()
    }

    override fun onPause() {
        super.onPause()
        mapController.onPause()
    }

    override fun onStop() {
        super.onStop()
        mapController.onStop()
        clockHandler.removeCallbacks(clockTicker)
        volumeController.detach()
        unbindDriveDeckService()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapController.onSaveInstanceState(outState)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        mapController.onLowMemory()
    }

    override fun onDestroy() {
        super.onDestroy()
        mapController.onDestroy()
        appsDrawerController.release()
        searchController.release()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveFullscreen()
        }
    }

    private fun updateRecenterButtonStyle(following: Boolean) {
        val tint = ContextCompat.getColor(
            this,
            if (following) R.color.accent_blue else R.color.text_secondary
        )
        binding.panelCenter.btnRecenter.setColorFilter(tint)
    }

    private fun requestRequiredPermissionsIfNeeded() {
        val needed = ArrayList<String>(3)
        if (!hasFineLocationPermission()) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.BLUETOOTH_CONNECT)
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

    private fun applyAppTheme(isDark: Boolean) {
        // Tear down MapView's GL TextureView cleanly before Activity theme recreation
        closeOverlay()
        binding.panelCenter.mapView.visibility = View.GONE
        binding.root.post {
            AppCompatDelegate.setDefaultNightMode(
                if (isDark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
            )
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
        binding.panelLeft.tvClock.text = timeFormat.format(now)
        binding.panelLeft.tvDate.text = dateFormat.format(now)
    }

    private fun setupInteractions() {
        val dock = binding.bottomDock

        dock.dockMap.setOnClickListener {
            closeOverlay()
        }

        dock.dockMedia.setOnClickListener {
            openActiveMediaAppOrPrompt()
        }

        dock.dockPhone.setOnClickListener {
            if (!AppLauncherHelper.launchDialer(this)) {
                Toast.makeText(this, "No phone dialer found on panel", Toast.LENGTH_SHORT).show()
            }
        }

        dock.dockVehicle.setOnClickListener {
            if (!AppLauncherHelper.openSystemSettings(this)) {
                Toast.makeText(this, "Android Settings not available", Toast.LENGTH_SHORT).show()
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

        dock.btnWhereTo.setOnClickListener {
            showOverlay(DockTab.MAP, searchController.createView(binding.overlayHost))
        }
        binding.panelLeft.speedometerView.setOnLongClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            openSpeedometerStylePicker()
            true
        }
        binding.panelLeft.cardTrip.setOnClickListener { confirmAndResetTrip() }
        binding.panelLeft.cardTrip.setOnLongClickListener {
            showOverlay(
                DockTab.VEHICLE,
                vehicleController.createView(binding.overlayHost, currentState)
            )
            true
        }
        binding.panelLeft.speedLimitContainer.setOnClickListener { showSpeedLimitOverrideDialog() }
        binding.panelCenter.btnZoomIn.setOnClickListener { mapController.zoomIn() }
        binding.panelCenter.btnZoomOut.setOnClickListener { mapController.zoomOut() }
        binding.panelCenter.btnRecenter.setOnClickListener { mapController.recenter() }
        binding.panelCenter.btnStopRoute.setOnClickListener { driveDeckService?.stopNavigation() }
        binding.panelRight.albumArtContainer.setOnClickListener { openActiveMediaAppOrPrompt() }
        binding.panelRight.tvTrackTitle.setOnClickListener { openActiveMediaAppOrPrompt() }
        binding.panelRight.btnMediaPrev.setOnClickListener { driveDeckService?.mediaPrevious() }
        binding.panelRight.btnMediaPlayPause.setOnClickListener {
            if (currentState.media.requiresNotificationAccess) {
                openNotificationAccessPrompt()
            } else {
                driveDeckService?.mediaPlayPause()
            }
        }
        binding.panelRight.btnMediaNext.setOnClickListener { driveDeckService?.mediaNext() }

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
        isClosingOverlay = false
        activeTab = tab

        val host = binding.overlayHost
        host.animate().cancel()
        host.removeAllViews()
        host.addView(overlayView)
        host.visibility = View.VISIBLE

        val density = resources.displayMetrics.density
        host.alpha = 0f
        overlayView.alpha = 0f
        overlayView.scaleX = 0.93f
        overlayView.scaleY = 0.93f
        overlayView.translationY = 22f * density

        host.animate()
            .alpha(1f)
            .setDuration(200L)
            .setInterpolator(overlayEnterInterpolator)
            .start()

        overlayView.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(260L)
            .setInterpolator(overlayEnterInterpolator)
            .start()

        renderer.highlightDockTab(tab)
    }

    private fun closeOverlay() {
        val host = binding.overlayHost
        if (host.visibility != View.VISIBLE || isClosingOverlay) return
        isClosingOverlay = true
        vehicleController.clear()
        activeTab = DockTab.MAP
        renderer.highlightDockTab(DockTab.MAP)

        val child = if (host.childCount > 0) host.getChildAt(0) else null
        val density = resources.displayMetrics.density

        child?.animate()?.cancel()
        child?.animate()
            ?.alpha(0f)
            ?.scaleX(0.94f)
            ?.scaleY(0.94f)
            ?.translationY(16f * density)
            ?.setDuration(180L)
            ?.setInterpolator(overlayExitInterpolator)
            ?.start()

        host.animate().cancel()
        host.animate()
            .alpha(0f)
            .setDuration(190L)
            .setInterpolator(overlayExitInterpolator)
            .withEndAction {
                if (isClosingOverlay) {
                    host.removeAllViews()
                    host.visibility = View.GONE
                    host.alpha = 1f
                    isClosingOverlay = false
                }
            }
            .start()
    }

    private fun openActiveMediaAppOrPrompt() {
        val media = currentState.media
        if (media.requiresNotificationAccess) {
            openNotificationAccessPrompt()
            return
        }
        val activePkg = media.activePackageName
        if (activePkg != null && AppLauncherHelper.launchPackage(this, activePkg)) {
            return
        }
        // Fallback to common music apps if installed on the panel, otherwise open Apps drawer
        val preferredPlayers = listOf(
            "com.spotify.music",
            "com.google.android.apps.youtube.music",
            "com.google.android.youtube"
        )
        for (pkg in preferredPlayers) {
            if (AppLauncherHelper.launchPackage(this, pkg)) return
        }
        showOverlay(DockTab.APPS, appsDrawerController.createView(binding.overlayHost))
    }

    private fun openNotificationAccessPrompt() {
        Toast.makeText(
            this,
            "Enable DriveDeck under Notification Access for live music controls",
            Toast.LENGTH_LONG
        ).show()
        AppLauncherHelper.openNotificationListenerSettings(this)
    }

    private fun openSpeedometerStylePicker() {
        showOverlay(
            DockTab.MAP,
            speedometerPickerController.createView(binding.overlayHost)
        )
    }

    private fun showSpeedLimitOverrideDialog() {
        val options = arrayOf(
            "Auto (OSM + Pakistan defaults)",
            "30 km/h",
            "40 km/h",
            "50 km/h",
            "60 km/h",
            "70 km/h",
            "80 km/h",
            "100 km/h",
            "120 km/h"
        )
        val values = arrayOf<Int?>(null, 30, 40, 50, 60, 70, 80, 100, 120)
        val current = driveDeckService?.getManualSpeedLimit()
        val checkedIdx = values.indexOf(current).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Speed Limit Override")
            .setSingleChoiceItems(options, checkedIdx) { dialog, which ->
                val chosen = values[which]
                driveDeckService?.setManualSpeedLimit(chosen)
                val msg = if (chosen == null) "Speed limit: Auto" else "Speed limit set to $chosen km/h"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmAndResetTrip() {
        AlertDialog.Builder(this)
            .setTitle("Reset Trip?")
            .setMessage("Saves this trip (if ≥ 0.1 km) to trip history and resets Trip, Average, Max speed, and Drive time to 0.")
            .setPositiveButton("Reset") { _, _ ->
                val saved = driveDeckService?.saveAndResetTrip()
                val msg = if (saved != null) {
                    String.format(Locale.US, "Saved %.1f km trip and reset", saved.distanceKm)
                } else {
                    "Trip stats reset"
                }
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showPhasePlaceholder(phaseNumber: Int) {
        Toast.makeText(
            this,
            getString(R.string.phase0_placeholder_toast, phaseNumber),
            Toast.LENGTH_SHORT
        ).show()
    }
}
