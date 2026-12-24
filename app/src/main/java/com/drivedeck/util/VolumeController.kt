package com.drivedeck.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.widget.SeekBar
import android.widget.TextView

/**
 * Keeps the bottom-right volume SeekBar synced with Android STREAM_MUSIC volume,
 * including steering-wheel or hardware volume key changes when routed through AudioManager.
 */
class VolumeController(
    private val context: Context,
    private val seekBar: SeekBar,
    private val valueLabel: TextView
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var isRegistered = false
    private var isUserDragging = false

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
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
            context.registerReceiver(volumeReceiver, filter)
            isRegistered = true
        }
    }

    fun detach() {
        if (isRegistered) {
            runCatching { context.unregisterReceiver(volumeReceiver) }
            isRegistered = false
        }
    }

    fun syncFromSystem() {
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (seekBar.progress != current) {
            seekBar.progress = current
        }
        valueLabel.text = current.toString()
    }
}
