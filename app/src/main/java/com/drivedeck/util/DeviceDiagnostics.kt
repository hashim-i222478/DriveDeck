package com.drivedeck.util

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.drivedeck.BuildConfig
import com.drivedeck.storage.PrefsStore
import com.drivedeck.ui.map.MapStyleProvider
import java.util.Locale

data class PanelDiagnosticsSnapshot(
    val versionLabel: String,
    val deviceLabel: String,
    val osAndAbiLabel: String,
    val displayLabel: String,
    val gpsReady: Boolean,
    val gpsLabel: String,
    val bluetoothLabel: String,
    val playServicesLabel: String,
    val locationGranted: Boolean,
    val notificationAccessGranted: Boolean,
    val isDefaultLauncher: Boolean,
    val isOfflineMapEnabled: Boolean,
    val offlineFileFound: Boolean,
    val offlineFileSizeLabel: String,
    val offlineExpectedPath: String,
    val orsKeyConfigured: Boolean
)

/**
 * Inspects the Dellson car Android panel capabilities into a clean structured snapshot for Settings.
 */
object DeviceDiagnostics {

    fun collect(context: Context): PanelDiagnosticsSnapshot {
        val dm = context.resources.displayMetrics
        val pm = context.packageManager
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

        val hasGpsHardware = pm.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS)
        val gpsProviderEnabled = runCatching {
            lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
        }.getOrDefault(false)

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

        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val defaultHomePkg = pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName ?: ""
        val isDefaultLauncher = defaultHomePkg == context.packageName

        val prefs = PrefsStore(context)
        val offlineFile = MapStyleProvider.resolveOfflineFile(context, prefs.getOfflineMapPath())
        val offlineFound = offlineFile.exists() && offlineFile.isFile && offlineFile.length() > 0L
        val offlineSize = if (offlineFound) {
            String.format(Locale.US, "%.1f MB", offlineFile.length() / (1024.0 * 1024.0))
        } else {
            "Not placed"
        }

        val orsConfigured = prefs.getOrsApiKey().isNotEmpty() || BuildConfig.ORS_API_KEY.isNotEmpty()
        val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"

        return PanelDiagnosticsSnapshot(
            versionLabel = "v${BuildConfig.VERSION_NAME}",
            deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            osAndAbiLabel = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · $primaryAbi",
            displayLabel = "${dm.widthPixels}×${dm.heightPixels} px · ${dm.densityDpi} dpi",
            gpsReady = hasGpsHardware && gpsProviderEnabled,
            gpsLabel = when {
                hasGpsHardware && gpsProviderEnabled -> "Active"
                hasGpsHardware -> "GPS Disabled"
                else -> "No Hardware"
            },
            bluetoothLabel = btState,
            playServicesLabel = if (playServicesInstalled) "Present (Unused)" else "None (Zero GMS)",
            locationGranted = locationGranted,
            notificationAccessGranted = notifAccessGranted,
            isDefaultLauncher = isDefaultLauncher,
            isOfflineMapEnabled = prefs.isOfflineMapEnabled(),
            offlineFileFound = offlineFound,
            offlineFileSizeLabel = offlineSize,
            offlineExpectedPath = offlineFile.absolutePath,
            orsKeyConfigured = orsConfigured
        )
    }
}
