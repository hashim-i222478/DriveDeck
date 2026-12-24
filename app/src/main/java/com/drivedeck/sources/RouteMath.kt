package com.drivedeck.sources

import com.drivedeck.util.GeoMath
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.hypot

data class RoutePoint(
    val latitude: Double,
    val longitude: Double
)

enum class ManeuverType {
    STRAIGHT,
    LEFT,
    RIGHT,
    SLIGHT_LEFT,
    SLIGHT_RIGHT,
    ROUNDABOUT,
    UTURN,
    ARRIVE
}

data class RouteStep(
    val instruction: String,
    val streetName: String,
    val distanceMeters: Double,
    val durationSec: Double,
    val maneuver: ManeuverType,
    val wayPointStart: Int,
    val wayPointEnd: Int
)

data class ActiveRoute(
    val destinationName: String,
    val destinationLat: Double,
    val destinationLon: Double,
    val points: List<RoutePoint>,
    val steps: List<RouteStep>,
    val totalDistanceMeters: Double,
    val totalDurationSec: Double,
    val attribution: String
)

data class PolylineMatch(
    val distanceMeters: Double,
    val closestIndex: Int,
    val segmentIndex: Int = 0,
    val projectedLat: Double = 0.0,
    val projectedLon: Double = 0.0
)

/**
 * Pure route geometry, off-route distance, maneuver countdown, and JSON parsers
 * for OpenRouteService (primary) and OSRM (keyless fallback).
 */
object RouteMath {

    private const val METERS_PER_DEG_LAT = 111_320.0

    /**
     * Computes perpendicular minimum distance (in meters) from (lat, lon) to a polyline
     * and returns the closest vertex index for step/ETA tracking.
     */
    fun matchToPolyline(
        lat: Double,
        lon: Double,
        points: List<RoutePoint>,
        startSegmentIndex: Int = 0
    ): PolylineMatch {
        if (points.isEmpty()) return PolylineMatch(Double.MAX_VALUE, 0)
        if (points.size == 1) {
            return PolylineMatch(
                distanceMeters = GeoMath.haversineMeters(lat, lon, points[0].latitude, points[0].longitude),
                closestIndex = 0,
                segmentIndex = 0,
                projectedLat = points[0].latitude,
                projectedLon = points[0].longitude
            )
        }

        val cosLat = cos(Math.toRadians(lat)).coerceAtLeast(0.01)
        val px = lon * METERS_PER_DEG_LAT * cosLat
        val py = lat * METERS_PER_DEG_LAT

        val fromSeg = startSegmentIndex.coerceIn(0, points.size - 2)
        var minDist = Double.MAX_VALUE
        var bestIdx = fromSeg
        var bestSeg = fromSeg
        var bestProjLat = points[fromSeg].latitude
        var bestProjLon = points[fromSeg].longitude

        for (i in fromSeg until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            val ax = a.longitude * METERS_PER_DEG_LAT * cosLat
            val ay = a.latitude * METERS_PER_DEG_LAT
            val bx = b.longitude * METERS_PER_DEG_LAT * cosLat
            val by = b.latitude * METERS_PER_DEG_LAT

            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val t = if (lenSq > 1e-6) {
                (((px - ax) * dx + (py - ay) * dy) / lenSq).coerceIn(0.0, 1.0)
            } else {
                0.0
            }

            val projX = ax + t * dx
            val projY = ay + t * dy
            val dist = hypot(px - projX, py - projY)
            if (dist < minDist) {
                minDist = dist
                bestSeg = i
                bestIdx = if (t >= 0.5) i + 1 else i
                bestProjLat = a.latitude + t * (b.latitude - a.latitude)
                bestProjLon = a.longitude + t * (b.longitude - a.longitude)
            }
        }
        return PolylineMatch(
            distanceMeters = minDist,
            closestIndex = bestIdx,
            segmentIndex = bestSeg,
            projectedLat = bestProjLat,
            projectedLon = bestProjLon
        )
    }

    /**
     * Returns only the remaining portion of the route starting from the car's projected position,
     * so passed segments cleanly disappear behind the navigation chevron.
     */
    fun sliceRemainingRoute(
        lat: Double,
        lon: Double,
        points: List<RoutePoint>,
        minSegmentIndex: Int = 0
    ): Pair<List<RoutePoint>, Int> {
        if (points.size < 2) return points to 0
        val match = matchToPolyline(lat, lon, points, startSegmentIndex = minSegmentIndex)
        val remainingCount = (points.size - (match.segmentIndex + 1)).coerceAtLeast(1)
        val sliced = ArrayList<RoutePoint>(remainingCount + 1)
        sliced.add(RoutePoint(match.projectedLat, match.projectedLon))
        for (i in (match.segmentIndex + 1) until points.size) {
            sliced.add(points[i])
        }
        return sliced to match.segmentIndex
    }

    /** Computes polyline distance in meters from (lat, lon) at [fromIndex] up to [toIndex]. */
    fun distanceAlongRouteMeters(
        lat: Double,
        lon: Double,
        fromIndex: Int,
        toIndex: Int,
        points: List<RoutePoint>
    ): Double {
        if (points.isEmpty()) return 0.0
        val startIdx = fromIndex.coerceIn(0, points.lastIndex)
        val endIdx = toIndex.coerceIn(startIdx, points.lastIndex)
        if (startIdx == endIdx) {
            return GeoMath.haversineMeters(lat, lon, points[endIdx].latitude, points[endIdx].longitude)
        }

        var sum = GeoMath.haversineMeters(lat, lon, points[startIdx].latitude, points[startIdx].longitude)
        for (i in startIdx until endIdx) {
            val a = points[i]
            val b = points[i + 1]
            sum += GeoMath.haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude)
        }
        return sum
    }

    /** Parses OpenRouteService `/v2/directions/driving-car/geojson` response. */
    fun parseOrsGeoJson(
        json: String,
        destinationName: String,
        destLat: Double,
        destLon: Double
    ): ActiveRoute? {
        val root = JSONObject(json)
        val features = root.optJSONArray("features") ?: return null
        if (features.length() == 0) return null
        val feature = features.optJSONObject(0) ?: return null

        val coords = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return null
        val points = ArrayList<RoutePoint>(coords.length())
        for (i in 0 until coords.length()) {
            val pair = coords.optJSONArray(i) ?: continue
            if (pair.length() < 2) continue
            val lon = pair.optDouble(0, Double.NaN)
            val lat = pair.optDouble(1, Double.NaN)
            if (lat.isFinite() && lon.isFinite()) {
                points.add(RoutePoint(lat, lon))
            }
        }
        if (points.size < 2) return null

        val props = feature.optJSONObject("properties") ?: return null
        val summary = props.optJSONObject("summary")
        val totalDistance = summary?.optDouble("distance", 0.0) ?: 0.0
        val totalDuration = summary?.optDouble("duration", 0.0) ?: 0.0

        val steps = ArrayList<RouteStep>()
        val segments = props.optJSONArray("segments")
        if (segments != null && segments.length() > 0) {
            val segSteps = segments.optJSONObject(0)?.optJSONArray("steps")
            if (segSteps != null) {
                for (i in 0 until segSteps.length()) {
                    val s = segSteps.optJSONObject(i) ?: continue
                    val wp = s.optJSONArray("way_points")
                    val wpStart = wp?.optInt(0, 0) ?: 0
                    val wpEnd = wp?.optInt(1, points.lastIndex) ?: points.lastIndex
                    steps.add(
                        RouteStep(
                            instruction = s.optString("instruction", "Continue"),
                            streetName = s.optString("name", "").takeIf { it != "-" }.orEmpty(),
                            distanceMeters = s.optDouble("distance", 0.0),
                            durationSec = s.optDouble("duration", 0.0),
                            maneuver = mapOrsType(s.optInt("type", 6)),
                            wayPointStart = wpStart.coerceIn(0, points.lastIndex),
                            wayPointEnd = wpEnd.coerceIn(0, points.lastIndex)
                        )
                    )
                }
            }
        }

        return ActiveRoute(
            destinationName = destinationName,
            destinationLat = destLat,
            destinationLon = destLon,
            points = points,
            steps = steps,
            totalDistanceMeters = totalDistance,
            totalDurationSec = totalDuration,
            attribution = "Routing by OpenRouteService"
        )
    }

    /** Parses OSRM `/route/v1/driving/...?overview=full&geometries=geojson&steps=true` fallback. */
    fun parseOsrmJson(
        json: String,
        destinationName: String,
        destLat: Double,
        destLon: Double
    ): ActiveRoute? {
        val root = JSONObject(json)
        val routes = root.optJSONArray("routes") ?: return null
        if (routes.length() == 0) return null
        val routeObj = routes.optJSONObject(0) ?: return null

        val coords = routeObj.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return null
        val points = ArrayList<RoutePoint>(coords.length())
        for (i in 0 until coords.length()) {
            val pair = coords.optJSONArray(i) ?: continue
            if (pair.length() < 2) continue
            val lon = pair.optDouble(0, Double.NaN)
            val lat = pair.optDouble(1, Double.NaN)
            if (lat.isFinite() && lon.isFinite()) {
                points.add(RoutePoint(lat, lon))
            }
        }
        if (points.size < 2) return null

        val totalDistance = routeObj.optDouble("distance", 0.0)
        val totalDuration = routeObj.optDouble("duration", 0.0)
        val steps = ArrayList<RouteStep>()

        val legs = routeObj.optJSONArray("legs")
        if (legs != null && legs.length() > 0) {
            val rawSteps = legs.optJSONObject(0)?.optJSONArray("steps")
            if (rawSteps != null) {
                for (i in 0 until rawSteps.length()) {
                    val s = rawSteps.optJSONObject(i) ?: continue
                    val man = s.optJSONObject("maneuver")
                    val type = man?.optString("type", "continue").orEmpty()
                    val modifier = man?.optString("modifier", "").orEmpty()
                    val locArr = man?.optJSONArray("location")
                    val mLon = locArr?.optDouble(0, Double.NaN) ?: Double.NaN
                    val mLat = locArr?.optDouble(1, Double.NaN) ?: Double.NaN
                    val wpIdx = if (mLat.isFinite() && mLon.isFinite()) {
                        matchToPolyline(mLat, mLon, points).closestIndex
                    } else {
                        0
                    }

                    val street = s.optString("name", "").trim()
                    val maneuverType = mapOsrmManeuver(type, modifier)
                    val instruction = buildOsrmInstruction(maneuverType, street, destinationName)

                    steps.add(
                        RouteStep(
                            instruction = instruction,
                            streetName = street,
                            distanceMeters = s.optDouble("distance", 0.0),
                            durationSec = s.optDouble("duration", 0.0),
                            maneuver = maneuverType,
                            wayPointStart = wpIdx,
                            wayPointEnd = points.lastIndex
                        )
                    )
                }
                // Link each step's wayPointEnd to the start of the next step
                for (i in 0 until steps.size - 1) {
                    val nextStart = steps[i + 1].wayPointStart
                    steps[i] = steps[i].copy(wayPointEnd = nextStart.coerceAtLeast(steps[i].wayPointStart))
                }
            }
        }

        return ActiveRoute(
            destinationName = destinationName,
            destinationLat = destLat,
            destinationLon = destLon,
            points = points,
            steps = steps,
            totalDistanceMeters = totalDistance,
            totalDurationSec = totalDuration,
            attribution = "Demo routing (add free ORS key in Settings)"
        )
    }

    private fun mapOrsType(code: Int): ManeuverType = when (code) {
        0, 2 -> ManeuverType.LEFT
        1, 3 -> ManeuverType.RIGHT
        4, 12 -> ManeuverType.SLIGHT_LEFT
        5, 13 -> ManeuverType.SLIGHT_RIGHT
        7, 8 -> ManeuverType.ROUNDABOUT
        9 -> ManeuverType.UTURN
        10 -> ManeuverType.ARRIVE
        else -> ManeuverType.STRAIGHT
    }

    private fun mapOsrmManeuver(type: String, modifier: String): ManeuverType = when {
        type == "arrive" -> ManeuverType.ARRIVE
        type == "roundabout" || type == "rotary" -> ManeuverType.ROUNDABOUT
        modifier == "uturn" -> ManeuverType.UTURN
        modifier == "left" || modifier == "sharp left" -> ManeuverType.LEFT
        modifier == "right" || modifier == "sharp right" -> ManeuverType.RIGHT
        modifier == "slight left" -> ManeuverType.SLIGHT_LEFT
        modifier == "slight right" -> ManeuverType.SLIGHT_RIGHT
        else -> ManeuverType.STRAIGHT
    }

    private fun buildOsrmInstruction(
        maneuver: ManeuverType,
        street: String,
        destinationName: String
    ): String {
        val onto = if (street.isNotEmpty()) " onto $street" else ""
        return when (maneuver) {
            ManeuverType.LEFT -> "Turn left$onto"
            ManeuverType.RIGHT -> "Turn right$onto"
            ManeuverType.SLIGHT_LEFT -> "Keep left$onto"
            ManeuverType.SLIGHT_RIGHT -> "Keep right$onto"
            ManeuverType.ROUNDABOUT -> "Take roundabout$onto"
            ManeuverType.UTURN -> "Make a U-turn$onto"
            ManeuverType.ARRIVE -> "Arrive at $destinationName"
            ManeuverType.STRAIGHT -> if (street.isNotEmpty()) "Continue on $street" else "Continue straight"
        }
    }
}
