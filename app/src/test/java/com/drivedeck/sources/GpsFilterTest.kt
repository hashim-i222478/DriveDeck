package com.drivedeck.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsFilterTest {

    @Test
    fun rejectsFixesWithPoorAccuracy() {
        val filter = GpsFilter()
        assertNull(filter.process(RawGpsFix(33.7, 73.0, 25f, 15f, 90f, 1_000L)))
        assertNull(filter.process(RawGpsFix(33.7, 73.0, 0f, 15f, 90f, 2_000L)))

        val good = filter.process(RawGpsFix(33.7, 73.0, 8f, 15f, 90f, 3_000L))
        assertNotNull(good)
        assertEquals(54, good!!.displaySpeedKmh)
    }

    @Test
    fun clampsSubOneKmhSpeedsToZeroAndHoldsLastHeadingWhenStopped() {
        val filter = GpsFilter()

        // Moving NE (42 deg) at 54 km/h (15 m/s)
        val moving = filter.process(RawGpsFix(33.7000, 73.0500, 5f, 15f, 42f, 1_000L))!!
        assertEquals(54, moving.displaySpeedKmh)
        assertEquals(42, moving.bearingDeg)
        assertEquals("NE", moving.compassCardinal)
        assertTrue(moving.isMoving)

        // Stopped at red light: noisy 0.2 m/s (0.72 km/h) and wild 210 deg bearing
        val stopped = filter.process(RawGpsFix(33.7000, 73.0500, 6f, 0.2f, 210f, 2_000L))!!
        assertEquals(0, stopped.displaySpeedKmh)
        assertFalse(stopped.isMoving)
        // Heading stays frozen at NE 42 deg!
        assertEquals(42, stopped.bearingDeg)
        assertEquals("NE", stopped.compassCardinal)
    }

    @Test
    fun derivesSpeedFromDisplacementWhenDopplerSpeedMissing() {
        val filter = GpsFilter()
        filter.process(RawGpsFix(33.70000, 73.05000, 5f, null, null, 1_000L))
        // Move ~20 m north in 1 second => ~72 km/h
        val second = filter.process(RawGpsFix(33.70018, 73.05000, 5f, null, null, 2_000L))!!
        assertTrue("Expected ~72 km/h, got ${second.displaySpeedKmh}", second.displaySpeedKmh in 68..76)
        assertEquals("N", second.compassCardinal)
    }

    @Test
    fun fallsBackToDisplacementBearingWhenSensorReportsZeroPlaceholder() {
        val filter = GpsFilter()
        filter.process(RawGpsFix(33.68440, 73.04790, 5f, 15f, 0f, 1_000L))
        // Moving NE while sensor reports placeholder 0.0f bearing
        val second = filter.process(RawGpsFix(33.68453, 73.04804, 5f, 15f, 0f, 2_000L))!!
        assertEquals("NE", second.compassCardinal)
        assertTrue("Expected NE bearing ~42 deg, got ${second.bearingDeg}", second.bearingDeg in 35..50)
    }

    @Test
    fun showsZeroWhenCoordinatesAreNotMovingDespiteStaleSensorSpeed() {
        val filter = GpsFilter()
        filter.process(RawGpsFix(33.68440, 73.04790, 5f, 10.3f, 42f, 1_000L))
        // Identical coordinate 1 second later with stale 10.3 m/s (37 km/h) sensor speed
        val stationary = filter.process(RawGpsFix(33.68440, 73.04790, 5f, 10.3f, 42f, 2_000L))!!
        assertEquals(0, stationary.displaySpeedKmh)
        assertFalse(stationary.isMoving)
        assertEquals(42, stationary.bearingDeg)
    }
}
