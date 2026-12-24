package com.drivedeck.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripStatsTest {

    @Test
    fun stationaryDriftAddsZeroDistanceAndZeroMovingTime() {
        val stats = TripStats()
        // Simulate 5 stationary GPS jitter fixes (not moving)
        for (i in 0 until 5) {
            val lat = 33.70000 + (i % 2) * 0.00004 // ~4.4 m drift
            stats.onFix(
                FilteredFix(
                    latitude = lat,
                    longitude = 73.05000,
                    accuracyMeters = 6f,
                    speedKmh = 0.0,
                    displaySpeedKmh = 0,
                    bearingDeg = 0,
                    compassCardinal = "N",
                    isMoving = false,
                    elapsedRealtimeMs = 1_000L * (i + 1)
                )
            )
        }
        val snap = stats.snapshot()
        assertEquals(0.0, snap.distanceKm, 0.0001)
        assertEquals(0, snap.movingTimeMinutes)
        assertEquals(0, snap.averageSpeedKmh)
        assertNull(stats.toSavedRecord())
    }

    @Test
    fun averageSpeedUsesMovingTimeOnlyIgnoringRedLightStops() {
        val stats = TripStats()
        var tMs = 1_000L
        var lat = 33.70000

        // Drive 60 seconds north at ~72 km/h (~20 m per second => ~1.2 km)
        for (sec in 0..60) {
            stats.onFix(
                FilteredFix(
                    latitude = lat,
                    longitude = 73.05000,
                    accuracyMeters = 5f,
                    speedKmh = 72.0,
                    displaySpeedKmh = 72,
                    bearingDeg = 0,
                    compassCardinal = "N",
                    isMoving = true,
                    elapsedRealtimeMs = tMs
                )
            )
            lat += 0.00018 // ~20.0 m
            tMs += 1_000L
        }

        // Wait 5 minutes at a red light (stationary)
        for (sec in 0 until 300) {
            stats.onFix(
                FilteredFix(
                    latitude = lat,
                    longitude = 73.05000,
                    accuracyMeters = 5f,
                    speedKmh = 0.0,
                    displaySpeedKmh = 0,
                    bearingDeg = 0,
                    compassCardinal = "N",
                    isMoving = false,
                    elapsedRealtimeMs = tMs
                )
            )
            tMs += 1_000L
        }

        val snap = stats.snapshot()
        assertTrue("Expected ~1.2 km, got ${snap.distanceKm}", snap.distanceKm in 1.15..1.25)
        assertEquals(1, snap.movingTimeMinutes)
        assertTrue("Expected moving average ~72 km/h, got ${snap.averageSpeedKmh}", snap.averageSpeedKmh in 70..74)
        assertEquals(72, snap.maxSpeedKmh)

        val record = stats.toSavedRecord()
        assertNotNull(record)
        stats.reset()
        assertEquals(0.0, stats.snapshot().distanceKm, 0.0001)
        assertEquals(0, stats.snapshot().maxSpeedKmh)
    }
}
