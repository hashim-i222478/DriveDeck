package com.drivedeck.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.drivedeck.storage.PrefsStore
import com.drivedeck.ui.DashboardActivity

/**
 * Starts DriveDeck automatically when the Dellson car panel powers on with ignition.
 * Respects the user's "Auto-Start on Boot" setting in DriveDeck Settings.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_BOOT_ACTIONS) return

        val prefs = PrefsStore(context)
        if (!prefs.isBootAutoStartEnabled()) return

        runCatching {
            val launchIntent = Intent(context, DashboardActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            context.startActivity(launchIntent)
        }
    }

    companion object {
        private val SUPPORTED_BOOT_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON"
        )
    }
}
