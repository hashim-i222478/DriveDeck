package com.drivedeck.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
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
import com.drivedeck.ui.anim.UiAnimator
import com.drivedeck.ui.map.MapController
import com.drivedeck.ui.overlays.AppsDrawerController
import com.drivedeck.ui.overlays.FocusModeController
import com.drivedeck.ui.overlays.MusicFullscreenController
import com.drivedeck.ui.overlays.ResetTripDialogController
import com.drivedeck.ui.overlays.SearchOverlayController
import com.drivedeck.ui.overlays.SettingsDiagnosticsController
import com.drivedeck.ui.overlays.SpeedometerPickerController
import com.drivedeck.ui.overlays.ThemedDialogHelper
import com.drivedeck.ui.overlays.ThemedDialogOption
import com.drivedeck.ui.overlays.VehicleOverlayController
import com.drivedeck.ui.overlays.VoltMusicController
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
    private lateinit var resetTripDialogController: ResetTripDialogController
    private lateinit var musicFullscreenController: MusicFullscreenController
    private lateinit var voltMusicController: VoltMusicController
    private lateinit var focusModeController: FocusModeController

    private var activeTab: DockTab = DockTab.MAP
    private var activeTheme: AppTheme = AppTheme.CLASSIC_DARK
    private var activeCenterMode: CenterPanelMode = CenterPanelMode.MAP
    private var isFullscreenMap: Boolean = false
    private var isVoltTripExpanded: Boolean = false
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
        vehicleController.updateState(state)
        if (activeTab == DockTab.MEDIA) {
            musicFullscreenController.updateState(state)
            voltMusicController.updateState(state)
        }
        if (focusModeController.isActive()) {
            focusModeController.updateState(state)
        }
        if (searchController.isActive()) {
            searchController.updateRouteState(state.route)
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

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(UiScale.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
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
            onFollowStateChanged = { following -> updateRecenterButtonStyle(following) },
            onMapSingleTap = {
                if (!isFullscreenMap && binding.overlayHost.visibility != View.VISIBLE) {
                    enterFullscreenMap()
                }
            }
        )
        mapController.onCreate(savedInstanceState)

        volumeController = VolumeController(
            context = this,
            seekBar = binding.bottomDock.seekBarVolume,
            valueLabel = binding.bottomDock.tvVolumeValue,
            onVolumeSynced = {
                if (activeTab == DockTab.MEDIA) {
                    musicFullscreenController.syncVolumeLabel()
                }
            }
        )
        appsDrawerController = AppsDrawerController(
            context = this,
            onAppLaunched = { closeOverlay() },
            onClose = { closeOverlay() }
        )
        settingsController = SettingsDiagnosticsController(
            context = this,
            prefsStore = prefsStore,
            onAppThemeSelected = { chosen -> applyAppTheme(chosen) },
            onUiScaleChanged = { applyUiScaleChange() },
            onOpenSpeedometerPicker = { openSpeedometerStylePicker() },
            onMapStylePreferenceChanged = { mapController.reloadStyle() },
            onOpenTripHistory = { openTripsOverlay() },
            onClose = { closeOverlay() }
        )
        speedometerPickerController = SpeedometerPickerController(
            context = this,
            getCurrentStyle = { SpeedometerStyle.fromKey(prefsStore.getSpeedometerStyleKey()) },
            onStyleSelected = { chosen ->
                prefsStore.setSpeedometerStyleKey(chosen.storageKey)
                val speedo = binding.panelLeft.speedometerView
                speedo.setStyle(chosen)
                renderer.render(currentState)
                UiAnimator.cancel(speedo)
                speedo.alpha = 0.45f
                speedo.scaleX = 0.90f
                speedo.scaleY = 0.90f
                UiAnimator.animateView(speedo)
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
            prefsStore = prefsStore,
            onResetTrip = { driveDeckService?.saveAndResetTrip() },
            getSavedTrips = { driveDeckService?.getSavedTrips().orEmpty() },
            onClearHistory = { driveDeckService?.clearSavedTrips() },
            onClose = { closeOverlay() }
        )
        resetTripDialogController = ResetTripDialogController(
            context = this,
            onConfirmReset = {
                val saved = driveDeckService?.saveAndResetTrip()
                closeOverlay()
                val msg = if (saved != null) {
                    String.format(Locale.US, "Saved %.1f km trip and reset", saved.distanceKm)
                } else {
                    "Trip stats reset"
                }
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            },
            onCancel = { closeOverlay() }
        )
        musicFullscreenController = MusicFullscreenController(
            context = this,
            onHome = { closeOverlay() },
            onOpenSourcePlayer = { openActiveMediaAppOrPrompt() },
            onPlayPause = {
                if (currentState.media.requiresNotificationAccess) {
                    openNotificationAccessPrompt()
                } else {
                    driveDeckService?.mediaPlayPause()
                }
            },
            onNext = { driveDeckService?.mediaNext() },
            onPrevious = { driveDeckService?.mediaPrevious() },
            onSeekToSeconds = { sec -> driveDeckService?.mediaSeekTo(sec) },
            onToggleShuffle = { driveDeckService?.mediaToggleShuffle() == true },
            onToggleRepeat = { driveDeckService?.mediaToggleRepeat() == true },
            onSkipToQueueItem = { id -> driveDeckService?.mediaSkipToQueueItem(id) },
            onVolumeChanged = { volumeController.syncFromSystem() }
        )
        voltMusicController = VoltMusicController(
            context = this,
            onHome = { closeOverlay() },
            onOpenSourcePlayer = { openActiveMediaAppOrPrompt() },
            onPlayPause = {
                if (currentState.media.requiresNotificationAccess) {
                    openNotificationAccessPrompt()
                } else {
                    driveDeckService?.mediaPlayPause()
                }
            },
            onNext = { driveDeckService?.mediaNext() },
            onPrevious = { driveDeckService?.mediaPrevious() },
            onSeekToSeconds = { sec -> driveDeckService?.mediaSeekTo(sec) },
            onSkipToQueueItem = { id -> driveDeckService?.mediaSkipToQueueItem(id) },
            onVolumeChanged = { volumeController.syncFromSystem() }
        )
        focusModeController = FocusModeController(
            context = this,
            onExitToDashboard = { closeOverlay() },
            onOpenFullMap = {
                closeOverlay()
                enterFullscreenMap()
            },
            onPlayPause = {
                if (currentState.media.requiresNotificationAccess) {
                    openNotificationAccessPrompt()
                } else {
                    driveDeckService?.mediaPlayPause()
                }
            },
            onNext = { driveDeckService?.mediaNext() }
        )
        searchController = SearchOverlayController(
            context = this,
            recentsStore = RecentPlacesStore(this),
            getBiasCoordinates = {
                Pair(currentState.location.latitude, currentState.location.longitude)
            },
            onPreviewDestination = { destination ->
                driveDeckService?.startNavigation(destination)
            },
            onCancelPreview = {
                driveDeckService?.stopNavigation()
                mapController.recenter()
            },
            onConfirmStart = {
                closeOverlay()
                mapController.recenter()
            },
            onClose = { hadUnconfirmedPreview ->
                if (hadUnconfirmedPreview) {
                    driveDeckService?.stopNavigation()
                    mapController.recenter()
                }
                closeOverlay()
            }
        )
        searchController.setRoutePreviewFitter { points ->
            mapController.fitRouteForPreview(points)
        }

        setupInteractions()
        setupBackNavigation()

        binding.panelLeft.speedometerView.setStyle(
            SpeedometerStyle.fromKey(prefsStore.getSpeedometerStyleKey())
        )
        activeTheme = AppTheme.fromKey(prefsStore.getAppThemeKey())
        activeCenterMode = CenterPanelMode.fromKey(prefsStore.getCenterPanelModeKey())
        applyThemeLayout()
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

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handled = super.dispatchKeyEvent(event)
        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE -> volumeController.syncSoon()
        }
        return handled
    }

    private fun updateRecenterButtonStyle(following: Boolean) {
        val tint = ContextCompat.getColor(
            this,
            if (following) R.color.accent_blue else R.color.text_secondary
        )
        binding.panelCenter.btnRecenter.setColorFilter(tint)
        binding.panelCenter.fullMapHud.btnFullRecenter.setColorFilter(tint)
        binding.panelCenter.voltHud.btnVoltRecenter.setColorFilter(
            if (following) Color.parseColor("#D4FF3F") else Color.parseColor("#9CA3AF")
        )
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

    private fun applyAppTheme(chosen: AppTheme) {
        val currentNight = AppCompatDelegate.getDefaultNightMode() == AppCompatDelegate.MODE_NIGHT_YES ||
            activeTheme.usesNightMode
        activeTheme = chosen

        if (chosen.usesNightMode == currentNight) {
            // Same Day/Night mode (e.g. Classic Dark <-> Volt Drive): switch layout cleanly without GL teardown
            closeOverlay()
            applyThemeLayout()
            mapController.refreshRouteColor()
            renderer.render(currentState)
            return
        }

        // Crossing Day/Night boundary: tear down MapView's GL TextureView cleanly before Activity recreation
        closeOverlay()
        binding.panelCenter.mapView.visibility = View.GONE
        binding.root.post {
            AppCompatDelegate.setDefaultNightMode(
                if (chosen.usesNightMode) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
            )
        }
    }

    private fun applyUiScaleChange() {
        closeOverlay()
        binding.panelCenter.mapView.visibility = View.GONE
        binding.root.post {
            recreate()
        }
    }

    private fun applyThemeLayout() {
        val isVolt = activeTheme == AppTheme.VOLT_DRIVE
        renderer.setVoltMode(isVolt)

        if (isVolt) {
            isFullscreenMap = false
            renderer.setFullscreenMap(false)
            renderer.setCenterPanelMode(CenterPanelMode.MAP)

            binding.topBar.root.visibility = View.GONE
            binding.panelLeft.root.visibility = View.GONE
            binding.panelRight.root.visibility = View.GONE
            binding.bottomDock.root.visibility = View.GONE
            binding.panelCenter.centerModeBar.visibility = View.GONE
            binding.panelCenter.compactMapControls.visibility = View.GONE
            binding.panelCenter.fullMapHud.fullMapHudRoot.visibility = View.GONE

            binding.dashboardRoot.setPadding(0, 0, 0, 0)
            (binding.deckRow.layoutParams as? android.widget.LinearLayout.LayoutParams)?.apply {
                topMargin = 0
                bottomMargin = 0
                binding.deckRow.layoutParams = this
            }
            (binding.panelCenter.root.layoutParams as? android.widget.LinearLayout.LayoutParams)?.apply {
                marginStart = 0
                marginEnd = 0
                binding.panelCenter.root.layoutParams = this
            }
            binding.panelCenter.centerPanelRoot.background = null
            binding.panelCenter.centerPanelRoot.clipToOutline = false
            binding.panelCenter.mapCardContainer.background = null
            binding.panelCenter.mapCardContainer.clipToOutline = false
            binding.panelCenter.voltHud.voltHudRoot.visibility = View.VISIBLE
        } else {
            val density = resources.displayMetrics.density
            val padH = resources.getDimensionPixelSize(R.dimen.screen_padding_h)
            val colGap = resources.getDimensionPixelSize(R.dimen.column_gap)

            binding.panelCenter.voltHud.voltHudRoot.visibility = View.GONE
            binding.panelCenter.centerPanelRoot.setBackgroundResource(R.drawable.bg_panel_card)
            binding.panelCenter.centerPanelRoot.clipToOutline = true
            binding.panelCenter.mapCardContainer.background = null
            binding.panelCenter.mapCardContainer.clipToOutline = true

            binding.dashboardRoot.setPadding(padH, (6f * density).toInt(), padH, (10f * density).toInt())
            (binding.deckRow.layoutParams as? android.widget.LinearLayout.LayoutParams)?.apply {
                topMargin = (6f * density).toInt()
                bottomMargin = (10f * density).toInt()
                binding.deckRow.layoutParams = this
            }
            (binding.panelCenter.root.layoutParams as? android.widget.LinearLayout.LayoutParams)?.apply {
                marginStart = colGap
                marginEnd = colGap
                binding.panelCenter.root.layoutParams = this
            }

            binding.topBar.root.visibility = View.VISIBLE
            binding.panelLeft.root.visibility = View.VISIBLE
            binding.panelRight.root.visibility = View.VISIBLE
            binding.bottomDock.root.visibility = View.VISIBLE
            binding.panelCenter.centerModeBar.visibility = View.VISIBLE
            binding.panelCenter.compactMapControls.visibility = View.VISIBLE
            renderer.setCenterPanelMode(activeCenterMode)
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
        val formattedTime = timeFormat.format(now)
        binding.panelLeft.tvClock.text = formattedTime
        binding.panelLeft.tvDate.text = dateFormat.format(now)
        binding.panelCenter.voltHud.tvVoltClock.text = formattedTime
        if (activeTab == DockTab.MEDIA) {
            musicFullscreenController.updateClock(formattedTime)
        }
        if (focusModeController.isActive()) {
            focusModeController.updateClock(formattedTime)
        }
    }

    private fun setupInteractions() {
        val dock = binding.bottomDock

        binding.topBar.btnFocusMode.setOnClickListener { openFocusMode() }

        binding.panelCenter.tabCenterMap.setOnClickListener { selectCenterMode(CenterPanelMode.MAP) }
        binding.panelCenter.tabCenterTrip.setOnClickListener { selectCenterMode(CenterPanelMode.TRIP) }
        binding.panelCenter.tabCenterWeather.setOnClickListener { selectCenterMode(CenterPanelMode.WEATHER) }
        binding.panelCenter.tabCenterCompass.setOnClickListener { selectCenterMode(CenterPanelMode.COMPASS) }

        dock.dockMap.setOnClickListener {
            if (binding.overlayHost.visibility == View.VISIBLE) {
                closeOverlay()
            } else if (!isFullscreenMap) {
                enterFullscreenMap()
            }
        }

        dock.dockMedia.setOnClickListener {
            openFullscreenMusic()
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
                showOverlay(
                    DockTab.SETTINGS,
                    settingsController.createView(binding.overlayHost),
                    fullBleed = true
                )
            }
        }

        dock.btnWhereTo.setOnClickListener {
            openSearchOverlay()
        }
        binding.panelLeft.speedometerView.setOnClickListener {
            if (binding.panelLeft.speedometerView.getStyle() == SpeedometerStyle.LIMIT_FOCUS) {
                showSpeedLimitOverrideDialog()
            }
        }
        binding.panelLeft.speedometerView.setOnLongClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            openSpeedometerStylePicker()
            true
        }
        binding.panelLeft.cardTrip.setOnClickListener { confirmAndResetTrip() }
        binding.panelLeft.cardTrip.setOnLongClickListener {
            openTripsOverlay()
            true
        }
        binding.panelLeft.speedLimitContainer.setOnClickListener { showSpeedLimitOverrideDialog() }
        binding.panelCenter.btnZoomIn.setOnClickListener { mapController.zoomIn() }
        binding.panelCenter.btnZoomOut.setOnClickListener { mapController.zoomOut() }
        binding.panelCenter.btnRecenter.setOnClickListener { mapController.recenter() }
        binding.panelCenter.btnStopRoute.setOnClickListener { driveDeckService?.stopNavigation() }

        // Full-Screen Map HUD actions
        val hud = binding.panelCenter.fullMapHud
        hud.btnFullHome.setOnClickListener { exitFullscreenMap() }
        hud.btnFullSearch.setOnClickListener {
            openSearchOverlay()
        }
        hud.btnFullPhone.setOnClickListener {
            if (!AppLauncherHelper.launchDialer(this)) {
                Toast.makeText(this, "No phone dialer found on panel", Toast.LENGTH_SHORT).show()
            }
        }
        hud.btnFullApps.setOnClickListener {
            showOverlay(DockTab.APPS, appsDrawerController.createView(binding.overlayHost))
        }
        hud.btnFullRecenter.setOnClickListener { mapController.recenter() }
        hud.btnFullStopRoute.setOnClickListener { driveDeckService?.stopNavigation() }
        hud.fullSpeedCard.setOnClickListener { showSpeedLimitOverrideDialog() }
        hud.fullMusicTextGroup.setOnClickListener { openFullscreenMusic() }
        hud.btnFullMediaPrev.setOnClickListener { driveDeckService?.mediaPrevious() }
        hud.btnFullMediaPlayPause.setOnClickListener {
            if (currentState.media.requiresNotificationAccess) {
                openNotificationAccessPrompt()
            } else {
                driveDeckService?.mediaPlayPause()
            }
        }
        hud.btnFullMediaNext.setOnClickListener { driveDeckService?.mediaNext() }
        binding.panelRight.albumArtContainer.setOnClickListener { openFullscreenMusic() }
        binding.panelRight.tvTrackTitle.setOnClickListener { openFullscreenMusic() }
        binding.panelRight.btnMediaPrev.setOnClickListener { driveDeckService?.mediaPrevious() }
        binding.panelRight.btnMediaPlayPause.setOnClickListener {
            if (currentState.media.requiresNotificationAccess) {
                openNotificationAccessPrompt()
            } else {
                driveDeckService?.mediaPlayPause()
            }
        }
        binding.panelRight.btnMediaNext.setOnClickListener { driveDeckService?.mediaNext() }

        // Volt Drive HUD interactions
        val volt = binding.panelCenter.voltHud
        volt.btnVoltTripToggle.setOnClickListener {
            isVoltTripExpanded = !isVoltTripExpanded
            renderer.setVoltTripExpanded(isVoltTripExpanded)
            renderer.render(currentState)
        }
        volt.btnVoltTripToggle.setOnLongClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            openTripsOverlay()
            true
        }
        volt.voltTripCard.setOnClickListener { openTripsOverlay() }
        volt.btnVoltResetTrip.setOnClickListener { confirmAndResetTrip() }
        volt.btnVoltFocus.setOnClickListener { openFocusMode() }
        volt.btnVoltRecenter.setOnClickListener { mapController.recenter() }
        volt.btnVoltSettings.setOnClickListener {
            showOverlay(
                DockTab.SETTINGS,
                settingsController.createView(binding.overlayHost),
                fullBleed = true
            )
        }
        volt.btnVoltStopRoute.setOnClickListener { driveDeckService?.stopNavigation() }
        volt.voltSpeedLimitRow.setOnClickListener { showSpeedLimitOverrideDialog() }
        volt.voltMusicTapGroup.setOnClickListener { openFullscreenMusic() }
        volt.btnVoltMediaPrev.setOnClickListener { driveDeckService?.mediaPrevious() }
        volt.btnVoltMediaPlayPause.setOnClickListener {
            if (currentState.media.requiresNotificationAccess) {
                openNotificationAccessPrompt()
            } else {
                driveDeckService?.mediaPlayPause()
            }
        }
        volt.btnVoltMediaNext.setOnClickListener { driveDeckService?.mediaNext() }
        volt.btnVoltSearch.setOnClickListener {
            openSearchOverlay()
        }
        volt.btnVoltPhone.setOnClickListener {
            if (!AppLauncherHelper.launchDialer(this)) {
                Toast.makeText(this, "No phone dialer found on panel", Toast.LENGTH_SHORT).show()
            }
        }
        volt.btnVoltApps.setOnClickListener {
            showOverlay(DockTab.APPS, appsDrawerController.createView(binding.overlayHost))
        }

        binding.overlayHost.setOnClickListener { closeOverlay() }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.overlayHost.visibility == View.VISIBLE) {
                    closeOverlay()
                } else if (isFullscreenMap) {
                    exitFullscreenMap()
                }
            }
        })
    }

    private fun selectCenterMode(mode: CenterPanelMode) {
        if (activeCenterMode == mode) return
        activeCenterMode = mode
        prefsStore.setCenterPanelModeKey(mode.storageKey)
        renderer.setCenterPanelMode(mode, animate = true)
    }

    private fun enterFullscreenMap() {
        if (isFullscreenMap || activeTheme == AppTheme.VOLT_DRIVE) return
        isFullscreenMap = true
        renderer.setFullscreenMap(true)
        renderer.setCenterPanelMode(CenterPanelMode.MAP)

        binding.topBar.root.visibility = View.GONE
        binding.panelLeft.root.visibility = View.GONE
        binding.panelRight.root.visibility = View.GONE
        binding.bottomDock.root.visibility = View.GONE
        binding.panelCenter.centerModeBar.visibility = View.GONE

        binding.dashboardRoot.setPadding(0, 0, 0, 0)
        (binding.deckRow.layoutParams as? android.widget.LinearLayout.LayoutParams)?.apply {
            topMargin = 0
            bottomMargin = 0
            binding.deckRow.layoutParams = this
        }
        (binding.panelCenter.root.layoutParams as? android.widget.LinearLayout.LayoutParams)?.apply {
            marginStart = 0
            marginEnd = 0
            binding.panelCenter.root.layoutParams = this
        }
        binding.panelCenter.mapCardContainer.background = null
        binding.panelCenter.mapCardContainer.clipToOutline = false
        binding.panelCenter.compactMapControls.visibility = View.GONE

        val hudRoot = binding.panelCenter.fullMapHud.fullMapHudRoot
        hudRoot.alpha = 0f
        hudRoot.visibility = View.VISIBLE
        UiAnimator.animateView(hudRoot)
            .alpha(1f)
            .setDuration(220L)
            .setInterpolator(overlayEnterInterpolator)
            .start()

        renderer.render(currentState)
    }

    private fun exitFullscreenMap() {
        if (!isFullscreenMap) return
        isFullscreenMap = false
        renderer.setFullscreenMap(false)

        val density = resources.displayMetrics.density
        val padH = resources.getDimensionPixelSize(R.dimen.screen_padding_h)
        val colGap = resources.getDimensionPixelSize(R.dimen.column_gap)

        UiAnimator.cancel(binding.panelCenter.fullMapHud.fullMapHudRoot)
        binding.panelCenter.fullMapHud.fullMapHudRoot.visibility = View.GONE
        binding.panelCenter.centerModeBar.visibility = View.VISIBLE
        binding.panelCenter.compactMapControls.visibility = View.VISIBLE
        renderer.setCenterPanelMode(activeCenterMode)
        binding.panelCenter.mapCardContainer.setBackgroundResource(R.drawable.bg_panel_card)
        binding.panelCenter.mapCardContainer.clipToOutline = true

        binding.dashboardRoot.setPadding(padH, (6f * density).toInt(), padH, (10f * density).toInt())
        (binding.deckRow.layoutParams as? android.widget.LinearLayout.LayoutParams)?.apply {
            topMargin = (6f * density).toInt()
            bottomMargin = (10f * density).toInt()
            binding.deckRow.layoutParams = this
        }
        (binding.panelCenter.root.layoutParams as? android.widget.LinearLayout.LayoutParams)?.apply {
            marginStart = colGap
            marginEnd = colGap
            binding.panelCenter.root.layoutParams = this
        }

        binding.topBar.root.visibility = View.VISIBLE
        binding.panelLeft.root.visibility = View.VISIBLE
        binding.panelRight.root.visibility = View.VISIBLE
        binding.bottomDock.root.visibility = View.VISIBLE

        renderer.render(currentState)
    }

    private fun openTripsOverlay() {
        if (activeTheme == AppTheme.VOLT_DRIVE) {
            binding.panelCenter.voltHud.voltHudRoot.visibility = View.GONE
        }
        showOverlay(
            DockTab.VEHICLE,
            vehicleController.createView(binding.overlayHost, currentState),
            fullBleed = true
        )
    }

    private fun showOverlay(tab: DockTab, overlayView: View, fullBleed: Boolean = false) {
        if (tab != DockTab.VEHICLE) {
            vehicleController.clear()
        }
        if (tab != DockTab.MEDIA) {
            musicFullscreenController.clear()
            voltMusicController.clear()
        }
        focusModeController.clear()
        if (tab != DockTab.MAP) {
            searchController.clear()
        }
        isClosingOverlay = false
        activeTab = tab

        val host = binding.overlayHost
        val density = resources.displayMetrics.density
        val pad = if (fullBleed) 0 else (24f * density).toInt()
        host.setPadding(pad, pad, pad, pad)

        UiAnimator.cancel(host)
        host.removeAllViews()
        host.addView(overlayView)
        host.visibility = View.VISIBLE

        host.alpha = 0f
        overlayView.alpha = 0f
        overlayView.scaleX = if (fullBleed) 0.97f else 0.93f
        overlayView.scaleY = if (fullBleed) 0.97f else 0.93f
        overlayView.translationY = (if (fullBleed) 12f else 22f) * density

        UiAnimator.animateView(host)
            .alpha(1f)
            .setDuration(200L)
            .setInterpolator(overlayEnterInterpolator)
            .start()

        UiAnimator.animateView(overlayView)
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
        val wasSearchActive = searchController.isActive()
        val hadUnconfirmed = searchController.hasUnconfirmedPreview()
        vehicleController.clear()
        musicFullscreenController.clear()
        voltMusicController.clear()
        focusModeController.clear()
        searchController.clear()
        if (wasSearchActive) {
            if (hadUnconfirmed) {
                driveDeckService?.stopNavigation()
                mapController.recenter()
            }
            if (activeTheme == AppTheme.VOLT_DRIVE) {
                applyThemeLayout()
            } else if (isFullscreenMap) {
                isFullscreenMap = false
                enterFullscreenMap()
            } else {
                applyThemeLayout()
            }
        } else if (activeTheme == AppTheme.VOLT_DRIVE) {
            binding.panelCenter.voltHud.voltHudRoot.visibility = View.VISIBLE
        }
        activeTab = DockTab.MAP
        renderer.highlightDockTab(DockTab.MAP)

        val child = if (host.childCount > 0) host.getChildAt(0) else null
        val density = resources.displayMetrics.density

        UiAnimator.cancel(child)
        if (child != null) {
            UiAnimator.animateView(child)
                .alpha(0f)
                .scaleX(0.94f)
                .scaleY(0.94f)
                .translationY(16f * density)
                .setDuration(180L)
                .setInterpolator(overlayExitInterpolator)
                .start()
        }

        UiAnimator.cancel(host)
        UiAnimator.animateView(host)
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

    private fun openSearchOverlay() {
        // Expand the live MapView edge-to-edge behind the split search overlay
        renderer.setCenterPanelMode(CenterPanelMode.MAP)
        binding.topBar.root.visibility = View.GONE
        binding.panelLeft.root.visibility = View.GONE
        binding.panelRight.root.visibility = View.GONE
        binding.bottomDock.root.visibility = View.GONE
        binding.panelCenter.centerModeBar.visibility = View.GONE
        binding.panelCenter.compactMapControls.visibility = View.GONE
        binding.panelCenter.fullMapHud.fullMapHudRoot.visibility = View.GONE
        binding.panelCenter.voltHud.voltHudRoot.visibility = View.GONE
        binding.panelCenter.turnCard.visibility = View.GONE
        binding.panelCenter.etaCard.visibility = View.GONE

        binding.dashboardRoot.setPadding(0, 0, 0, 0)
        (binding.deckRow.layoutParams as? android.widget.LinearLayout.LayoutParams)?.apply {
            topMargin = 0
            bottomMargin = 0
            binding.deckRow.layoutParams = this
        }
        (binding.panelCenter.root.layoutParams as? android.widget.LinearLayout.LayoutParams)?.apply {
            marginStart = 0
            marginEnd = 0
            binding.panelCenter.root.layoutParams = this
        }
        binding.panelCenter.centerPanelRoot.background = null
        binding.panelCenter.centerPanelRoot.clipToOutline = false
        binding.panelCenter.mapCardContainer.background = null
        binding.panelCenter.mapCardContainer.clipToOutline = false

        showOverlay(
            tab = DockTab.MAP,
            overlayView = searchController.createView(binding.overlayHost),
            fullBleed = true
        )
    }

    private fun openFullscreenMusic() {
        if (activeTheme == AppTheme.VOLT_DRIVE) {
            showOverlay(
                tab = DockTab.MEDIA,
                overlayView = voltMusicController.createView(binding.overlayHost, currentState),
                fullBleed = true
            )
            return
        }
        val clockText = binding.panelLeft.tvClock.text?.toString().orEmpty()
        showOverlay(
            tab = DockTab.MEDIA,
            overlayView = musicFullscreenController.createView(binding.overlayHost, currentState, clockText),
            fullBleed = true
        )
    }

    private fun openFocusMode() {
        val clockText = binding.panelLeft.tvClock.text?.toString().orEmpty()
        showOverlay(
            tab = DockTab.MAP,
            overlayView = focusModeController.createView(binding.overlayHost, currentState, clockText),
            fullBleed = true
        )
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
        // On car panels, try the native Bluetooth Music app first, then installed streaming players
        if (AppLauncherHelper.launchCarBluetoothMusicApp(this)) {
            return
        }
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
        val labels = listOf(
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
        val options = labels.mapIndexed { idx, label ->
            ThemedDialogOption(
                title = label,
                isSelected = values[idx] == current
            )
        }
        ThemedDialogHelper.showOptionList(
            context = this,
            title = "Speed Limit Override",
            subtitle = "Temporarily override road speed limit",
            options = options
        ) { which ->
            val chosen = values[which]
            driveDeckService?.setManualSpeedLimit(chosen)
            val msg = if (chosen == null) "Speed limit: Auto" else "Speed limit set to $chosen km/h"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    }

    private fun confirmAndResetTrip() {
        showOverlay(
            DockTab.MAP,
            resetTripDialogController.createView(binding.overlayHost, currentState.trip)
        )
    }

    private fun showPhasePlaceholder(phaseNumber: Int) {
        Toast.makeText(
            this,
            getString(R.string.phase0_placeholder_toast, phaseNumber),
            Toast.LENGTH_SHORT
        ).show()
    }
}
