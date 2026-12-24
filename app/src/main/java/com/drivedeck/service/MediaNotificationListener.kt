package com.drivedeck.service

import android.service.notification.NotificationListenerService

/**
 * Lightweight system listener required by [android.media.session.MediaSessionManager]
 * to observe active media sessions (Spotify, YouTube Music, local players) without root.
 * Does not inspect or store regular user notifications.
 */
class MediaNotificationListener : NotificationListenerService()
