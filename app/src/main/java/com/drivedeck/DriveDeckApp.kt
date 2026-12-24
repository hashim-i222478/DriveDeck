package com.drivedeck

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.drivedeck.storage.PrefsStore
import org.maplibre.android.MapLibre

/**
 * Lightweight application entry point.
 * Applies persisted Light/Dark theme before the first frame and initializes MapLibre Native
 * without telemetry or Play Services.
 */
class DriveDeckApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val isDark = PrefsStore(this).isDarkThemeEnabled()
        AppCompatDelegate.setDefaultNightMode(
            if (isDark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
        )
        MapLibre.getInstance(this)
    }
}
