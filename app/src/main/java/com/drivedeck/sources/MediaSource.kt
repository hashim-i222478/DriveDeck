package com.drivedeck.sources

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import com.drivedeck.service.MediaNotificationListener
import com.drivedeck.service.MediaNotificationSnapshot
import com.drivedeck.state.MediaSnapshot
import com.drivedeck.state.QueueTrack
import com.drivedeck.util.AppLauncherHelper
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Parsed metadata from legacy Android / AVRCP / car head-unit Bluetooth Music broadcasts.
 */
data class BroadcastTrackState(
    val title: String,
    val artist: String,
    val album: String,
    val isPlaying: Boolean,
    val durationMs: Long,
    val positionMs: Long,
    val updatedAtRealtimeMs: Long
)

/**
 * Pure formatting, progress-interpolation, and broadcast-extra parsing helpers (JVM unit-testable).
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

    /**
     * Parses track metadata and play state from vendor / legacy broadcast extra maps.
     * Supports standard `com.android.music.*`, AOSP AVRCP, and FYT/TS/TW/XYAuto car BT extras.
     */
    fun parseBroadcastExtras(
        action: String,
        extras: Map<String, Any?>,
        previous: BroadcastTrackState?,
        nowRealtimeMs: Long
    ): BroadcastTrackState? {
        fun firstString(vararg keys: String): String? {
            for (k in keys) {
                val v = extras[k]?.toString()?.trim()
                if (!v.isNullOrEmpty() && !v.equals("null", ignoreCase = true)) {
                    return v
                }
            }
            return null
        }

        fun firstLong(vararg keys: String): Long? {
            for (k in keys) {
                when (val v = extras[k]) {
                    is Number -> return v.toLong()
                    is String -> v.trim().toLongOrNull()?.let { return it }
                }
            }
            return null
        }

        fun resolvePlaying(): Boolean? {
            if (action.endsWith("playbackcomplete", ignoreCase = true)) return false
            for (k in listOf("playing", "isPlaying", "is_playing", "playstate", "play_state")) {
                when (val v = extras[k]) {
                    is Boolean -> return v
                    is Number -> return v.toInt() == 1 || v.toInt() == PlaybackState.STATE_PLAYING
                    is String -> {
                        val lower = v.trim().lowercase()
                        if (lower == "true" || lower == "1" || lower == "playing" || lower == "play") return true
                        if (lower == "false" || lower == "0" || lower == "paused" || lower == "pause" || lower == "stopped") return false
                    }
                }
            }
            for (k in listOf("state", "status", "android.bluetooth.profile.extra.STATE")) {
                when (val v = extras[k]) {
                    is Number -> {
                        val code = v.toInt()
                        if (code == PlaybackState.STATE_PLAYING || code == 10) return true // 10 = A2dpSink STATE_PLAYING
                        if (code == PlaybackState.STATE_PAUSED || code == PlaybackState.STATE_STOPPED || code == 11) return false
                    }
                    is String -> {
                        val lower = v.trim().lowercase()
                        if (lower.contains("play")) return true
                        if (lower.contains("pause") || lower.contains("stop")) return false
                    }
                }
            }
            return null
        }

        val title = firstString(
            "track", "title", "song", "music_name", "musicName", "name",
            "id3_title", "bt_title", "media_title", "TRACK"
        ) ?: previous?.title

        if (title.isNullOrBlank()) return null

        val artist = firstString(
            "artist", "singer", "artist_name", "artistName", "id3_artist", "bt_artist", "ARTIST"
        ) ?: if (title == previous?.title) previous.artist else ""

        val album = firstString(
            "album", "album_name", "albumName", "id3_album", "bt_album", "ALBUM"
        ) ?: if (title == previous?.title) previous.album else ""

        val playing = resolvePlaying() ?: previous?.isPlaying ?: true
        val rawDuration = firstLong("duration", "total_time", "totalTime", "length")
            ?: if (title == previous?.title) previous.durationMs else 0L
        val rawPosition = firstLong("position", "cur_time", "curTime", "elapsed")
            ?: if (title == previous?.title) previous.positionMs else 0L

        // Normalize seconds vs milliseconds if a vendor broadcasts seconds (e.g. 220 instead of 220000)
        val durationMs = if (rawDuration in 1L..999L) rawDuration * 1_000L else rawDuration.coerceAtLeast(0L)
        val positionMs = if (rawPosition in 1L..999L && rawDuration in 1L..999L) {
            rawPosition * 1_000L
        } else {
            rawPosition.coerceAtLeast(0L)
        }

        return BroadcastTrackState(
            title = title,
            artist = artist,
            album = album,
            isPlaying = playing,
            durationMs = durationMs,
            positionMs = positionMs,
            updatedAtRealtimeMs = nowRealtimeMs
        )
    }
}

/**
 * 3-tier media source designed for aftermarket Android car panels:
 * 1. Standard Android [MediaSessionManager] (Spotify, YouTube, YouTube Music, local players)
 * 2. BroadcastReceiver fallback for legacy Android, AOSP AVRCP Sink, and car head-unit BT Music apps
 * 3. Active audio stream fallback ([AudioManager.isMusicActive]) + hardware media key dispatch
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
    private var isBroadcastRegistered = false
    private var activeController: MediaController? = null
    private var cachedArtwork: Bitmap? = null
    private var cachedArtworkKey: String? = null
    private var cachedQueue: List<QueueTrack> = emptyList()
    private var shuffleVisualState: Boolean = false
    private var repeatVisualState: Boolean = false

    @Volatile
    private var broadcastTrack: BroadcastTrackState? = null

    private val notifChangeListener: () -> Unit = { onStateChanged() }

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

        override fun onQueueChanged(queue: MutableList<MediaSession.QueueItem>?) {
            updateCachedQueue(queue)
            onStateChanged()
        }

        override fun onSessionDestroyed() {
            refreshSessions()
        }
    }

    private val mediaBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            handleMediaBroadcast(action, intent)
        }
    }

    fun start() {
        registerBroadcastReceiver()
        MediaNotificationListener.addChangeListener(notifChangeListener)
        refreshSessions()
    }

    fun stop() {
        MediaNotificationListener.removeChangeListener(notifChangeListener)
        if (isRegistered) {
            runCatching { mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsListener) }
            isRegistered = false
        }
        if (isBroadcastRegistered) {
            runCatching { context.unregisterReceiver(mediaBroadcastReceiver) }
            isBroadcastRegistered = false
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
        registerBroadcastReceiver()
        if (!hasNotificationAccess()) {
            if (isRegistered) {
                runCatching { mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsListener) }
                isRegistered = false
            }
            detachActiveController()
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
        if (controller != null && hasRealMetadata(controller) && !shouldPreferBroadcast()) {
            val state = controller.playbackState?.state
            if (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING) {
                controller.transportControls.pause()
            } else {
                controller.transportControls.play()
            }
            return
        }

        // If a blank/stub BT MediaSession exists, still try its transportControls first
        if (controller != null) {
            runCatching {
                val state = controller.playbackState?.state
                if (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING) {
                    controller.transportControls.pause()
                } else {
                    controller.transportControls.play()
                }
            }
        }

        // Try active media notification PendingIntent (native panel BT notification action)
        val notifSent = runCatching {
            MediaNotificationListener.latestMediaNotification?.playPauseIntent?.send()
            MediaNotificationListener.latestMediaNotification?.playPauseIntent != null
        }.getOrDefault(false)

        if (!notifSent) {
            dispatchCarMediaCommand(
                keyCode = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                legacyCommand = "togglepause"
            )
        }

        broadcastTrack?.let { current ->
            val nowMs = SystemClock.elapsedRealtime()
            val currentPosMs = MediaFormatter.computePositionSeconds(
                basePositionMs = current.positionMs,
                lastUpdateRealtimeMs = current.updatedAtRealtimeMs,
                playbackSpeed = 1f,
                isPlaying = current.isPlaying,
                durationMs = current.durationMs,
                nowRealtimeMs = nowMs
            ) * 1_000L
            broadcastTrack = current.copy(
                positionMs = currentPosMs,
                isPlaying = !current.isPlaying,
                updatedAtRealtimeMs = nowMs
            )
            onStateChanged()
        }
    }

    fun skipNext() {
        val controller = activeController
        if (controller != null && hasRealMetadata(controller) && !shouldPreferBroadcast()) {
            controller.transportControls.skipToNext()
            return
        }
        if (controller != null) {
            runCatching { controller.transportControls.skipToNext() }
        }
        val notifSent = runCatching {
            MediaNotificationListener.latestMediaNotification?.nextIntent?.send()
            MediaNotificationListener.latestMediaNotification?.nextIntent != null
        }.getOrDefault(false)
        if (!notifSent) {
            dispatchCarMediaCommand(
                keyCode = KeyEvent.KEYCODE_MEDIA_NEXT,
                legacyCommand = "next"
            )
        }
    }

    fun skipPrevious() {
        val controller = activeController
        if (controller != null && hasRealMetadata(controller) && !shouldPreferBroadcast()) {
            controller.transportControls.skipToPrevious()
            return
        }
        if (controller != null) {
            runCatching { controller.transportControls.skipToPrevious() }
        }
        val notifSent = runCatching {
            MediaNotificationListener.latestMediaNotification?.prevIntent?.send()
            MediaNotificationListener.latestMediaNotification?.prevIntent != null
        }.getOrDefault(false)
        if (!notifSent) {
            dispatchCarMediaCommand(
                keyCode = KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                legacyCommand = "previous"
            )
        }
    }

    fun seekToSeconds(positionSec: Int) {
        val controller = activeController ?: return
        runCatching {
            controller.transportControls.seekTo(positionSec.coerceAtLeast(0) * 1_000L)
        }
    }

    fun skipToQueueItem(queueId: Long) {
        val controller = activeController ?: return
        runCatching {
            controller.transportControls.skipToQueueItem(queueId)
        }
    }

    fun toggleShuffle(): Boolean {
        val handled = triggerMatchingCustomAction("shuffle")
        if (handled) {
            shuffleVisualState = !shuffleVisualState
            onStateChanged()
        }
        return handled
    }

    fun toggleRepeat(): Boolean {
        val handled = triggerMatchingCustomAction("repeat")
        if (handled) {
            repeatVisualState = !repeatVisualState
            onStateChanged()
        }
        return handled
    }

    private fun triggerMatchingCustomAction(keyword: String): Boolean {
        val controller = activeController ?: return false
        val actions = controller.playbackState?.customActions.orEmpty()
        val match = actions.firstOrNull { action ->
            action.action.contains(keyword, ignoreCase = true) ||
                action.name.toString().contains(keyword, ignoreCase = true)
        } ?: return false
        return runCatching {
            controller.transportControls.sendCustomAction(match, match.extras)
            true
        }.getOrDefault(false)
    }

    fun snapshot(nowRealtimeMs: Long = SystemClock.elapsedRealtime()): MediaSnapshot {
        val controller = activeController
        val sessionPlaying = isControllerPlaying(controller)
        val sessionHasMeta = hasRealMetadata(controller)
        val bTrack = broadcastTrack
        val notifTrack = MediaNotificationListener.latestMediaNotification
        val musicStreamActive = runCatching { audioManager.isMusicActive }.getOrDefault(false)

        // Tier 1: Active MediaSession with real track metadata playing (Spotify, YouTube, YT Music, VLC)
        if (controller != null && sessionPlaying && sessionHasMeta) {
            return buildControllerSnapshot(controller, nowRealtimeMs)
        }

        // Tier 2A: Car Head-Unit / Legacy Bluetooth Music broadcast actively playing
        if (bTrack != null && bTrack.isPlaying) {
            return buildBroadcastSnapshot(bTrack, nowRealtimeMs)
        }

        // Tier 2B: Active media/BT notification with real track info (when BT app skips MediaSession metadata)
        if (notifTrack != null && notifTrack.title.isNotBlank() &&
            (!sessionHasMeta || musicStreamActive)
        ) {
            return buildNotificationSnapshot(notifTrack, musicStreamActive || sessionPlaying)
        }

        // Tier 1 (playing without metadata, or paused): MediaSession fallback
        if (controller != null) {
            return buildControllerSnapshot(controller, nowRealtimeMs)
        }

        // Tier 2 (paused): Last received Bluetooth/legacy broadcast track
        if (bTrack != null) {
            return buildBroadcastSnapshot(bTrack, nowRealtimeMs)
        }

        // Tier 3: Audio stream active (e.g. proprietary panel BT Music / Radio app with no MediaSession)
        if (musicStreamActive) {
            return MediaSnapshot(
                title = "Bluetooth / Car Audio",
                subtitle = "Playing via panel · Tap to open player",
                positionSec = 0,
                durationSec = 0,
                isPlaying = true,
                activePackageName = null,
                artwork = null,
                requiresNotificationAccess = false
            )
        }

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

        return MediaSnapshot(
            title = "Not playing",
            subtitle = "Start Spotify, BT Music, or any player",
            positionSec = 0,
            durationSec = 0,
            isPlaying = false,
            activePackageName = null,
            artwork = null,
            requiresNotificationAccess = false
        )
    }

    private fun shouldPreferBroadcast(): Boolean {
        val bTrack = broadcastTrack ?: return false
        return bTrack.isPlaying && !isControllerPlaying(activeController)
    }

    private fun isControllerPlaying(controller: MediaController?): Boolean {
        val st = controller?.playbackState?.state ?: return false
        return st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING
    }

    private fun hasRealMetadata(controller: MediaController?): Boolean {
        val meta = controller?.metadata ?: return false
        val t = meta.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        return !t.isNullOrBlank() && !t.equals("bluetooth", ignoreCase = true)
    }

    private fun buildNotificationSnapshot(
        notif: MediaNotificationSnapshot,
        isPlaying: Boolean
    ): MediaSnapshot {
        return MediaSnapshot(
            title = notif.title,
            subtitle = notif.subtitle.ifEmpty { resolveAppName(notif.packageName) },
            positionSec = 0,
            durationSec = 0,
            isPlaying = isPlaying,
            activePackageName = notif.packageName,
            artwork = null,
            requiresNotificationAccess = false
        )
    }

    private fun buildControllerSnapshot(
        controller: MediaController,
        nowRealtimeMs: Long
    ): MediaSnapshot {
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
            requiresNotificationAccess = false,
            queue = cachedQueue,
            shuffleEnabled = shuffleVisualState,
            repeatEnabled = repeatVisualState
        )
    }

    private fun buildBroadcastSnapshot(
        track: BroadcastTrackState,
        nowRealtimeMs: Long
    ): MediaSnapshot {
        val subtitle = MediaFormatter.formatSubtitle(track.artist, track.album)
            .ifEmpty { "Bluetooth Audio" }
        val positionSec = MediaFormatter.computePositionSeconds(
            basePositionMs = track.positionMs,
            lastUpdateRealtimeMs = track.updatedAtRealtimeMs,
            playbackSpeed = 1f,
            isPlaying = track.isPlaying,
            durationMs = track.durationMs,
            nowRealtimeMs = nowRealtimeMs
        )
        return MediaSnapshot(
            title = track.title,
            subtitle = subtitle,
            positionSec = positionSec,
            durationSec = (track.durationMs / 1_000L).toInt(),
            isPlaying = track.isPlaying,
            activePackageName = null,
            artwork = null,
            requiresNotificationAccess = false
        )
    }

    private fun registerBroadcastReceiver() {
        if (isBroadcastRegistered) return
        val filter = IntentFilter().apply {
            for (action in CAR_MEDIA_BROADCAST_ACTIONS) {
                addAction(action)
            }
        }
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(mediaBroadcastReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(mediaBroadcastReceiver, filter)
            }
            true
        }.getOrDefault(false)
        isBroadcastRegistered = ok
    }

    private fun handleMediaBroadcast(action: String, intent: Intent) {
        val extrasMap = HashMap<String, Any?>()
        val bundle = intent.extras
        if (bundle != null) {
            for (key in bundle.keySet()) {
                @Suppress("DEPRECATION")
                val value = runCatching { bundle.get(key) }.getOrNull()
                if (value is MediaMetadata) {
                    extrasMap["title"] = value.getString(MediaMetadata.METADATA_KEY_TITLE)
                        ?: value.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                    extrasMap["artist"] = value.getString(MediaMetadata.METADATA_KEY_ARTIST)
                        ?: value.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                    extrasMap["album"] = value.getString(MediaMetadata.METADATA_KEY_ALBUM)
                    extrasMap["duration"] = value.getLong(MediaMetadata.METADATA_KEY_DURATION)
                } else if (value is PlaybackState) {
                    extrasMap["state"] = value.state
                    extrasMap["position"] = value.position
                } else {
                    extrasMap[key] = value
                }
            }
        }

        val parsed = MediaFormatter.parseBroadcastExtras(
            action = action,
            extras = extrasMap,
            previous = broadcastTrack,
            nowRealtimeMs = SystemClock.elapsedRealtime()
        )
        lastBroadcastAction = "$action (${extrasMap.keys.take(4).joinToString(",")})"
        if (parsed != null) {
            broadcastTrack = parsed
            onStateChanged()
        }
    }

    private fun bindBestController(controllers: List<MediaController>) {
        val chosen = pickPrimaryController(controllers)
        if (chosen?.sessionToken == activeController?.sessionToken) {
            updateCachedArtwork(chosen?.metadata)
            updateCachedQueue(chosen?.queue)
            onStateChanged()
            return
        }

        detachActiveController()
        activeController = chosen
        chosen?.registerCallback(controllerCallback)
        updateCachedArtwork(chosen?.metadata)
        updateCachedQueue(chosen?.queue)
        onStateChanged()
    }

    private fun detachActiveController() {
        activeController?.let {
            runCatching { it.unregisterCallback(controllerCallback) }
        }
        activeController = null
        cachedArtwork = null
        cachedArtworkKey = null
        cachedQueue = emptyList()
        shuffleVisualState = false
        repeatVisualState = false
    }

    private fun updateCachedQueue(rawQueue: List<MediaSession.QueueItem>?) {
        if (rawQueue.isNullOrEmpty()) {
            cachedQueue = emptyList()
            return
        }
        val parsed = ArrayList<QueueTrack>(rawQueue.size.coerceAtMost(MAX_QUEUE_ITEMS))
        for (item in rawQueue) {
            if (parsed.size >= MAX_QUEUE_ITEMS) break
            val desc = item.description ?: continue
            val t = desc.title?.toString()?.trim().orEmpty()
            if (t.isEmpty()) continue
            val sub = desc.subtitle?.toString()?.trim().orEmpty()
            parsed.add(QueueTrack(queueId = item.queueId, title = t, subtitle = sub))
        }
        cachedQueue = parsed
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

    private fun dispatchCarMediaCommand(keyCode: Int, legacyCommand: String) {
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
        val up = KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0)

        // 1. Standard AudioManager hardware media key dispatch
        runCatching {
            audioManager.dispatchMediaKeyEvent(down)
            audioManager.dispatchMediaKeyEvent(up)
        }

        // 2. Legacy Android music service command broadcast (supported by many car BT apps)
        runCatching {
            val cmd = Intent("com.android.music.musicservicecommand").apply {
                putExtra("command", legacyCommand)
            }
            context.sendBroadcast(cmd)
        }

        // 3. Targeted ACTION_MEDIA_BUTTON directly to the panel's installed BT Music package
        val btPkg = runCatching { AppLauncherHelper.findCarBluetoothMusicPackage(context) }.getOrNull()
        if (!btPkg.isNullOrBlank()) {
            runCatching {
                context.sendBroadcast(
                    Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                        setPackage(btPkg)
                        putExtra(Intent.EXTRA_KEY_EVENT, down)
                    }
                )
                context.sendBroadcast(
                    Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                        setPackage(btPkg)
                        putExtra(Intent.EXTRA_KEY_EVENT, up)
                    }
                )
            }
        }
    }

    companion object {
        private const val MAX_ARTWORK_PX = 320
        private const val MAX_QUEUE_ITEMS = 12

        @Volatile
        var lastBroadcastAction: String = "None"
            private set

        private val CAR_MEDIA_BROADCAST_ACTIONS = listOf(
            // Standard Android legacy media player broadcasts
            "com.android.music.metachanged",
            "com.android.music.playstatechanged",
            "com.android.music.playbackcomplete",
            "com.android.music.queuechanged",
            "com.android.music.updateprogress",
            // AOSP Android Automotive / AVRCP Controller & A2DP Sink
            "android.bluetooth.avrcp-controller.profile.action.TRACK_EVENT",
            "android.bluetooth.a2dp-sink.profile.action.PLAYING_STATE_CHANGED",
            "com.android.bluetooth.avrcp.METACHANGED",
            "com.android.bluetooth.avrcp.PLAYSTATECHANGED",
            // Common aftermarket Android car panel Bluetooth Music apps (FYT/SYU, TS, TW, XYAuto, QF, NWD, Jancar, Goodocom, HCT)
            "com.syu.bt.ACTION_BT_MUSIC_INFO",
            "com.syu.music.metachanged",
            "com.tw.bt.ACTION_BT_MUSIC_INFO",
            "com.tw.bt.music",
            "com.ts.bt.ACTION_BT_MUSIC_INFO",
            "com.ts.bt.music",
            "com.xyauto.bt.ACTION_BT_MUSIC_INFO",
            "com.xyauto.bt.music",
            "com.qf.bt.music",
            "com.forfan.bt.music",
            "com.forfan.carassist.bt.music",
            "com.car.bt.music",
            "com.jancar.bt.music",
            "com.jancar.bt.ACTION_BT_MUSIC_INFO",
            "com.goodocom.gocsdk.ACTION_BT_MUSIC_INFO",
            "com.goodocom.gocsdk.music",
            "com.hct.bt.music",
            "com.microntek.music.report",
            "com.szchoiceway.bt.music",
            "com.incall.apps.btmusic.metachanged",
            "com.nwd.action.ACTION_BT_MUSIC_INFO",
            "com.autochips.bluetooth.BtMusicActivity.PLAY_STATE"
        )
    }
}
