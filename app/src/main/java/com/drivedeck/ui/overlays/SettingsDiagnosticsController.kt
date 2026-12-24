package com.drivedeck.ui.overlays

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.drivedeck.R
import com.drivedeck.databinding.OverlaySettingsDiagnosticsBinding
import com.drivedeck.storage.PrefsStore
import com.drivedeck.ui.map.MapStyleProvider
import com.drivedeck.ui.views.SpeedometerStyle
import com.drivedeck.util.AppLauncherHelper
import com.drivedeck.util.DeviceDiagnostics

/**
 * Clean 2-column car-friendly Settings overlay for Theme, Speedometer Style, Map Source,
 * ORS API key, Android Permissions / Home Launcher setup, Trip History, and Panel Hardware info.
 */
class SettingsDiagnosticsController(
    private val context: Context,
    private val prefsStore: PrefsStore,
    private val onThemeToggled: (Boolean) -> Unit,
    private val onOpenSpeedometerPicker: () -> Unit,
    private val onMapStylePreferenceChanged: () -> Unit,
    private val onOpenTripHistory: () -> Unit,
    private val onClose: () -> Unit
) {
    fun createView(parent: ViewGroup): View {
        val binding = OverlaySettingsDiagnosticsBinding.inflate(
            LayoutInflater.from(context),
            parent,
            false
        )

        val greenText = ContextCompat.getColor(context, R.color.status_green)
        val blueText = ContextCompat.getColor(context, R.color.accent_blue)
        val mutedText = ContextCompat.getColor(context, R.color.text_secondary)

        fun applyBadge(view: TextView, label: String, style: BadgeStyle) {
            view.text = label
            when (style) {
                BadgeStyle.GREEN -> {
                    view.setBackgroundResource(R.drawable.bg_badge_green)
                    view.setTextColor(greenText)
                }
                BadgeStyle.BLUE -> {
                    view.setBackgroundResource(R.drawable.bg_badge_blue)
                    view.setTextColor(blueText)
                }
                BadgeStyle.MUTED -> {
                    view.setBackgroundResource(R.drawable.bg_badge_muted)
                    view.setTextColor(mutedText)
                }
            }
        }

        fun refresh() {
            val diag = DeviceDiagnostics.collect(context)
            binding.tvAppVersionBadge.text = diag.versionLabel

            // App & Map Theme (Dark / Light)
            val isDark = prefsStore.isDarkThemeEnabled()
            binding.tvAppThemeSub.text = if (isDark) {
                "Dark dashboard + Google Night map"
            } else {
                "Daylight dashboard + Bright map"
            }
            applyBadge(
                binding.badgeAppTheme,
                if (isDark) "Dark" else "Light",
                BadgeStyle.BLUE
            )

            // Speedometer style
            val activeSpeedo = SpeedometerStyle.fromKey(prefsStore.getSpeedometerStyleKey())
            applyBadge(binding.badgeSpeedoStyle, activeSpeedo.title, BadgeStyle.BLUE)

            // Map Source
            if (diag.isOfflineMapEnabled && diag.offlineFileFound) {
                binding.tvMapSourceSub.text = "Using local pakistan.pmtiles offline"
                applyBadge(binding.badgeMapSource, "Offline", BadgeStyle.GREEN)
            } else {
                binding.tvMapSourceSub.text = if (isDark) {
                    "Google Night style · OpenFreeMap tiles"
                } else {
                    "Daylight Liberty style · OpenFreeMap tiles"
                }
                applyBadge(binding.badgeMapSource, "Online", BadgeStyle.BLUE)
            }

            // ORS API Key
            if (diag.orsKeyConfigured) {
                binding.tvOrsKeySub.text = "OpenRouteService active (2,000 req/day)"
                applyBadge(binding.badgeOrsKey, "Configured", BadgeStyle.GREEN)
            } else {
                binding.tvOrsKeySub.text = "Demo router active · tap to add free ORS key"
                applyBadge(binding.badgeOrsKey, "Set Key", BadgeStyle.BLUE)
            }

            // Offline PMTiles file status
            binding.tvOfflinePath.text = diag.offlineExpectedPath
            applyBadge(
                binding.badgeOfflineFile,
                diag.offlineFileSizeLabel,
                if (diag.offlineFileFound) BadgeStyle.GREEN else BadgeStyle.MUTED
            )

            // Permissions & Launcher
            applyBadge(
                binding.badgePermLocation,
                if (diag.locationGranted) "Granted" else "Tap to grant",
                if (diag.locationGranted) BadgeStyle.GREEN else BadgeStyle.BLUE
            )
            applyBadge(
                binding.badgePermNotif,
                if (diag.notificationAccessGranted) "Granted" else "Tap to enable",
                if (diag.notificationAccessGranted) BadgeStyle.GREEN else BadgeStyle.BLUE
            )
            applyBadge(
                binding.badgeLauncher,
                if (diag.isDefaultLauncher) "Active" else "Set Default",
                if (diag.isDefaultLauncher) BadgeStyle.GREEN else BadgeStyle.BLUE
            )
            val bootOn = prefsStore.isBootAutoStartEnabled()
            applyBadge(
                binding.badgeBootStart,
                if (bootOn) "On" else "Off",
                if (bootOn) BadgeStyle.GREEN else BadgeStyle.MUTED
            )

            // Hardware rows
            binding.tvHwDevice.text = diag.deviceLabel
            binding.tvHwOsAbi.text = diag.osAndAbiLabel
            binding.tvHwDisplay.text = diag.displayLabel
            binding.tvHwGps.text = diag.gpsLabel
            binding.tvHwGps.setTextColor(if (diag.gpsReady) greenText else mutedText)
            binding.tvHwBluetooth.text = diag.bluetoothLabel
            binding.tvHwPlayServices.text = diag.playServicesLabel
        }

        refresh()

        binding.btnRefreshDiag.setOnClickListener { refresh() }
        binding.btnCloseSettings.setOnClickListener { onClose() }
        binding.btnOpenTripLog.setOnClickListener { onOpenTripHistory() }

        binding.rowAppTheme.setOnClickListener {
            val nextDark = !prefsStore.isDarkThemeEnabled()
            prefsStore.setDarkThemeEnabled(nextDark)
            onThemeToggled(nextDark)
        }

        binding.rowSpeedoStyle.setOnClickListener {
            onOpenSpeedometerPicker()
        }

        binding.rowMapSource.setOnClickListener {
            val wantOffline = !prefsStore.isOfflineMapEnabled()
            if (wantOffline && !MapStyleProvider.hasOfflineMap(context, prefsStore.getOfflineMapPath())) {
                val expected = MapStyleProvider.resolveOfflineFile(context, prefsStore.getOfflineMapPath())
                Toast.makeText(
                    context,
                    "Copy pakistan.pmtiles to:\n${expected.absolutePath}",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            prefsStore.setOfflineMapEnabled(wantOffline)
            onMapStylePreferenceChanged()
            refresh()
        }

        binding.rowOrsKey.setOnClickListener {
            val input = EditText(context).apply {
                hint = "Paste free OpenRouteService API key"
                setText(prefsStore.getOrsApiKey())
                setSingleLine(true)
            }
            AlertDialog.Builder(context)
                .setTitle("OpenRouteService API Key")
                .setMessage("Free 2,000 req/day key from openrouteservice.org. Leave blank to use the demo router.")
                .setView(input)
                .setPositiveButton("Save") { _, _ ->
                    prefsStore.setOrsApiKey(input.text.toString())
                    Toast.makeText(context, "Routing key saved", Toast.LENGTH_SHORT).show()
                    refresh()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        binding.rowPermLocation.setOnClickListener {
            AppLauncherHelper.openAppDetailsSettings(context)
        }

        binding.rowPermNotif.setOnClickListener {
            if (!AppLauncherHelper.openNotificationListenerSettings(context)) {
                Toast.makeText(context, "Notification access screen unavailable on this ROM", Toast.LENGTH_SHORT).show()
            }
        }

        binding.rowDefaultLauncher.setOnClickListener {
            if (!AppLauncherHelper.openHomeLauncherSettings(context)) {
                Toast.makeText(context, "Home launcher picker unavailable on this ROM", Toast.LENGTH_SHORT).show()
            }
        }

        binding.rowBootStart.setOnClickListener {
            prefsStore.setBootAutoStartEnabled(!prefsStore.isBootAutoStartEnabled())
            refresh()
        }

        return binding.root
    }

    private enum class BadgeStyle {
        GREEN, BLUE, MUTED
    }
}
