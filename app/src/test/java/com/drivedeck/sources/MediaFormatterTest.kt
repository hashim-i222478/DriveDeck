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
}
