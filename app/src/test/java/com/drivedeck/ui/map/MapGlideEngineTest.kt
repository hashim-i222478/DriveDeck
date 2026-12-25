package com.drivedeck.ui.map

import com.drivedeck.util.GeoMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapGlideEngineTest {

    @Test
    fun snapsOnFirstFixThenGlidesLinearlyBetweenFixes() {
        val engine = MapGlideEngine()

        val firstAction = engine.onNewFix(33.68440, 73.04790, 0.0, 54, nowMs = 1_000L)
        assertEquals(MapGlideEngine.FixAction.SNAP, firstAction)
        assertEquals(33.68440, engine.currentLatitude()!!, 1e-6)

        // Move ~15 m north 1 s later
        val secondAction = engine.onNewFix(33.684535, 73.04790, 0.0, 54, nowMs = 2_000L)
        assertEquals(MapGlideEngine.FixAction.ANIMATE, secondAction)

        // Midway through the ~1080 ms glide window (at 540 ms)
        val mid = engine.sample(2_540L)
        assertFalse(mid.isFinished)
        assertEquals(33.6844675, mid.latitude, 1e-5)
        assertEquals(73.04790, mid.longitude, 1e-6)
    }

    @Test
    fun coastsSmoothlyWhenRealCarFixArrivesLateAndContinuesWithoutJumping() {
        val engine = MapGlideEngine()
        engine.onNewFix(33.68440, 73.04790, 0.0, 54, nowMs = 1_000L)
        engine.onNewFix(33.684535, 73.04790, 0.0, 54, nowMs = 2_000L)

        // End of primary glide (~3080 ms): still not finished because moving car coasts smoothly
        val atEnd = engine.sample(3_080L)
        assertFalse(atEnd.isFinished)
        assertEquals(33.684535, atEnd.latitude, 1e-5)

        // 400 ms late (no GPS fix yet at t=3480 ms): puck keeps moving gently north instead of freezing
        val coasting = engine.sample(3_480L)
        assertFalse(coasting.isFinished)
        assertTrue("Expected smooth coasting north of 33.684535, got ${coasting.latitude}", coasting.latitude > 33.68455)

        // Coasting distance is strictly capped even if GPS drops out completely (tunnel)
        val afterLongOutage = engine.sample(10_000L)
        assertTrue(afterLongOutage.isFinished)
        val coastDistM = GeoMath.haversineMeters(33.684535, 73.04790, afterLongOutage.latitude, afterLongOutage.longitude)
        assertTrue("Expected coast <= 30 m, got $coastDistM", coastDistM <= MapGlideEngine.MAX_COAST_METERS + 0.5)
    }

    @Test
    fun adaptsToSlowRealCarGpsCadenceWithoutStalling() {
        val engine = MapGlideEngine()
        // Simulate a real car head unit emitting fixes every 1800 ms
        engine.onNewFix(33.68440, 73.04790, 0.0, 50, nowMs = 0L)
        engine.onNewFix(33.68462, 73.04790, 0.0, 50, nowMs = 1_800L)
        engine.onNewFix(33.68484, 73.04790, 0.0, 50, nowMs = 3_600L)
        engine.onNewFix(33.68506, 73.04790, 0.0, 50, nowMs = 5_400L)

        // 1500 ms into the 4th interval, puck must still be smoothly gliding (not stalled at 1200 ms!)
        val s1 = engine.sample(6_600L)
        val s2 = engine.sample(6_900L)
        assertFalse(s1.isFinished)
        assertFalse(s2.isFinished)
        assertTrue("Expected continuous motion between 1200 ms and 1500 ms", s2.latitude > s1.latitude + 1e-5)
    }

    @Test
    fun settlesCleanlyWithoutOvershootWhenCarStops() {
        val engine = MapGlideEngine()
        engine.onNewFix(33.68440, 73.04790, 90.0, 30, nowMs = 1_000L)
        // Car stops at red light (speed = 0 km/h)
        engine.onNewFix(33.68440, 73.04791, 90.0, 0, nowMs = 2_000L)

        val settled = engine.sample(2_600L)
        assertTrue(settled.isFinished)
        assertEquals(33.68440, settled.latitude, 1e-6)
        assertEquals(73.04791, settled.longitude, 1e-6)
    }

    @Test
    fun interpolatesBearingAlongShortestArcAcrossNorth() {
        val engine = MapGlideEngine()
        engine.onNewFix(33.68440, 73.04790, 355.0, 40, nowMs = 1_000L)
        engine.onNewFix(33.68450, 73.04790, 5.0, 40, nowMs = 2_000L)

        // Halfway through 1080 ms glide: bearing should be ~0 deg (NOT ~180 deg!)
        val mid = engine.sample(2_540L)
        val distFromNorth = minOf(mid.bearingDeg, 360.0 - mid.bearingDeg)
        assertTrue("Expected bearing near 0 deg, got ${mid.bearingDeg}", distFromNorth < 2.0)
    }

    @Test
    fun snapsImmediatelyOnLargeJumpOver500Meters() {
        val engine = MapGlideEngine()
        engine.onNewFix(33.68440, 73.04790, 0.0, 50, nowMs = 1_000L)
        // Jump ~1.1 km north
        val action = engine.onNewFix(33.69440, 73.04790, 0.0, 50, nowMs = 2_000L)
        assertEquals(MapGlideEngine.FixAction.SNAP, action)
        assertEquals(33.69440, engine.currentLatitude()!!, 1e-6)
    }
}
