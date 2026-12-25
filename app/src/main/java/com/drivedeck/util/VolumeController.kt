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
 * synced in real time with Android STREAM_MUSIC volume using:
 * 1. Settings.System ContentObserver (official real-time Android volume observer)
 * 2. android.media.VOLUME_CHANGED_ACTION broadcast (RECEIVER_EXPORTED on API 33+)
 * 3. Direct sync hooks from Activity hardware volume key events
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

    fun attach() {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        seekBar.max = maxVol
        syncFromSystem()

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                valueLabel.text = progress.toString()
                if (fromUser) {
                    runCatching {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
                    }
                    onVolumeSynced?.invoke(progress)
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
            val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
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
                isObserverRegistered = true
            }
        }
    }

    fun detach() {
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
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        if (seekBar.max != maxVol) {
            seekBar.max = maxVol
        }
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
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
    }
}
