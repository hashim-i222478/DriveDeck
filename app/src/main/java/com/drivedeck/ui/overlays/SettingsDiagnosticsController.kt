package com.drivedeck.ui.overlays

import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.drivedeck.R
import com.drivedeck.databinding.OverlaySettingsDiagnosticsBinding
import com.drivedeck.storage.PrefsStore
import com.drivedeck.ui.AppTheme
import com.drivedeck.ui.UiScale
import com.drivedeck.ui.map.MapStyleProvider
import com.drivedeck.ui.views.SpeedometerStyle
import com.drivedeck.util.AppLauncherHelper
import com.drivedeck.util.DeviceDiagnostics

/**
 * Modern sidebar-driven Settings overlay adapting to both Classic (Dark/Light) and Volt Drive.
 * Sections: Map & driving | Permissions | Trip history | About device.
 */
class SettingsDiagnosticsController(
    private val context: Context,
    private val prefsStore: PrefsStore,
    private val onAppThemeSelected: (AppTheme) -> Unit,
    private val onUiScaleChanged: () -> Unit,
    private val onOpenSpeedometerPicker: () -> Unit,
    private val onMapStylePreferenceChanged: () -> Unit,
    private val onOpenTripHistory: () -> Unit,
    private val onClose: () -> Unit
) {
    private enum class SidebarSection {
        MAP_DRIVING, PERMISSIONS, ABOUT
    }

    private var activeSection: SidebarSection = SidebarSection.MAP_DRIVING

    fun createView(parent: ViewGroup): View {
        val binding = OverlaySettingsDiagnosticsBinding.inflate(
            LayoutInflater.from(context),
            parent,
            false
        )

        val greenText = ContextCompat.getColor(context, R.color.status_green)
        val blueText = ContextCompat.getColor(context, R.color.accent_blue)
        val primaryText = ContextCompat.getColor(context, R.color.text_primary)
        val secondaryText = ContextCompat.getColor(context, R.color.text_secondary)
        val onAccentClassic = ContextCompat.getColor(context, R.color.on_accent)
        val voltLime = Color.parseColor("#D4FF3F")
        val voltOnLime = Color.parseColor("#090B0E")

        fun selectSection(section: SidebarSection) {
            activeSection = section
            val isVolt = prefsStore.isVoltThemeEnabled()
            val activePillBg = if (isVolt) R.drawable.bg_pill_active_volt else R.drawable.bg_pill_active_classic
            val activePillText = if (isVolt) voltOnLime else onAccentClassic

            val tabMap = mapOf(
                SidebarSection.MAP_DRIVING to binding.navTabMapDriving,
                SidebarSection.PERMISSIONS to binding.navTabPermissions,
                SidebarSection.ABOUT to binding.navTabAbout
            )
            for ((sec, tv) in tabMap) {
                if (sec == section) {
                    tv.setBackgroundResource(activePillBg)
                    tv.setTextColor(activePillText)
                } else {
                    tv.background = null
                    tv.setTextColor(primaryText)
                }
            }

            binding.sectionMapDriving.visibility =
                if (section == SidebarSection.MAP_DRIVING) View.VISIBLE else View.GONE
            binding.sectionPermissions.visibility =
                if (section == SidebarSection.PERMISSIONS) View.VISIBLE else View.GONE
            binding.sectionAbout.visibility =
                if (section == SidebarSection.ABOUT) View.VISIBLE else View.GONE

            binding.tvSettingsSectionTitle.text = when (section) {
                SidebarSection.MAP_DRIVING -> "Map & driving"
                SidebarSection.PERMISSIONS -> "Permissions"
                SidebarSection.ABOUT -> "About device"
            }
        }

        fun applySegmentedState(
            buttons: List<Pair<Boolean, TextView>>,
            isVolt: Boolean
        ) {
            val activeBg = if (isVolt) R.drawable.bg_pill_active_volt else R.drawable.bg_pill_active_classic
            val activeText = if (isVolt) voltOnLime else onAccentClassic
            for ((selected, tv) in buttons) {
                if (selected) {
                    tv.setBackgroundResource(activeBg)
                    tv.setTextColor(activeText)
                } else {
                    tv.background = null
                    tv.setTextColor(primaryText)
                }
            }
        }

        fun refresh() {
            val diag = DeviceDiagnostics.collect(context)
            val currentTheme = AppTheme.fromKey(prefsStore.getAppThemeKey())
            val isVolt = currentTheme == AppTheme.VOLT_DRIVE
            val accentColor = if (isVolt) voltLime else blueText
            val trackBg = if (isVolt) R.drawable.bg_pill_track_volt else R.drawable.bg_pill_track_classic

            binding.tvAppVersionBadge.text = "DriveDeck ${diag.versionLabel}"

            // Theme-adaptive surface backgrounds
            if (isVolt) {
                binding.settingsRoot.setBackgroundColor(Color.parseColor("#0A0B0D"))
                binding.settingsSidebar.setBackgroundColor(Color.parseColor("#111316"))
                binding.btnCloseSettings.setBackgroundResource(R.drawable.bg_volt_pill_btn)
            } else {
                binding.settingsRoot.setBackgroundColor(ContextCompat.getColor(context, R.color.bg_root))
                binding.settingsSidebar.setBackgroundColor(ContextCompat.getColor(context, R.color.bg_panel))
                binding.btnCloseSettings.setBackgroundResource(R.drawable.bg_inner_card)
            }

            binding.trackThemeToggle.setBackgroundResource(trackBg)
            binding.trackUiScaleToggle.setBackgroundResource(trackBg)
            binding.trackMapSourceToggle.setBackgroundResource(trackBg)
            binding.btnSpeedoStyle.setBackgroundResource(trackBg)
            binding.btnOrsKeyAction.setBackgroundResource(trackBg)
            binding.btnOfflineFileAction.setBackgroundResource(trackBg)
            binding.badgePermLocation.setBackgroundResource(trackBg)
            binding.badgePermNotif.setBackgroundResource(trackBg)
            binding.btnSetDefaultLauncher.setBackgroundResource(trackBg)
            binding.badgeBootStart.setBackgroundResource(trackBg)

            // Theme segmented toggle (Volt Drive | Dark | Light)
            applySegmentedState(
                listOf(
                    (currentTheme == AppTheme.VOLT_DRIVE) to binding.btnThemeVolt,
                    (currentTheme == AppTheme.CLASSIC_DARK) to binding.btnThemeDark,
                    (currentTheme == AppTheme.CLASSIC_LIGHT) to binding.btnThemeLight
                ),
                isVolt
            )
            binding.tvAppThemeSub.text = currentTheme.subtitle

            // Display size segmented toggle (Standard | Large | XL)
            val currentScale = UiScale.fromKey(prefsStore.getUiScaleKey())
            applySegmentedState(
                listOf(
                    (currentScale == UiScale.STANDARD) to binding.btnScaleStandard,
                    (currentScale == UiScale.CAR_LARGE) to binding.btnScaleLarge,
                    (currentScale == UiScale.CAR_XL) to binding.btnScaleXl
                ),
                isVolt
            )
            binding.tvUiScaleSub.text = currentScale.subtitle

            // Speedometer style
            val activeSpeedo = SpeedometerStyle.fromKey(prefsStore.getSpeedometerStyleKey())
            binding.btnSpeedoStyle.text = "${activeSpeedo.title} ›"
            binding.btnSpeedoStyle.setTextColor(accentColor)

            // Map source segmented toggle (Online | Offline)
            val isOfflineActive = diag.isOfflineMapEnabled && diag.offlineFileFound
            applySegmentedState(
                listOf(
                    !isOfflineActive to binding.btnMapOnline,
                    isOfflineActive to binding.btnMapOffline
                ),
                isVolt
            )
            binding.tvMapSourceSub.text = if (isOfflineActive) {
                "Using local pakistan.pmtiles offline"
            } else {
                "OpenFreeMap tiles"
            }

            // ORS API key
            if (diag.orsKeyConfigured) {
                binding.tvOrsKeySub.text = "OpenRouteService active (2,000 req/day)"
                binding.btnOrsKeyAction.text = "Edit key"
                binding.btnOrsKeyAction.setTextColor(greenText)
            } else {
                binding.tvOrsKeySub.text = "Using the demo router"
                binding.btnOrsKeyAction.text = "Add key"
                binding.btnOrsKeyAction.setTextColor(accentColor)
            }

            // Offline Pakistan map
            if (diag.offlineFileFound) {
                binding.tvOfflinePath.text = diag.offlineExpectedPath
                binding.btnOfflineFileAction.text = diag.offlineFileSizeLabel
                binding.btnOfflineFileAction.setTextColor(greenText)
            } else {
                binding.tvOfflinePath.text = "Not placed yet"
                binding.btnOfflineFileAction.text = "Add file"
                binding.btnOfflineFileAction.setTextColor(accentColor)
            }

            // Permissions tab
            binding.badgePermLocation.text = if (diag.locationGranted) "Granted" else "Grant"
            binding.badgePermLocation.setTextColor(if (diag.locationGranted) greenText else accentColor)

            binding.badgePermNotif.text = if (diag.notificationAccessGranted) "Granted" else "Enable"
            binding.badgePermNotif.setTextColor(if (diag.notificationAccessGranted) greenText else accentColor)

            binding.btnSetDefaultLauncher.setTextColor(accentColor)

            val bootOn = prefsStore.isBootAutoStartEnabled()
            binding.badgeBootStart.text = if (bootOn) "Enabled" else "Off"
            binding.badgeBootStart.setTextColor(if (bootOn) greenText else secondaryText)

            // About device tab
            binding.tvHwDevice.text = diag.deviceLabel
            binding.tvHwOsAbi.text = diag.osAndAbiLabel
            binding.tvHwDisplay.text = diag.displayLabel
            binding.tvHwGps.text = diag.gpsLabel
            binding.tvHwGps.setTextColor(if (diag.gpsReady) greenText else secondaryText)
            binding.tvHwBluetooth.text = diag.bluetoothLabel
            binding.tvHwPlayServices.text = diag.playServicesLabel
            binding.tvCarAudioBtReport.text = diag.carAudioBtDebugReport

            selectSection(activeSection)
        }

        refresh()

        binding.btnCloseSettings.setOnClickListener { onClose() }
        binding.navTabMapDriving.setOnClickListener { selectSection(SidebarSection.MAP_DRIVING) }
        binding.navTabPermissions.setOnClickListener { selectSection(SidebarSection.PERMISSIONS) }
        binding.navTabTripHistory.setOnClickListener { onOpenTripHistory() }
        binding.navTabAbout.setOnClickListener { selectSection(SidebarSection.ABOUT) }

        fun pickTheme(chosen: AppTheme) {
            val active = AppTheme.fromKey(prefsStore.getAppThemeKey())
            if (chosen == active) return
            prefsStore.setAppThemeKey(chosen.storageKey)
            onAppThemeSelected(chosen)
            refresh()
        }

        binding.btnThemeVolt.setOnClickListener { pickTheme(AppTheme.VOLT_DRIVE) }
        binding.btnThemeDark.setOnClickListener { pickTheme(AppTheme.CLASSIC_DARK) }
        binding.btnThemeLight.setOnClickListener { pickTheme(AppTheme.CLASSIC_LIGHT) }

        fun pickScale(chosen: UiScale) {
            val active = UiScale.fromKey(prefsStore.getUiScaleKey())
            if (chosen == active) return
            prefsStore.setUiScaleKey(chosen.storageKey)
            onUiScaleChanged()
        }

        binding.btnScaleStandard.setOnClickListener { pickScale(UiScale.STANDARD) }
        binding.btnScaleLarge.setOnClickListener { pickScale(UiScale.CAR_LARGE) }
        binding.btnScaleXl.setOnClickListener { pickScale(UiScale.CAR_XL) }

        binding.rowSpeedoStyle.setOnClickListener { onOpenSpeedometerPicker() }

        binding.btnMapOnline.setOnClickListener {
            if (prefsStore.isOfflineMapEnabled()) {
                prefsStore.setOfflineMapEnabled(false)
                onMapStylePreferenceChanged()
                refresh()
            }
        }

        binding.btnMapOffline.setOnClickListener {
            if (!MapStyleProvider.hasOfflineMap(context, prefsStore.getOfflineMapPath())) {
                val expected = MapStyleProvider.resolveOfflineFile(context, prefsStore.getOfflineMapPath())
                Toast.makeText(
                    context,
                    "Copy pakistan.pmtiles to:\n${expected.absolutePath}",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            if (!prefsStore.isOfflineMapEnabled()) {
                prefsStore.setOfflineMapEnabled(true)
                onMapStylePreferenceChanged()
                refresh()
            }
        }

        binding.rowOrsKey.setOnClickListener {
            ThemedDialogHelper.showTextInput(
                context = context,
                title = "OpenRouteService API Key",
                message = "Free 2,000 req/day key from openrouteservice.org. Leave blank to use the demo router.",
                hint = "Paste free OpenRouteService API key",
                initialValue = prefsStore.getOrsApiKey()
            ) { entered ->
                prefsStore.setOrsApiKey(entered)
                Toast.makeText(context, "Routing key saved", Toast.LENGTH_SHORT).show()
                refresh()
            }
        }

        binding.rowOfflineFile.setOnClickListener {
            val expected = MapStyleProvider.resolveOfflineFile(context, prefsStore.getOfflineMapPath())
            Toast.makeText(
                context,
                "Place pakistan.pmtiles at:\n${expected.absolutePath}",
                Toast.LENGTH_LONG
            ).show()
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
}
