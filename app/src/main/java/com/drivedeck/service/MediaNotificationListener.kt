package com.drivedeck.service

import android.app.Notification
import android.app.PendingIntent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Snapshot of an active media/Bluetooth notification (used as a fallback when a car panel's
 * factory BT Music app posts track info in a notification without registering a standard MediaSession).
 */
data class MediaNotificationSnapshot(
    val packageName: String,
    val title: String,
    val subtitle: String,
    val playPauseIntent: PendingIntent?,
    val nextIntent: PendingIntent?,
    val prevIntent: PendingIntent?,
    val updatedAtMs: Long
)

/**
 * Lightweight system listener required by [android.media.session.MediaSessionManager]
 * to observe active media sessions AND read transport/Bluetooth media notifications on
 * aftermarket Android car head units without root.
 */
class MediaNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        refreshActiveMediaNotifications()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refreshActiveMediaNotifications()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshActiveMediaNotifications()
    }

    private fun refreshActiveMediaNotifications() {
        val active = runCatching { activeNotifications?.toList().orEmpty() }.getOrDefault(emptyList())
        val parsed = ArrayList<MediaNotificationSnapshot>()

        for (sbn in active) {
            val notif = sbn.notification ?: continue
            if (!isLikelyMediaNotification(sbn.packageName, notif)) continue

            val extras = notif.extras
            val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
            val subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
            if (title.isEmpty() && text.isEmpty()) continue

            val actions = notif.actions.orEmpty()
            var playPause: PendingIntent? = null
            var next: PendingIntent? = null
            var prev: PendingIntent? = null

            for (act in actions) {
                val label = act.title?.toString()?.lowercase().orEmpty()
                val intent = act.actionIntent ?: continue
                when {
                    next == null && (label.contains("next") || label.contains("skip") || label.contains("forward")) ->
                        next = intent
                    prev == null && (label.contains("prev") || label.contains("back") || label.contains("rewind")) ->
                        prev = intent
                    playPause == null && (label.contains("play") || label.contains("pause") || label.contains("stop")) ->
                        playPause = intent
                }
            }

            // Standard 3-button transport notification fallback: [prev, play/pause, next]
            if (playPause == null && next == null && prev == null && actions.size >= 3) {
                prev = actions[0].actionIntent
                playPause = actions[1].actionIntent
                next = actions[2].actionIntent
            } else if (playPause == null && actions.size == 1) {
                playPause = actions[0].actionIntent
            }

            parsed.add(
                MediaNotificationSnapshot(
                    packageName = sbn.packageName,
                    title = title.ifEmpty { text },
                    subtitle = if (title.isNotEmpty()) text.ifEmpty { subText } else subText,
                    playPauseIntent = playPause,
                    nextIntent = next,
                    prevIntent = prev,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }

        latestMediaNotification = parsed.firstOrNull { isCarBtPackage(it.packageName) }
            ?: parsed.firstOrNull()
        activeMediaSummary = if (parsed.isEmpty()) {
            "None"
        } else {
            parsed.take(3).joinToString(" | ") { "${it.packageName}: ${it.title}" }
        }
        for (listener in listeners) {
            runCatching { listener() }
        }
    }

    private fun isLikelyMediaNotification(pkg: String, notif: Notification): Boolean {
        if (notif.category == Notification.CATEGORY_TRANSPORT) return true
        val extras = notif.extras
        if (extras != null && extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return true
        if (isCarBtPackage(pkg)) return true
        val lower = pkg.lowercase()
        return lower.contains("music") || lower.contains("media") || lower.contains("audio") ||
            lower.contains("radio") || lower.contains("spotify")
    }

    private fun isCarBtPackage(pkg: String): Boolean {
        val lower = pkg.lowercase()
        return lower.contains(".bt") || lower.contains("bluetooth") || lower.contains("btmusic") ||
            lower.contains("a2dp") || lower.contains("gocsdk")
    }

    companion object {
        @Volatile
        var latestMediaNotification: MediaNotificationSnapshot? = null
            private set

        @Volatile
        var activeMediaSummary: String = "None"
            private set

        private val listeners = CopyOnWriteArraySet<() -> Unit>()

        fun addChangeListener(listener: () -> Unit) {
            listeners.add(listener)
        }

        fun removeChangeListener(listener: () -> Unit) {
            listeners.remove(listener)
        }
    }
}
