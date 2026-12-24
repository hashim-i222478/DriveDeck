package com.drivedeck.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoMathTest {

    @Test
    fun haversineMatchesKnownOneDegreeLatitudeDistance() {
        val meters = GeoMath.haversineMeters(33.7000, 73.0600, 33.7090, 73.0600)
        // 0.009 degrees of latitude is ~1000.75 meters
        assertTrue("Expected ~1000 m, got $meters", meters in 995.0..1005.0)
    }

    @Test
    fun bearingAndCardinalsMatchCompassDirections() {
        assertEquals("N", GeoMath.bearingToCardinal(0.0))
        assertEquals("N", GeoMath.bearingToCardinal(355.0))
        assertEquals("NE", GeoMath.bearingToCardinal(42.0))
        assertEquals("E", GeoMath.bearingToCardinal(90.0))
        assertEquals("SE", GeoMath.bearingToCardinal(135.0))
        assertEquals("S", GeoMath.bearingToCardinal(180.0))
        assertEquals("SW", GeoMath.bearingToCardinal(225.0))
        assertEquals("W", GeoMath.bearingToCardinal(270.0))
        assertEquals("NW", GeoMath.bearingToCardinal(315.0))
    }

    @Test
    fun forwardBearingPointsNorthEast() {
        val bearing = GeoMath.bearingDegrees(33.6844, 73.0479, 33.6944, 73.0599)
        assertEquals("NE", GeoMath.bearingToCardinal(bearing))
    }
}
