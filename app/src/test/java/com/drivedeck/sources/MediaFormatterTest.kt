package com.drivedeck.sources

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaFormatterTest {

    @Test
    fun formatsArtistAndAlbumSubtitleCleanly() {
        assertEquals(
            "Lo-fi Collective · Evening Drive",
            MediaFormatter.formatSubtitle("Lo-fi Collective", "Evening Drive")
        )
        assertEquals("Atif Aslam", MediaFormatter.formatSubtitle("Atif Aslam", null))
        assertEquals("Coke Studio", MediaFormatter.formatSubtitle("", "Coke Studio"))
        assertEquals("", MediaFormatter.formatSubtitle("  ", null))
    }

    @Test
    fun interpolatesPlaybackPositionWhilePlayingAndHoldsWhenPaused() {
        // Playing at 1.0x from 60s for 24s => 84s
        val playingSec = MediaFormatter.computePositionSeconds(
            basePositionMs = 60_000L,
            lastUpdateRealtimeMs = 10_000L,
            playbackSpeed = 1.0f,
            isPlaying = true,
            durationMs = 222_000L,
            nowRealtimeMs = 34_000L
        )
        assertEquals(84, playingSec)

        // Paused at 60s => remains 60s regardless of elapsed time
        val pausedSec = MediaFormatter.computePositionSeconds(
            basePositionMs = 60_000L,
            lastUpdateRealtimeMs = 10_000L,
            playbackSpeed = 1.0f,
            isPlaying = false,
            durationMs = 222_000L,
            nowRealtimeMs = 50_000L
        )
        assertEquals(60, pausedSec)

        // Clamped cleanly to track duration
        val clampedSec = MediaFormatter.computePositionSeconds(
            basePositionMs = 210_000L,
            lastUpdateRealtimeMs = 10_000L,
            playbackSpeed = 1.0f,
            isPlaying = true,
            durationMs = 222_000L,
            nowRealtimeMs = 40_000L
        )
        assertEquals(222, clampedSec)
    }

    @Test
    fun parsesCarBluetoothAndLegacyMediaBroadcastExtras() {
        val initial = MediaFormatter.parseBroadcastExtras(
            action = "com.android.music.metachanged",
            extras = mapOf(
                "track" to "Midnight Roads",
                "artist" to "Lo-fi Collective",
                "album" to "Bluetooth Audio",
                "playing" to true,
                "duration" to 222_000L,
                "position" to 30_000L
            ),
            previous = null,
            nowRealtimeMs = 5_000L
        )
        assertEquals("Midnight Roads", initial?.title)
        assertEquals("Lo-fi Collective", initial?.artist)
        assertEquals(true, initial?.isPlaying)
        assertEquals(222_000L, initial?.durationMs)

        // Playstate-only broadcast preserves title/artist and flips playing state
        val paused = MediaFormatter.parseBroadcastExtras(
            action = "com.android.music.playstatechanged",
            extras = mapOf("playing" to false),
            previous = initial,
            nowRealtimeMs = 12_000L
        )
        assertEquals("Midnight Roads", paused?.title)
        assertEquals("Lo-fi Collective", paused?.artist)
        assertEquals(false, paused?.isPlaying)

        // Vendor BT Music broadcast using alternative keys ("music_name", "singer", "status")
        val vendor = MediaFormatter.parseBroadcastExtras(
            action = "com.syu.bt.ACTION_BT_MUSIC_INFO",
            extras = mapOf(
                "music_name" to "Pasoori",
                "singer" to "Ali Sethi",
                "play_state" to 1
            ),
            previous = paused,
            nowRealtimeMs = 20_000L
        )
        assertEquals("Pasoori", vendor?.title)
        assertEquals("Ali Sethi", vendor?.artist)
        assertEquals(true, vendor?.isPlaying)
    }
}
