package com.drivedeck.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.drivedeck.R
import com.drivedeck.sources.BluetoothSource
import com.drivedeck.sources.FilteredFix
import com.drivedeck.sources.LocationSource
import com.drivedeck.sources.MediaSource
import com.drivedeck.sources.PlaceResult
import com.drivedeck.sources.RouteSource
import com.drivedeck.sources.SavedTripRecord
import com.drivedeck.sources.SpeedLimitSource
import com.drivedeck.sources.TripStats
import com.drivedeck.sources.WeatherSource
import com.drivedeck.state.DashboardState
import com.drivedeck.storage.PrefsStore
import com.drivedeck.storage.TripLogStore
import com.drivedeck.ui.DashboardActivity
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Single long-lived foreground service that owns all live data sources for DriveDeck
 * and emits an immutable [DashboardState] snapshot to the UI at most once per second (<= 1 Hz).
 */
class DriveDeckService : Service() {

    fun interface StateListener {
        fun onStateChanged(state: DashboardState)
    }

    inner class LocalBinder : Binder() {
        fun getService(): DriveDeckService = this@DriveDeckService
    }

    private val binder = LocalBinder()
    private val listeners = CopyOnWriteArraySet<StateListener>()
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var prefsStore: PrefsStore
    private lateinit var tripLogStore: TripLogStore
    private lateinit var tripStats: TripStats
    private lateinit var locationSource: LocationSource
    private lateinit var mediaSource: MediaSource
    private lateinit var bluetoothSource: BluetoothSource
    private lateinit var routeSource: RouteSource
    private lateinit var speedLimitSource: SpeedLimitSource
    private lateinit var weatherSource: WeatherSource

    private var isForegroundActive = false
    private var lastTripPersistRealtimeMs = 0L
    private var lastPublishRealtimeMs = 0L
    private var lastGpsPublishRealtimeMs = 0L
    private var currentState: DashboardState = DashboardState.initialLive()

    private val publishTicker = object : Runnable {
        override fun run() {
            if (SystemClock.elapsedRealtime() - lastPublishRealtimeMs >= UI_TICK_MS) {
                publishSnapshot(force = false)
            }
            mainHandler.postDelayed(this, UI_TICK_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefsStore = PrefsStore(this)
        tripLogStore = TripLogStore(this)

        val saved = prefsStore.loadActiveTrip()
        tripStats = TripStats(
            initialDistanceMeters = saved.distanceMeters,
            initialMovingTimeMs = saved.movingTimeMs,
            initialMaxSpeedKmh = saved.maxSpeedKmh,
            initialStartedAtEpochMs = saved.startedAtEpochMs
        )

        locationSource = LocationSource(
            context = this,
            onAcceptedFix = { fix -> onAcceptedLocationFix(fix) },
            onStateChanged = { /* Picked up cleanly on the 1 Hz publish tick */ }
        )

        mediaSource = MediaSource(
            context = this,
            onStateChanged = { mainHandler.post { publishSnapshot(force = false) } }
        )

        bluetoothSource = BluetoothSource(
            context = this,
            onStateChanged = { mainHandler.post { publishSnapshot(force = false) } }
        )

        routeSource = RouteSource(
            prefsStore = prefsStore,
            onStateChanged = { mainHandler.post { publishSnapshot(force = true) } },
            onStatusNotice = { msg ->
                mainHandler.post {
                    Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                }
            }
        )

        speedLimitSource = SpeedLimitSource(
            onStateChanged = { mainHandler.post { publishSnapshot(force = false) } }
        )

        weatherSource = WeatherSource(
            prefsStore = prefsStore,
            onStateChanged = { mainHandler.post { publishSnapshot(force = false) } }
        )

        createNotificationChannel()
        ensureLocationStarted()
        mediaSource.start()
        bluetoothSource.start()
        publishSnapshot(force = true)
        mainHandler.postDelayed(publishTicker, UI_TICK_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureLocationStarted()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacks(publishTicker)
        locationSource.stop()
        mediaSource.stop()
        bluetoothSource.stop()
        routeSource.release()
        speedLimitSource.release()
        weatherSource.release()
        persistActiveTrip()
    }

    fun setManualSpeedLimit(limitKmh: Int?) {
        speedLimitSource.setManualOverride(limitKmh)
        publishSnapshot(force = true)
    }

    fun getManualSpeedLimit(): Int? = speedLimitSource.getManualOverride()

    fun startNavigation(destination: PlaceResult) {
        val loc = locationSource.snapshot()
        val originLat = loc.latitude ?: DEFAULT_FALLBACK_LAT
        val originLon = loc.longitude ?: DEFAULT_FALLBACK_LON
        routeSource.startNavigation(originLat, originLon, destination)
    }

    fun stopNavigation() {
        routeSource.stopNavigation()
    }

    /** Re-checks media notification access and Bluetooth connection state (e.g. on resume). */
    fun refreshMediaAndBluetooth() {
        mediaSource.refreshSessions()
        bluetoothSource.refresh()
        publishSnapshot(force = false)
    }

    fun mediaPlayPause() {
        mediaSource.playPause()
        mainHandler.postDelayed({ publishSnapshot(force = false) }, 150L)
    }

    fun mediaNext() {
        mediaSource.skipNext()
        mainHandler.postDelayed({ publishSnapshot(force = false) }, 150L)
    }

    fun mediaPrevious() {
        mediaSource.skipPrevious()
        mainHandler.postDelayed({ publishSnapshot(force = false) }, 150L)
    }

    fun mediaSeekTo(positionSec: Int) {
        mediaSource.seekToSeconds(positionSec)
        mainHandler.postDelayed({ publishSnapshot(force = false) }, 150L)
    }

    fun mediaSkipToQueueItem(queueId: Long) {
        mediaSource.skipToQueueItem(queueId)
        mainHandler.postDelayed({ publishSnapshot(force = false) }, 200L)
    }

    fun mediaToggleShuffle(): Boolean = mediaSource.toggleShuffle()

    fun mediaToggleRepeat(): Boolean = mediaSource.toggleRepeat()

    /**
     * Starts foreground location tracking once location permission has been granted.
     * Safe to call repeatedly (idempotent).
     */
    fun ensureLocationStarted(): Boolean {
        if (!locationSource.hasLocationPermission()) {
            return false
        }
        promoteToForegroundIfNeeded()
        return locationSource.start()
    }

    fun addStateListener(listener: StateListener) {
        listeners.add(listener)
        listener.onStateChanged(currentState)
    }

    fun removeStateListener(listener: StateListener) {
        listeners.remove(listener)
    }

    fun getCurrentState(): DashboardState = currentState

    /** Saves the current trip to the flat log file (if >= 0.1 km) and resets all trip counters. */
    fun saveAndResetTrip(): SavedTripRecord? {
        val archived = tripStats.toSavedRecord()
        if (archived != null) {
            tripLogStore.append(archived)
        }
        tripStats.reset()
        persistActiveTrip()
        publishSnapshot(force = true)
        return archived
    }

    fun getSavedTrips(): List<SavedTripRecord> = tripLogStore.readAll()

    fun clearSavedTrips() {
        tripLogStore.clear()
    }

    private fun onAcceptedLocationFix(fix: FilteredFix) {
        tripStats.onFix(fix)
        routeSource.onLocationFix(fix.latitude, fix.longitude, fix.elapsedRealtimeMs)
        speedLimitSource.onLocationFix(fix.latitude, fix.longitude, fix.elapsedRealtimeMs)
        weatherSource.onLocationFix(fix.latitude, fix.longitude)
        val now = SystemClock.elapsedRealtime()
        if (now - lastTripPersistRealtimeMs >= TRIP_PERSIST_INTERVAL_MS) {
            persistActiveTrip()
            lastTripPersistRealtimeMs = now
        }
        // Deliver every accepted GPS fix immediately (decoupled from non-GPS media/clock publishes
        // so timer ticks never cause beat-frequency GPS stalls or skipped fixes on real head units).
        if (now - lastGpsPublishRealtimeMs >= MIN_GPS_PUBLISH_INTERVAL_MS) {
            lastGpsPublishRealtimeMs = now
            publishSnapshot(force = false)
        }
    }

    private fun persistActiveTrip() {
        prefsStore.saveActiveTrip(
            distanceMeters = tripStats.rawDistanceMeters(),
            movingTimeMs = tripStats.rawMovingTimeMs(),
            maxSpeedKmh = tripStats.rawMaxSpeedKmh(),
            startedAtEpochMs = tripStats.startedAtEpochMs()
        )
    }

    private fun publishSnapshot(force: Boolean) {
        lastPublishRealtimeMs = SystemClock.elapsedRealtime()
        val next = currentState.copy(
            location = locationSource.snapshot(),
            trip = tripStats.snapshot(),
            speedLimit = speedLimitSource.snapshot(),
            route = routeSource.snapshot(),
            media = mediaSource.snapshot(),
            weather = weatherSource.snapshot(),
            connectivity = bluetoothSource.snapshot()
        )
        if (!force && next == currentState) return
        currentState = next
        for (listener in listeners) {
            listener.onStateChanged(next)
        }
    }

    private fun promoteToForegroundIfNeeded() {
        if (isForegroundActive) return
        val notification = buildNotification()
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
            isForegroundActive = true
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val launchIntent = Intent(this, DashboardActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nav_map)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_service_running))
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "drivedeck_gps_service"
        private const val NOTIFICATION_ID = 1001
        private const val UI_TICK_MS = 1_000L
        private const val MIN_GPS_PUBLISH_INTERVAL_MS = 200L
        private const val TRIP_PERSIST_INTERVAL_MS = 15_000L
        private const val DEFAULT_FALLBACK_LAT = 33.6844
        private const val DEFAULT_FALLBACK_LON = 73.0479
    }
}
