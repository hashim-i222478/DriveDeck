package com.drivedeck.sources

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import com.drivedeck.service.MediaNotificationListener
import com.drivedeck.state.MediaSnapshot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure formatting and progress-interpolation helpers for [MediaSource] (JVM unit-testable).
 */
object MediaFormatter {

    fun formatSubtitle(artist: String?, album: String?): String {
        val cleanArtist = artist?.trim().orEmpty()
        val cleanAlbum = album?.trim().orEmpty()
        return when {
            cleanArtist.isNotEmpty() && cleanAlbum.isNotEmpty() -> "$cleanArtist · $cleanAlbum"
            cleanArtist.isNotEmpty() -> cleanArtist
            cleanAlbum.isNotEmpty() -> cleanAlbum
            else -> ""
        }
    }

    fun computePositionSeconds(
        basePositionMs: Long,
        lastUpdateRealtimeMs: Long,
        playbackSpeed: Float,
        isPlaying: Boolean,
        durationMs: Long,
        nowRealtimeMs: Long
    ): Int {
        if (basePositionMs < 0L) return 0
        val rawMs = if (isPlaying && lastUpdateRealtimeMs > 0L) {
            val elapsedMs = (nowRealtimeMs - lastUpdateRealtimeMs).coerceAtLeast(0L)
            val speed = if (playbackSpeed > 0f && playbackSpeed.isFinite()) playbackSpeed else 1f
            basePositionMs + (elapsedMs * speed).toLong()
        } else {
            basePositionMs
        }
        val clampedMs = if (durationMs > 0L) rawMs.coerceIn(0L, durationMs) else rawMs.coerceAtLeast(0L)
        return (clampedMs / 1_000L).toInt()
    }
}

/**
 * Observes the active Android media session via [MediaSessionManager] + [MediaNotificationListener]
 * and exposes live track metadata, downscaled album artwork, interpolated progress, and transport controls.
 */
class MediaSource(
    private val context: Context,
    private val onStateChanged: () -> Unit
) {
    private val mediaSessionManager =
        context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val listenerComponent =
        ComponentName(context, MediaNotificationListener::class.java)

    private var isRegistered = false
    private var activeController: MediaController? = null
    private var cachedArtwork: Bitmap? = null
    private var cachedArtworkKey: String? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        bindBestController(controllers.orEmpty())
    }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            updateCachedArtwork(metadata)
            onStateChanged()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            onStateChanged()
        }

        override fun onSessionDestroyed() {
            refreshSessions()
        }
    }

    fun start() {
        refreshSessions()
    }

    fun stop() {
        if (isRegistered) {
            runCatching { mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsListener) }
            isRegistered = false
        }
        detachActiveController()
    }

    fun hasNotificationAccess(): Boolean {
        val enabled = runCatching {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        }.getOrNull().orEmpty()
        return enabled.contains(context.packageName)
    }

    /** Re-checks permission and active sessions (safe to call on Activity resume). */
    fun refreshSessions() {
        if (!hasNotificationAccess()) {
            stop()
            onStateChanged()
            return
        }

        if (!isRegistered) {
            val ok = runCatching {
                mediaSessionManager.addOnActiveSessionsChangedListener(
                    sessionsListener,
                    listenerComponent
                )
                true
            }.getOrDefault(false)
            isRegistered = ok
        }

        val controllers = runCatching {
            mediaSessionManager.getActiveSessions(listenerComponent)
        }.getOrDefault(emptyList())

        bindBestController(controllers)
    }

    fun playPause() {
        val controller = activeController
        if (controller != null) {
            val state = controller.playbackState?.state
            if (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING) {
                controller.transportControls.pause()
            } else {
                controller.transportControls.play()
            }
            return
        }
        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    }

    fun skipNext() {
        val controller = activeController
        if (controller != null) {
            controller.transportControls.skipToNext()
        } else {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
        }
    }

    fun skipPrevious() {
        val controller = activeController
        if (controller != null) {
            controller.transportControls.skipToPrevious()
        } else {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }
    }

    fun snapshot(nowRealtimeMs: Long = SystemClock.elapsedRealtime()): MediaSnapshot {
        if (!hasNotificationAccess()) {
            return MediaSnapshot(
                title = "Enable Media Access",
                subtitle = "Tap here to allow Spotify & music controls",
                positionSec = 0,
                durationSec = 0,
                isPlaying = false,
                activePackageName = null,
                artwork = null,
                requiresNotificationAccess = true
            )
        }

        val controller = activeController ?: return MediaSnapshot(
            title = "Not playing",
            subtitle = "Start Spotify or any music app",
            positionSec = 0,
            durationSec = 0,
            isPlaying = false,
            activePackageName = null,
            artwork = null,
            requiresNotificationAccess = false
        )

        val meta = controller.metadata
        val playback = controller.playbackState

        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?.takeIf { it.isNotBlank() }
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.takeIf { it.isNotBlank() }
            ?: resolveAppName(controller.packageName)

        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        val album = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM)
        val subtitle = MediaFormatter.formatSubtitle(artist, album)
            .ifEmpty { resolveAppName(controller.packageName) }

        val durationMs = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L
        val stateCode = playback?.state ?: PlaybackState.STATE_NONE
        val isPlaying = stateCode == PlaybackState.STATE_PLAYING || stateCode == PlaybackState.STATE_BUFFERING

        val positionSec = if (playback != null) {
            MediaFormatter.computePositionSeconds(
                basePositionMs = playback.position,
                lastUpdateRealtimeMs = playback.lastPositionUpdateTime,
                playbackSpeed = playback.playbackSpeed,
                isPlaying = isPlaying,
                durationMs = durationMs,
                nowRealtimeMs = nowRealtimeMs
            )
        } else {
            0
        }

        return MediaSnapshot(
            title = title,
            subtitle = subtitle,
            positionSec = positionSec,
            durationSec = (durationMs / 1_000L).toInt(),
            isPlaying = isPlaying,
            activePackageName = controller.packageName,
            artwork = cachedArtwork,
            requiresNotificationAccess = false
        )
    }

    private fun bindBestController(controllers: List<MediaController>) {
        val chosen = pickPrimaryController(controllers)
        if (chosen?.sessionToken == activeController?.sessionToken) {
            updateCachedArtwork(chosen?.metadata)
            onStateChanged()
            return
        }

        detachActiveController()
        activeController = chosen
        chosen?.registerCallback(controllerCallback)
        updateCachedArtwork(chosen?.metadata)
        onStateChanged()
    }

    private fun detachActiveController() {
        activeController?.let {
            runCatching { it.unregisterCallback(controllerCallback) }
        }
        activeController = null
        cachedArtwork = null
        cachedArtworkKey = null
    }

    private fun pickPrimaryController(controllers: List<MediaController>): MediaController? {
        if (controllers.isEmpty()) return null
        return controllers.firstOrNull {
            val st = it.playbackState?.state
            st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING
        } ?: controllers.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PAUSED
        } ?: controllers.firstOrNull {
            it.metadata != null
        } ?: controllers.first()
    }

    private fun updateCachedArtwork(metadata: MediaMetadata?) {
        if (metadata == null) {
            cachedArtwork = null
            cachedArtworkKey = null
            return
        }
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
        val raw = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

        if (raw == null) {
            cachedArtwork = null
            cachedArtworkKey = null
            return
        }

        val key = "$title|$album|${raw.width}x${raw.height}|${raw.generationId}"
        if (key == cachedArtworkKey && cachedArtwork != null) return

        cachedArtwork = downscaleIfNeeded(raw, MAX_ARTWORK_PX)
        cachedArtworkKey = key
    }

    private fun downscaleIfNeeded(bitmap: Bitmap, maxEdgePx: Int): Bitmap {
        val largest = max(bitmap.width, bitmap.height)
        if (largest <= maxEdgePx || largest <= 0) return bitmap
        val scale = maxEdgePx.toFloat() / largest.toFloat()
        val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    private fun resolveAppName(packageName: String): String {
        return runCatching {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString()
        }.getOrDefault("Media")
    }

    private fun dispatchMediaKey(keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        runCatching {
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        }
    }

    companion object {
        private const val MAX_ARTWORK_PX = 320
    }
}
