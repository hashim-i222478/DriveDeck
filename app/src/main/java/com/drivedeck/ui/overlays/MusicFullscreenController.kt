package com.drivedeck.ui.overlays

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Outline
import android.media.AudioManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import com.drivedeck.ui.anim.UiAnimator
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.drivedeck.R
import com.drivedeck.databinding.OverlayMusicFullscreenBinding
import com.drivedeck.state.DashboardState
import java.util.Locale

/**
 * Full-screen CarPlay-style Music player overlay featuring:
 * - Clean 2-column player (large rounded artwork + scrubbable bar, 5 transport buttons, volume)
 * - Top bar with <- Home, dedicated Queue button, live 12-hour clock, live speed & limit sign
 * - Dedicated Queue page showing the current & upcoming songs exposed by the active player
 */
class MusicFullscreenController(
    private val context: Context,
    private val onHome: () -> Unit,
    private val onOpenSourcePlayer: () -> Unit,
    private val onPlayPause: () -> Unit,
    private val onNext: () -> Unit,
    private val onPrevious: () -> Unit,
    private val onSeekToSeconds: (Int) -> Unit,
    private val onToggleShuffle: () -> Boolean,
    private val onToggleRepeat: () -> Boolean,
    private val onSkipToQueueItem: (Long) -> Unit,
    private val onVolumeChanged: () -> Unit
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val pageInterpolator = DecelerateInterpolator(1.6f)

    private var activeBinding: OverlayMusicFullscreenBinding? = null
    private var queueAdapter: QueueAdapter? = null
    private var lastArtwork: Bitmap? = null
    private var isUserScrubbing: Boolean = false
    private var isQueuePageOpen: Boolean = false

    fun createView(parent: ViewGroup, state: DashboardState, clockText: String): View {
        val binding = OverlayMusicFullscreenBinding.inflate(
            LayoutInflater.from(context),
            parent,
            false
        )
        activeBinding = binding
        lastArtwork = null
        isUserScrubbing = false
        isQueuePageOpen = false

        val radiusPx = 22f * context.resources.displayMetrics.density
        binding.ivMusicAlbumArt.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }
        binding.ivMusicAlbumArt.clipToOutline = true

        val adapter = QueueAdapter(
            onQueueItemClick = { item ->
                if (!item.isPlayingNow && item.queueId >= 0L) {
                    onSkipToQueueItem(item.queueId)
                    setQueuePageVisible(binding, visible = false, animate = true)
                }
            }
        )
        queueAdapter = adapter
        binding.rvUpNext.layoutManager = LinearLayoutManager(context)
        binding.rvUpNext.adapter = adapter

        binding.btnMusicHome.setOnClickListener { onHome() }
        binding.btnMusicQueueToggle.setOnClickListener {
            setQueuePageVisible(binding, visible = !isQueuePageOpen, animate = true)
        }
        binding.btnQueueOpenPlayer.setOnClickListener { onOpenSourcePlayer() }
        binding.musicArtContainer.setOnClickListener { onOpenSourcePlayer() }
        binding.btnMusicPrev.setOnClickListener { onPrevious() }
        binding.btnMusicPlayPause.setOnClickListener { onPlayPause() }
        binding.btnMusicNext.setOnClickListener { onNext() }

        binding.btnMusicShuffle.setOnClickListener {
            if (!onToggleShuffle()) {
                Toast.makeText(context, "Shuffle not supported by active player", Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnMusicRepeat.setOnClickListener {
            if (!onToggleRepeat()) {
                Toast.makeText(context, "Repeat not supported by active player", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnMusicVolDown.setOnClickListener { adjustVolume(-1) }
        binding.btnMusicVolUp.setOnClickListener { adjustVolume(+1) }

        binding.seekBarMusicProgress.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    binding.tvMusicElapsed.text = formatMinSec(progress)
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {
                isUserScrubbing = true
            }

            override fun onStopTrackingTouch(sb: SeekBar?) {
                isUserScrubbing = false
                if (sb != null && sb.max > 0) {
                    onSeekToSeconds(sb.progress)
                }
            }
        })

        setQueuePageVisible(binding, visible = false, animate = false)
        updateClock(clockText)
        updateState(state)
        syncVolumeLabel()
        return binding.root
    }

    private fun setQueuePageVisible(
        binding: OverlayMusicFullscreenBinding,
        visible: Boolean,
        animate: Boolean
    ) {
        isQueuePageOpen = visible
        val accent = ContextCompat.getColor(context, R.color.accent_blue)
        val primary = ContextCompat.getColor(context, R.color.text_primary)
        binding.btnMusicQueueToggle.isSelected = visible
        binding.tvMusicQueueBtn.text = if (visible) "Player" else "Queue"
        binding.tvMusicQueueBtn.setTextColor(if (visible) accent else primary)
        binding.ivMusicQueueIcon.setColorFilter(if (visible) accent else primary)

        val incoming = if (visible) binding.musicQueueBody else binding.musicPlayerBody
        val outgoing = if (visible) binding.musicPlayerBody else binding.musicQueueBody
        val slidePx = 24f * context.resources.displayMetrics.density
        val dir = if (visible) 1f else -1f

        UiAnimator.cancel(incoming)
        UiAnimator.cancel(outgoing)

        if (!animate) {
            incoming.visibility = View.VISIBLE
            incoming.alpha = 1f
            incoming.translationX = 0f
            outgoing.visibility = View.GONE
            outgoing.alpha = 1f
            outgoing.translationX = 0f
            return
        }

        incoming.visibility = View.VISIBLE
        incoming.alpha = 0f
        incoming.translationX = slidePx * dir
        UiAnimator.animateView(incoming)
            .alpha(1f)
            .translationX(0f)
            .setDuration(220L)
            .setInterpolator(pageInterpolator)
            .start()

        UiAnimator.animateView(outgoing)
            .alpha(0f)
            .translationX(-slidePx * 0.6f * dir)
            .setDuration(170L)
            .setInterpolator(pageInterpolator)
            .withEndAction {
                val stillOutgoing = if (isQueuePageOpen) outgoing === binding.musicPlayerBody else outgoing === binding.musicQueueBody
                if (stillOutgoing) {
                    outgoing.visibility = View.GONE
                    outgoing.alpha = 1f
                    outgoing.translationX = 0f
                }
            }
            .start()
    }

    fun updateClock(clockText: String) {
        activeBinding?.tvMusicClock?.text = clockText
    }

    fun syncVolumeLabel() {
        val vol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        activeBinding?.tvMusicVolume?.text = "Volume $vol"
    }

    fun updateState(state: DashboardState) {
        val binding = activeBinding ?: return

        binding.tvMusicSpeed.text = "${state.location.speedKmh} km/h"
        binding.tvMusicSpeed.setTextColor(
            ContextCompat.getColor(
                context,
                if (state.isOverSpeedLimit) R.color.alert_red else R.color.text_primary
            )
        )
        binding.musicSpeedLimitSign.setLimit(state.speedLimit.limitKmh)

        val media = state.media
        if (media.artwork != null) {
            if (lastArtwork !== media.artwork) {
                binding.ivMusicAlbumArt.setImageBitmap(media.artwork)
                lastArtwork = media.artwork
            }
            binding.ivMusicAlbumArt.visibility = View.VISIBLE
            binding.musicVinylPlaceholder.visibility = View.GONE
        } else {
            if (lastArtwork != null) {
                binding.ivMusicAlbumArt.setImageDrawable(null)
                lastArtwork = null
            }
            binding.ivMusicAlbumArt.visibility = View.GONE
            binding.musicVinylPlaceholder.visibility = View.VISIBLE
        }

        binding.tvMusicTitle.text = media.title
        binding.tvMusicSubtitle.text = media.subtitle

        val duration = media.durationSec.coerceAtLeast(0)
        binding.tvMusicDuration.text = formatMinSec(duration)
        if (!isUserScrubbing) {
            binding.seekBarMusicProgress.max = duration.coerceAtLeast(1)
            binding.seekBarMusicProgress.progress = media.positionSec.coerceIn(0, duration.coerceAtLeast(1))
            binding.tvMusicElapsed.text = formatMinSec(media.positionSec)
        }

        binding.btnMusicPlayPause.setImageResource(
            if (media.isPlaying) R.drawable.ic_media_pause else R.drawable.ic_media_play
        )

        val accentColor = ContextCompat.getColor(context, R.color.accent_blue)
        val primaryText = ContextCompat.getColor(context, R.color.text_primary)
        binding.btnMusicShuffle.isSelected = media.shuffleEnabled
        binding.btnMusicShuffle.setTextColor(if (media.shuffleEnabled) accentColor else primaryText)
        binding.btnMusicRepeat.isSelected = media.repeatEnabled
        binding.btnMusicRepeat.setTextColor(if (media.repeatEnabled) accentColor else primaryText)

        // Populate dedicated Queue page with active track + upcoming queue tracks
        val rows = ArrayList<QueueRow>()
        val hasRealTrack = media.isPlaying || media.durationSec > 0 || media.activePackageName != null
        if (hasRealTrack) {
            rows.add(
                QueueRow(
                    queueId = -1L,
                    title = media.title,
                    subtitle = if (media.isPlaying) "Playing now · ${media.subtitle}" else media.subtitle,
                    isPlayingNow = true
                )
            )
        }

        var upcomingCount = 0
        for (track in media.queue) {
            if (track.title.equals(media.title, ignoreCase = true) && upcomingCount == 0) continue
            rows.add(
                QueueRow(
                    queueId = track.queueId,
                    title = track.title,
                    subtitle = track.subtitle.ifEmpty { "Up next" },
                    isPlayingNow = false
                )
            )
            upcomingCount++
        }

        binding.tvQueueCountBadge.text = if (upcomingCount == 1) "1 upcoming" else "$upcomingCount upcoming"
        binding.tvQueueEmptyHint.visibility = if (upcomingCount == 0) View.VISIBLE else View.GONE
        queueAdapter?.submit(rows)
        syncVolumeLabel()
    }

    fun clear() {
        activeBinding = null
        queueAdapter = null
        lastArtwork = null
        isUserScrubbing = false
        isQueuePageOpen = false
    }

    private fun adjustVolume(delta: Int) {
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val next = (current + delta).coerceIn(0, max)
        runCatching {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
        }
        syncVolumeLabel()
        onVolumeChanged()
    }

    private fun formatMinSec(totalSec: Int): String {
        val safe = totalSec.coerceAtLeast(0)
        return String.format(Locale.US, "%d:%02d", safe / 60, safe % 60)
    }

    private data class QueueRow(
        val queueId: Long,
        val title: String,
        val subtitle: String,
        val isPlayingNow: Boolean
    )

    private class QueueAdapter(
        private val onQueueItemClick: (QueueRow) -> Unit
    ) : RecyclerView.Adapter<QueueAdapter.Holder>() {

        private var items: List<QueueRow> = emptyList()

        fun submit(next: List<QueueRow>) {
            if (items == next) return
            items = next
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_music_queue, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val row = items[position]
            holder.root.isSelected = row.isPlayingNow
            holder.title.text = row.title
            holder.subtitle.text = row.subtitle
            holder.root.setOnClickListener { onQueueItemClick(row) }
        }

        override fun getItemCount(): Int = items.size

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val root: View = view.findViewById(R.id.queueItemRoot)
            val title: TextView = view.findViewById(R.id.tvQueueTitle)
            val subtitle: TextView = view.findViewById(R.id.tvQueueSubtitle)
        }
    }
}
