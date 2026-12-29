package com.drivedeck.util

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.drivedeck.BuildConfig
import com.drivedeck.service.MediaNotificationListener
import com.drivedeck.sources.MediaSource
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
    val orsKeyConfigured: Boolean,
    val carAudioBtDebugReport: String
)

/**
 * Inspects the Dellson car Android panel capabilities (including BT packages, active media
 * sessions/notifications, audio stream ranges, and vendor volume keys) for Settings → About device.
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
            orsKeyConfigured = orsConfigured,
            carAudioBtDebugReport = buildCarAudioBtReport(context, notifAccessGranted)
        )
    }

    private fun buildCarAudioBtReport(context: Context, notifGranted: Boolean): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val streamsLine = if (am != null) {
            val m = "${am.getStreamVolume(AudioManager.STREAM_MUSIC)}/${am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}"
            val r = "${am.getStreamVolume(AudioManager.STREAM_RING)}/${am.getStreamMaxVolume(AudioManager.STREAM_RING)}"
            val s = "${am.getStreamVolume(AudioManager.STREAM_SYSTEM)}/${am.getStreamMaxVolume(AudioManager.STREAM_SYSTEM)}"
            val v = "${am.getStreamVolume(AudioManager.STREAM_VOICE_CALL)}/${am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)}"
            "MUSIC $m · RING $r · SYS $s · VOICE $v · active=${am.isMusicActive}"
        } else {
            "AudioManager unavailable"
        }

        val sessionsLine = if (notifGranted) {
            runCatching {
                val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
                val comp = ComponentName(context, MediaNotificationListener::class.java)
                val list = msm.getActiveSessions(comp)
                if (list.isEmpty()) {
                    "None"
                } else {
                    list.take(3).joinToString(" | ") { c ->
                        val t = c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "<empty>"
                        val st = c.playbackState?.state ?: -1
                        "${c.packageName} (t=$t, st=$st)"
                    }
                }
            }.getOrDefault("Unavailable")
        } else {
            "Notification Access not granted"
        }

        val carPkgs = findCarVendorPackages(context)
        val volKeys = queryVendorVolumeKeys(context)

        return buildString {
            appendLine("Board: ${Build.BOARD} · HW: ${Build.HARDWARE} · Device: ${Build.DEVICE}")
            appendLine("Streams: $streamsLine")
            appendLine("Sessions: $sessionsLine")
            appendLine("Media Notifs: ${MediaNotificationListener.activeMediaSummary}")
            appendLine("BT Broadcast: ${MediaSource.lastBroadcastAction}")
            appendLine("Car/BT Pkgs: ${carPkgs.ifEmpty { "None detected" }}")
            append("Vol Keys: ${volKeys.ifEmpty { "None found" }}")
        }
    }

    private fun findCarVendorPackages(context: Context): String {
        val keywords = listOf(
            "syu", "fyt", "ts.", "tw.", "xyauto", "forfan", "goc", "mcu",
            "jancar", "qf.", "nwd", "atc.", "autochips", "microntek", "hct",
            "zlink", "carlink", "btmusic", ".bt", "bluetooth", "canbus"
        )
        return runCatching {
            val pm = context.packageManager
            val installed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(0)
            }
            installed
                .map { it.packageName }
                .filter { pkg ->
                    val lower = pkg.lowercase()
                    pkg != context.packageName &&
                        !lower.startsWith("com.google.") &&
                        keywords.any { kw -> lower.contains(kw) }
                }
                .distinct()
                .sorted()
                .take(14)
                .joinToString(", ")
        }.getOrDefault("")
    }

    private fun queryVendorVolumeKeys(context: Context): String {
        val found = ArrayList<String>()
        scanSettingsUri(context, Settings.System.CONTENT_URI, "sys", found)
        scanSettingsUri(context, Settings.Global.CONTENT_URI, "glb", found)
        return found.take(12).joinToString(", ")
    }

    private fun scanSettingsUri(
        context: Context,
        uri: Uri,
        prefix: String,
        out: MutableList<String>
    ) {
        runCatching {
            context.contentResolver.query(uri, arrayOf("name", "value"), null, null, null)?.use { c ->
                val nameIdx = c.getColumnIndex("name")
                val valIdx = c.getColumnIndex("value")
                if (nameIdx < 0 || valIdx < 0) return
                while (c.moveToNext() && out.size < 16) {
                    val name = c.getString(nameIdx)?.lowercase() ?: continue
                    if (name.contains("vol") || name.contains("mcu") || name.contains("bt_music")) {
                        val value = c.getString(valIdx) ?: ""
                        if (value.length <= 24) {
                            out.add("$prefix:$name=$value")
                        }
                    }
                }
            }
        }
    }
}
