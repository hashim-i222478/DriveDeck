package com.drivedeck.ui.overlays

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import androidx.core.content.ContextCompat
import com.drivedeck.R
import com.drivedeck.databinding.OverlayVoltMusicBinding
import com.drivedeck.state.DashboardState
import java.util.Locale

/**
 * Full-screen split music player for the Volt Drive theme:
 * 50% full-bleed acid-lime orb/album artwork on the left, bold minimalist controls on the right.
 */
class VoltMusicController(
    private val context: Context,
    private val onHome: () -> Unit,
    private val onOpenSourcePlayer: () -> Unit,
    private val onPlayPause: () -> Unit,
    private val onNext: () -> Unit,
    private val onPrevious: () -> Unit,
    private val onSeekToSeconds: (Int) -> Unit,
    private val onSkipToQueueItem: (Long) -> Unit,
    private val onVolumeChanged: () -> Unit
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var binding: OverlayVoltMusicBinding? = null
    private var lastArtwork: Bitmap? = null
    private var lastDurationSec: Int = 0
    private var lastState: DashboardState? = null
    private var isScrubbing: Boolean = false

    fun isActive(): Boolean = binding != null

    fun createView(parent: ViewGroup, state: DashboardState): View {
        val b = OverlayVoltMusicBinding.inflate(LayoutInflater.from(context), parent, false)
        binding = b
        lastArtwork = null

        b.btnVoltMusicHome.setOnClickListener { onHome() }
        b.btnVoltMusicQueue.setOnClickListener { openQueueDialog() }
        b.voltMusicArtHost.setOnClickListener { onOpenSourcePlayer() }
        b.btnVoltFullPlayPause.setOnClickListener { onPlayPause() }
        b.btnVoltFullNext.setOnClickListener { onNext() }
        b.btnVoltFullPrev.setOnClickListener { onPrevious() }
        b.btnVoltVolDown.setOnClickListener { adjustVolume(-1) }
        b.btnVoltVolUp.setOnClickListener { adjustVolume(+1) }

        b.seekVoltMusicProgress.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && lastDurationSec > 0) {
                    val targetSec = ((progress / 1000f) * lastDurationSec).toInt()
                    b.tvVoltMusicElapsed.text = formatMinSec(targetSec)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isScrubbing = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isScrubbing = false
                if (lastDurationSec > 0 && seekBar != null) {
                    val targetSec = ((seekBar.progress / 1000f) * lastDurationSec).toInt()
                    onSeekToSeconds(targetSec)
                }
            }
        })

        updateState(state)
        return b.root
    }

    fun clear() {
        binding = null
        lastArtwork = null
    }

    fun updateState(state: DashboardState) {
        lastState = state
        val b = binding ?: return

        b.tvVoltMusicSpeed.text = "${state.location.speedKmh} km/h"
        b.tvVoltMusicSpeed.setTextColor(
            ContextCompat.getColor(
                context,
                if (state.isOverSpeedLimit) R.color.alert_red else R.color.text_primary
            )
        )
        b.voltMusicSpeedLimit.setLimit(state.speedLimit.limitKmh)

        val media = state.media
        if (media.artwork != null) {
            if (lastArtwork !== media.artwork) {
                b.ivVoltMusicHeroArt.setImageBitmap(media.artwork)
                lastArtwork = media.artwork
            }
            b.ivVoltMusicHeroArt.visibility = View.VISIBLE
            b.voltMusicHeroOrb.visibility = View.GONE
        } else {
            if (lastArtwork != null) {
                b.ivVoltMusicHeroArt.setImageDrawable(null)
                lastArtwork = null
            }
            b.ivVoltMusicHeroArt.visibility = View.GONE
            b.voltMusicHeroOrb.visibility = View.VISIBLE
        }

        b.tvVoltMusicTitle.text = media.title
        b.tvVoltMusicSubtitle.text = media.subtitle

        lastDurationSec = media.durationSec
        b.tvVoltMusicDuration.text = formatMinSec(media.durationSec)
        if (!isScrubbing) {
            b.tvVoltMusicElapsed.text = formatMinSec(media.positionSec)
            b.seekVoltMusicProgress.progress = if (media.durationSec > 0) {
                ((media.positionSec.toFloat() / media.durationSec.toFloat()) * 1000f)
                    .toInt()
                    .coerceIn(0, 1000)
            } else {
                0
            }
        }

        b.btnVoltFullPlayPause.setImageResource(
            if (media.isPlaying) R.drawable.ic_media_pause else R.drawable.ic_media_play
        )
    }

    private fun openQueueDialog() {
        val media = lastState?.media ?: return
        val upcoming = media.queue.filterNot { it.title.equals(media.title, ignoreCase = true) }
        if (upcoming.isEmpty()) {
            ThemedDialogHelper.showOptionList(
                context = context,
                title = "Up Next Queue",
                subtitle = "No upcoming songs reported by active player",
                options = listOf(
                    ThemedDialogOption(
                        title = "Open Music App",
                        subtitle = "Browse playlists & queue in player"
                    )
                )
            ) {
                onOpenSourcePlayer()
            }
            return
        }
        val options = upcoming.map { track ->
            ThemedDialogOption(
                title = track.title,
                subtitle = track.subtitle.ifEmpty { "Up next" }
            )
        }
        ThemedDialogHelper.showOptionList(
            context = context,
            title = "Up Next Queue",
            subtitle = "${upcoming.size} upcoming tracks · tap to skip",
            options = options
        ) { idx ->
            onSkipToQueueItem(upcoming[idx].queueId)
        }
    }

    private fun adjustVolume(direction: Int) {
        val flag = if (direction > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, flag, 0)
        onVolumeChanged()
    }

    private fun formatMinSec(totalSec: Int): String {
        val safe = totalSec.coerceAtLeast(0)
        return String.format(Locale.US, "%d:%02d", safe / 60, safe % 60)
    }
}
