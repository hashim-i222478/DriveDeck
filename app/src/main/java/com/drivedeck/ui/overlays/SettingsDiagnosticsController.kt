package com.drivedeck.ui.overlays

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import com.drivedeck.databinding.OverlaySettingsDiagnosticsBinding
import com.drivedeck.util.AppLauncherHelper
import com.drivedeck.util.DeviceDiagnostics

/**
 * Phase 0 Settings & Hardware Diagnostics overlay for verifying ABI, screen density,
 * GPS provider, Bluetooth, Notification Access, and Default Launcher setup on the panel.
 */
class SettingsDiagnosticsController(
    private val context: Context,
    private val onClose: () -> Unit
) {
    fun createView(parent: ViewGroup): View {
        val binding = OverlaySettingsDiagnosticsBinding.inflate(
            LayoutInflater.from(context),
            parent,
            false
        )

        fun refresh() {
            binding.tvDiagnosticsReport.text = DeviceDiagnostics.buildReport(context)
        }

        refresh()

        binding.btnRefreshDiag.setOnClickListener { refresh() }
        binding.btnCloseSettings.setOnClickListener { onClose() }

        binding.btnOpenNotifAccess.setOnClickListener {
            if (!AppLauncherHelper.openNotificationListenerSettings(context)) {
                Toast.makeText(context, "Notification access screen not available on this ROM", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnOpenAppPermissions.setOnClickListener {
            AppLauncherHelper.openAppDetailsSettings(context)
        }

        binding.btnOpenHomeLauncher.setOnClickListener {
            if (!AppLauncherHelper.openHomeLauncherSettings(context)) {
                Toast.makeText(context, "Home launcher picker not available on this ROM", Toast.LENGTH_SHORT).show()
            }
        }

        return binding.root
    }
}
