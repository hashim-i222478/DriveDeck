package com.drivedeck.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteMathTest {

    private val straightRoute = listOf(
        RoutePoint(33.7000, 73.0500),
        RoutePoint(33.7050, 73.0500),
        RoutePoint(33.7100, 73.0500)
    )

    @Test
    fun onRouteMatchHasNearZeroOffRouteDistance() {
        val match = RouteMath.matchToPolyline(33.7025, 73.0500, straightRoute)
        assertTrue("Expected < 2 m off-route, got ${match.distanceMeters}", match.distanceMeters < 2.0)
    }

    @Test
    fun offRouteDeviationExceedsFiftyMeterThreshold() {
        // ~0.0008 deg east at lat 33.7 is ~74 m off the north-south route line
        val match = RouteMath.matchToPolyline(33.7025, 73.0508, straightRoute)
        assertTrue(
            "Expected > 50 m off-route, got ${match.distanceMeters}",
            match.distanceMeters > RouteSource.OFF_ROUTE_THRESHOLD_METERS
        )
    }

    @Test
    fun distanceAlongRouteSumsRemainingSegmentsAccurately() {
        val total = RouteMath.distanceAlongRouteMeters(
            lat = 33.7000,
            lon = 73.0500,
            fromIndex = 0,
            toIndex = straightRoute.lastIndex,
            points = straightRoute
        )
        // 0.01 deg latitude is ~1112 m
        assertTrue("Expected ~1112 m, got $total", total in 1100.0..1125.0)
        assertEquals(2, straightRoute.lastIndex)
    }

    @Test
    fun sliceRemainingRouteRemovesPassedSegmentsBehindCar() {
        val (sliced, segIdx) = RouteMath.sliceRemainingRoute(33.7075, 73.0500, straightRoute)
        assertEquals(1, segIdx)
        assertEquals(2, sliced.size)
        assertEquals(33.7075, sliced.first().latitude, 0.0001)
        assertEquals(33.7100, sliced.last().latitude, 0.0001)
    }
}
