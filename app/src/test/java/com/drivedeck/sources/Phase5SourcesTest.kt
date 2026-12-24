package com.drivedeck.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase5SourcesTest {

    @Test
    fun parsesOsmMaxSpeedVariants() {
        assertEquals(60, SpeedLimitRules.parseOsmMaxSpeed("60"))
        assertEquals(80, SpeedLimitRules.parseOsmMaxSpeed("80 km/h"))
        assertEquals(80, SpeedLimitRules.parseOsmMaxSpeed("50 mph"))
        assertEquals(50, SpeedLimitRules.parseOsmMaxSpeed("PK:urban"))
        assertEquals(120, SpeedLimitRules.parseOsmMaxSpeed("PK:motorway"))
        assertNull(SpeedLimitRules.parseOsmMaxSpeed("none"))
        assertNull(SpeedLimitRules.parseOsmMaxSpeed(""))
    }

    @Test
    fun appliesPakistanRoadTypeDefaultsAndFiltersFootways() {
        assertEquals(120, SpeedLimitRules.defaultLimitForHighway("motorway"))
        assertEquals(80, SpeedLimitRules.defaultLimitForHighway("trunk"))
        assertEquals(60, SpeedLimitRules.defaultLimitForHighway("primary"))
        assertEquals(50, SpeedLimitRules.defaultLimitForHighway("secondary"))
        assertEquals(40, SpeedLimitRules.defaultLimitForHighway("residential"))
        assertNull(SpeedLimitRules.defaultLimitForHighway("footway"))
        assertFalse(SpeedLimitRules.isDrivableHighway("cycleway"))
        assertTrue(SpeedLimitRules.isDrivableHighway("trunk"))
    }

    @Test
    fun mapsOpenMeteoWmoWeatherCodes() {
        assertEquals("Clear", WeatherCodeMapper.describe(0))
        assertEquals("Partly Cloudy", WeatherCodeMapper.describe(2))
        assertEquals("Fog", WeatherCodeMapper.describe(45))
        assertEquals("Rain", WeatherCodeMapper.describe(61))
        assertEquals("Thunderstorm", WeatherCodeMapper.describe(95))
    }
}
