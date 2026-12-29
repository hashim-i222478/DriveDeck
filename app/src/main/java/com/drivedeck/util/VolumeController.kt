package com.drivedeck.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.SeekBar
import android.widget.TextView

/**
 * Keeps the bottom-right volume SeekBar (and any active music overlay via [onVolumeSynced])
 * synced in real time with Android & car-panel volume using:
 * 1. Settings.System + Settings.Global ContentObservers
 * 2. VOLUME_CHANGED_ACTION / MASTER_VOLUME_CHANGED_ACTION / STREAM_MUTE_CHANGED_ACTION broadcasts
 * 3. Direct sync hooks from Activity hardware volume key events
 * 4. Lightweight 500 ms foreground sync check for car ROMs that mutate volume without broadcasting
 */
class VolumeController(
    private val context: Context,
    private val seekBar: SeekBar,
    private val valueLabel: TextView,
    private val onVolumeSynced: ((Int) -> Unit)? = null
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isRegistered = false
    private var isObserverRegistered = false
    private var isUserDragging = false
    private var isPolling = false
    private var lastSyncedVol: Int = -1
    private var lastSyncedMax: Int = -1

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (!isUserDragging) {
                syncFromSystem()
            }
        }
    }

    private val settingsObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            if (!isUserDragging) {
                syncFromSystem()
            }
        }
    }

    private val pollTicker = object : Runnable {
        override fun run() {
            if (!isPolling) return
            if (!isUserDragging) {
                val cur = CarVolumeHelper.getCurrentVolume(audioManager)
                val max = CarVolumeHelper.getMaxVolume(audioManager)
                if (cur != lastSyncedVol || max != lastSyncedMax) {
                    syncFromSystem()
                }
            }
            mainHandler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    fun attach() {
        val maxVol = CarVolumeHelper.getMaxVolume(audioManager)
        seekBar.max = maxVol
        syncFromSystem()

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                valueLabel.text = progress.toString()
                if (fromUser) {
                    val applied = CarVolumeHelper.setVolume(audioManager, progress)
                    lastSyncedVol = applied
                    onVolumeSynced?.invoke(applied)
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {
                isUserDragging = true
            }

            override fun onStopTrackingTouch(sb: SeekBar?) {
                isUserDragging = false
                syncFromSystem()
            }
        })

        if (!isRegistered) {
            val filter = IntentFilter().apply {
                addAction("android.media.VOLUME_CHANGED_ACTION")
                addAction("android.media.MASTER_VOLUME_CHANGED_ACTION")
                addAction("android.media.STREAM_MUTE_CHANGED_ACTION")
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(volumeReceiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    context.registerReceiver(volumeReceiver, filter)
                }
                isRegistered = true
            }
        }

        if (!isObserverRegistered) {
            runCatching {
                context.contentResolver.registerContentObserver(
                    Settings.System.CONTENT_URI,
                    true,
                    settingsObserver
                )
                context.contentResolver.registerContentObserver(
                    Settings.Global.CONTENT_URI,
                    true,
                    settingsObserver
                )
                isObserverRegistered = true
            }
        }

        if (!isPolling) {
            isPolling = true
            mainHandler.postDelayed(pollTicker, POLL_INTERVAL_MS)
        }
    }

    fun detach() {
        isPolling = false
        mainHandler.removeCallbacks(pollTicker)
        if (isRegistered) {
            runCatching { context.unregisterReceiver(volumeReceiver) }
            isRegistered = false
        }
        if (isObserverRegistered) {
            runCatching { context.contentResolver.unregisterContentObserver(settingsObserver) }
            isObserverRegistered = false
        }
    }

    fun syncFromSystem() {
        val maxVol = CarVolumeHelper.getMaxVolume(audioManager)
        if (seekBar.max != maxVol) {
            seekBar.max = maxVol
        }
        val current = CarVolumeHelper.getCurrentVolume(audioManager)
        lastSyncedVol = current
        lastSyncedMax = maxVol
        if (seekBar.progress != current) {
            seekBar.progress = current
        }
        valueLabel.text = current.toString()
        onVolumeSynced?.invoke(current)
    }

    /** Delayed sync helper for hardware volume key events after AudioManager applies the step. */
    fun syncSoon() {
        mainHandler.post { syncFromSystem() }
        mainHandler.postDelayed({ syncFromSystem() }, 80L)
        mainHandler.postDelayed({ syncFromSystem() }, 220L)
    }

    companion object {
        private const val POLL_INTERVAL_MS = 500L
    }
}
