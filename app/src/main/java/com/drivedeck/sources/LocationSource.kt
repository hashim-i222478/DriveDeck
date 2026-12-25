package com.drivedeck.sources

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.drivedeck.state.LocationSnapshot

/**
 * Owns Android LocationManager + GnssStatus callbacks (zero Google Play Services).
 * Feeds every raw fix through [GpsFilter] and exposes the latest clean [LocationSnapshot].
 */
class LocationSource(
    private val context: Context,
    private val onAcceptedFix: (FilteredFix) -> Unit,
    private val onStateChanged: () -> Unit
) {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val filter = GpsFilter()

    private var isStarted = false
    private var lastFix: FilteredFix? = null
    private var lastFixRealtimeMs: Long = 0L
    private var lastAltitudeMeters: Int? = null
    private var satellitesUsed: Int = 0
    private var satellitesVisible: Int = 0

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleRawLocation(location)
        }

        override fun onProviderEnabled(provider: String) {
            onStateChanged()
        }

        override fun onProviderDisabled(provider: String) {
            filter.resetSpeedOnSignalLoss()
            lastFixRealtimeMs = 0L
            onStateChanged()
        }

        @Deprecated("Deprecated in Android API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
            // No-op; GnssStatus + staleness checks track fix health cleanly across API 26–36.
        }
    }

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            val total = status.satelliteCount
            for (i in 0 until total) {
                if (status.usedInFix(i)) {
                    used++
                }
            }
            if (used != satellitesUsed || total != satellitesVisible) {
                satellitesUsed = used
                satellitesVisible = total
                onStateChanged()
            }
        }

        override fun onStopped() {
            satellitesUsed = 0
            satellitesVisible = 0
            onStateChanged()
        }
    }

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (isStarted) return true
        if (!hasLocationPermission()) return false

        val hasGps = runCatching {
            locationManager.allProviders.contains(LocationManager.GPS_PROVIDER)
        }.getOrDefault(false)
        if (!hasGps) return false

        return runCatching {
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                UPDATE_INTERVAL_MS,
                0f,
                locationListener,
                Looper.getMainLooper()
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                locationManager.registerGnssStatusCallback(context.mainExecutor, gnssCallback)
            } else {
                @Suppress("DEPRECATION")
                locationManager.registerGnssStatusCallback(gnssCallback, mainHandler)
            }
            isStarted = true
            true
        }.getOrDefault(false)
    }

    fun stop() {
        if (!isStarted) return
        runCatching { locationManager.removeUpdates(locationListener) }
        runCatching { locationManager.unregisterGnssStatusCallback(gnssCallback) }
        isStarted = false
    }

    fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun snapshot(nowRealtimeMs: Long = SystemClock.elapsedRealtime()): LocationSnapshot {
        val fix = lastFix
        val isFresh = fix != null && lastFixRealtimeMs > 0L && (nowRealtimeMs - lastFixRealtimeMs) <= FIX_STALE_MS
        if (!isFresh && fix != null) {
            filter.resetSpeedOnSignalLoss()
        }

        // Emulators injecting mock fixes via `adb emu geo fix` / GPX often don't emit GnssStatus
        // callbacks; display satellitesUsed when available, keeping hasFix accurate either way.
        return LocationSnapshot(
            latitude = fix?.latitude,
            longitude = fix?.longitude,
            accuracyMeters = if (isFresh) fix.accuracyMeters else null,
            speedKmh = if (isFresh) fix.displaySpeedKmh else 0,
            bearingDeg = fix?.bearingDeg ?: 0,
            compassCardinal = fix?.compassCardinal ?: "N",
            satellitesUsed = satellitesUsed,
            satellitesVisible = satellitesVisible,
            hasFix = isFresh,
            altitudeMeters = lastAltitudeMeters,
            fixTimestampMs = lastFixRealtimeMs
        )
    }

    private fun handleRawLocation(location: Location) {
        if (location.hasAltitude()) {
            lastAltitudeMeters = kotlin.math.round(location.altitude).toInt()
        }
        val elapsedMs = if (location.elapsedRealtimeNanos > 0L) {
            location.elapsedRealtimeNanos / 1_000_000L
        } else {
            SystemClock.elapsedRealtime()
        }

        val raw = RawGpsFix(
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = if (location.hasAccuracy()) location.accuracy else Float.MAX_VALUE,
            speedMps = if (location.hasSpeed()) location.speed else null,
            bearingDeg = if (location.hasBearing()) location.bearing else null,
            elapsedRealtimeMs = elapsedMs
        )

        val accepted = filter.process(raw) ?: return
        lastFix = accepted
        lastFixRealtimeMs = SystemClock.elapsedRealtime()
        onAcceptedFix(accepted)
        onStateChanged()
    }

    companion object {
        // Keep minTime well below 1000 ms so real 1 Hz GPS chips with ±20 ms jitter never get
        // throttled by Android's LocationManager into 0.5 Hz (every 2 s) updates.
        private const val UPDATE_INTERVAL_MS = 250L
        private const val FIX_STALE_MS = 6_000L
    }
}
