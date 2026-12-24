package com.drivedeck.util

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.drivedeck.BuildConfig

/**
 * Inspects the Dellson car Android panel capabilities for Phase 0 hardware validation.
 */
object DeviceDiagnostics {

    fun buildReport(context: Context): String {
        val dm = context.resources.displayMetrics
        val pm = context.packageManager
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

        val hasGpsHardware = pm.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS)
        val gpsProviderEnabled = runCatching {
            lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
        }.getOrDefault(false)
        val allProviders = runCatching { lm?.allProviders?.joinToString(", ") }.getOrNull() ?: "none"

        val playServicesInstalled = runCatching {
            pm.getPackageInfo("com.google.android.gms", 0)
            true
        }.getOrDefault(false)

        val locationGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val enabledListeners = runCatching {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        }.getOrNull().orEmpty()
        val notifAccessGranted = enabledListeners.contains(context.packageName)

        val btAdapter = runCatching { bm?.adapter }.getOrNull()
        val btState = when {
            btAdapter == null -> "Unavailable"
            btAdapter.isEnabled -> "Enabled"
            else -> "Disabled"
        }

        val currentVol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
        val maxVol = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: -1

        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val defaultHomePkg = pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName ?: "unknown"
        val isDefaultLauncher = defaultHomePkg == context.packageName

        return buildString {
            appendLine("=== DriveDeck Phase 0 Panel Diagnostics ===")
            appendLine("App Version      : ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})")
            appendLine("Device           : ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            appendLine("Android OS       : Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Supported ABIs   : ${Build.SUPPORTED_ABIS.joinToString(", ")}")
            appendLine("Screen           : ${dm.widthPixels}x${dm.heightPixels} px @ ${dm.densityDpi} dpi (${(dm.widthPixels / dm.density).toInt()}x${(dm.heightPixels / dm.density).toInt()} dp)")
            appendLine()
            appendLine("=== Hardware & Services ===")
            appendLine("GPS Feature      : ${if (hasGpsHardware) "YES" else "NO"}")
            appendLine("GPS Provider On  : ${if (gpsProviderEnabled) "YES" else "NO"} (providers: $allProviders)")
            appendLine("Location Perm    : ${if (locationGranted) "GRANTED" else "NOT GRANTED"}")
            appendLine("Play Services    : ${if (playServicesInstalled) "Present (unused by DriveDeck)" else "Not installed (OK)"}")
            appendLine("Notif Access     : ${if (notifAccessGranted) "GRANTED" else "NOT GRANTED (needed in Phase 3)"}")
            appendLine("Bluetooth        : $btState")
            appendLine("Media Volume     : $currentVol / $maxVol (STREAM_MUSIC)")
            appendLine("Default Launcher : $defaultHomePkg (${if (isDefaultLauncher) "DriveDeck" else "Other"})")
        }
    }
}
