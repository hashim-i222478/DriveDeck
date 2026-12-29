package com.drivedeck.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.Settings

data class InstalledApp(
    val label: String,
    val packageName: String,
    val icon: Drawable
)

/**
 * Discovers and launches apps installed on the Dellson car panel (Spotify, YouTube,
 * Google Maps, factory FM radio, BT dialer, etc.) and Android settings screens.
 */
object AppLauncherHelper {

    fun loadLaunchableApps(context: Context): List<InstalledApp> {
        val pm = context.packageManager
        val queryIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(queryIntent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(queryIntent, 0)
        }

        val seenPackages = HashSet<String>(resolveInfos.size)
        val apps = ArrayList<InstalledApp>(resolveInfos.size)

        for (info in resolveInfos) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == context.packageName || !seenPackages.add(pkg)) continue
            val label = info.loadLabel(pm).toString().trim().ifEmpty { pkg }
            val icon = info.loadIcon(pm)
            apps.add(InstalledApp(label = label, packageName = pkg, icon = icon))
        }

        apps.sortBy { it.label.lowercase() }
        return apps
    }

    fun launchPackage(context: Context, packageName: String): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    /**
     * Finds the package name of the car panel's native Bluetooth Music app (if installed).
     */
    fun findCarBluetoothMusicPackage(context: Context): String? {
        val pm = context.packageManager
        val knownPackages = listOf(
            "com.syu.bt",
            "com.ts.bt",
            "com.tw.bt",
            "com.xyauto.bt",
            "com.qf.bt",
            "com.forfan.bt",
            "com.nwd.bt",
            "com.jancar.bt",
            "com.goodocom.gocsdk",
            "com.autochips.bluetooth",
            "com.incall.apps.btmusic",
            "com.hct.bt"
        )
        for (pkg in knownPackages) {
            if (pm.getLaunchIntentForPackage(pkg) != null) return pkg
        }
        val apps = loadLaunchableApps(context)
        val btApp = apps.firstOrNull { app ->
            val lower = app.label.lowercase()
            lower.contains("bt music") ||
                lower.contains("bluetooth music") ||
                lower.contains("bluetooth audio") ||
                lower.contains("a2dp")
        } ?: apps.firstOrNull { app ->
            val lower = app.label.lowercase()
            val pkg = app.packageName.lowercase()
            lower == "bluetooth" || pkg.contains(".bt") || pkg.contains("btmusic")
        }
        return btApp?.packageName
    }

    /**
     * Attempts to launch the car panel's native Bluetooth Music app (FYT/SYU, TS, TW, XYAuto, etc.)
     * so the MCU switches its audio channel to phone Bluetooth streaming.
     */
    fun launchCarBluetoothMusicApp(context: Context): Boolean {
        val pkg = findCarBluetoothMusicPackage(context) ?: return false
        return launchPackage(context, pkg)
    }

    fun launchDialer(context: Context): Boolean {
        val dialIntent = Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(dialIntent)
            true
        }.getOrDefault(false)
    }

    fun openNotificationListenerSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openAppDetailsSettings(context: Context): Boolean {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openHomeLauncherSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openSystemSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
