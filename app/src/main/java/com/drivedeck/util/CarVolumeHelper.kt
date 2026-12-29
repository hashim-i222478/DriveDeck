package com.drivedeck.util

import android.media.AudioManager

/**
 * Shared volume helper tuned for aftermarket Android car panels (Dellson / TS / FYT / XYAuto).
 * Uses FLAG_SHOW_UI + adjustSuggestedStreamVolume so car-panel AudioService / MCU volume bridges
 * receive the change (many panels ignore silent setStreamVolume(..., 0) during Bluetooth audio).
 */
object CarVolumeHelper {

    fun getMaxVolume(audioManager: AudioManager): Int {
        return runCatching {
            audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        }.getOrDefault(15).coerceAtLeast(1)
    }

    fun getCurrentVolume(audioManager: AudioManager): Int {
        return runCatching {
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        }.getOrDefault(0).coerceAtLeast(0)
    }

    fun stepVolume(audioManager: AudioManager, delta: Int): Int {
        val direction = when {
            delta > 0 -> AudioManager.ADJUST_RAISE
            delta < 0 -> AudioManager.ADJUST_LOWER
            else -> AudioManager.ADJUST_SAME
        }
        runCatching {
            audioManager.adjustSuggestedStreamVolume(
                direction,
                AudioManager.STREAM_MUSIC,
                AudioManager.FLAG_SHOW_UI
            )
        }.onFailure {
            runCatching {
                audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    direction,
                    AudioManager.FLAG_SHOW_UI
                )
            }
        }
        return getCurrentVolume(audioManager)
    }

    fun setVolume(audioManager: AudioManager, target: Int): Int {
        val max = getMaxVolume(audioManager)
        val clamped = target.coerceIn(0, max)
        val before = getCurrentVolume(audioManager)
        runCatching {
            audioManager.setStreamVolume(
                AudioManager.STREAM_MUSIC,
                clamped,
                AudioManager.FLAG_SHOW_UI
            )
        }
        val after = getCurrentVolume(audioManager)
        if (after == before && clamped != before) {
            return stepVolume(audioManager, if (clamped > before) 1 else -1)
        }
        return after
    }
}
