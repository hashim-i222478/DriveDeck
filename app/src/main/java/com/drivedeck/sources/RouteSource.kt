package com.drivedeck.sources

import android.os.SystemClock
import com.drivedeck.BuildConfig
import com.drivedeck.state.RouteSnapshot
import com.drivedeck.storage.PrefsStore
import com.drivedeck.util.GeoMath
import com.drivedeck.util.HttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Owns active turn-by-turn routing via OpenRouteService (free 2,000 req/day tier)
 * with throttled rerouting (> 50 m off-route and >= 15 s cooldown) and keyless OSRM fallback.
 */
class RouteSource(
    private val prefsStore: PrefsStore,
    private val onStateChanged: () -> Unit,
    private val onStatusNotice: (String) -> Unit
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val isFetching = AtomicBoolean(false)
    private val etaFormat = SimpleDateFormat("h:mm a", Locale.ENGLISH)

    @Volatile
    private var activeRoute: ActiveRoute? = null

    @Volatile
    private var currentDestination: PlaceResult? = null

    @Volatile
    private var lastRerouteRealtimeMs: Long = 0L

    @Volatile
    private var lastSnapshot: RouteSnapshot = RouteSnapshot.inactive()

    fun startNavigation(originLat: Double, originLon: Double, destination: PlaceResult) {
        currentDestination = destination
        lastRerouteRealtimeMs = SystemClock.elapsedRealtime()
        lastSnapshot = RouteSnapshot(
            isActive = true,
            isRouting = true,
            destinationName = destination.name,
            nextTurnDistanceMeters = 0,
            nextTurnInstruction = "Calculating route…",
            maneuver = ManeuverType.STRAIGHT,
            remainingMinutes = 0,
            remainingDistanceKm = 0.0,
            arrivalTimeLabel = "--:--",
            routePoints = emptyList()
        )
        onStateChanged()
        fetchRouteAsync(originLat, originLon, destination, isReroute = false)
    }

    fun stopNavigation() {
        currentDestination = null
        activeRoute = null
        lastSnapshot = RouteSnapshot.inactive()
        onStateChanged()
    }

    fun onLocationFix(lat: Double, lon: Double, nowRealtimeMs: Long = SystemClock.elapsedRealtime()) {
        val route = activeRoute ?: return
        val dest = currentDestination ?: return

        // Arrival detection (< 35 m from destination)
        val distToDest = GeoMath.haversineMeters(lat, lon, route.destinationLat, route.destinationLon)
        if (distToDest <= ARRIVAL_RADIUS_METERS) {
            onStatusNotice("Arrived at ${route.destinationName}")
            stopNavigation()
            return
        }

        val match = RouteMath.matchToPolyline(lat, lon, route.points)

        // Throttled reroute guard: ONLY when > 50 m off-route AND >= 15 s since last request
        if (match.distanceMeters > OFF_ROUTE_THRESHOLD_METERS &&
            (nowRealtimeMs - lastRerouteRealtimeMs) >= REROUTE_COOLDOWN_MS &&
            !isFetching.get()
        ) {
            lastRerouteRealtimeMs = nowRealtimeMs
            onStatusNotice("Rerouting…")
            fetchRouteAsync(lat, lon, dest, isReroute = true)
            return
        }

        lastSnapshot = computeProgressSnapshot(route, lat, lon, match.closestIndex)
    }

    fun snapshot(): RouteSnapshot = lastSnapshot

    fun release() {
        executor.shutdownNow()
    }

    private fun fetchRouteAsync(
        originLat: Double,
        originLon: Double,
        destination: PlaceResult,
        isReroute: Boolean
    ) {
        if (!isFetching.compareAndSet(false, true)) return
        executor.execute {
            try {
                val orsKey = resolveOrsApiKey()
                val route = if (orsKey.isNotEmpty()) {
                    fetchFromOrs(originLat, originLon, destination, orsKey)
                } else {
                    if (!isReroute) {
                        onStatusNotice("Using demo router — add free ORS key in Settings")
                    }
                    fetchFromOsrmFallback(originLat, originLon, destination)
                }

                // Ignore stale result if navigation was cancelled while request was in flight
                if (currentDestination != destination) return@execute

                if (route != null) {
                    activeRoute = route
                    lastSnapshot = computeProgressSnapshot(route, originLat, originLon, closestIndex = 0)
                    onStateChanged()
                } else {
                    onStatusNotice("Could not calculate route. Check internet connection.")
                    if (!isReroute) {
                        stopNavigation()
                    }
                }
            } finally {
                isFetching.set(false)
            }
        }
    }

    private fun resolveOrsApiKey(): String {
        val stored = prefsStore.getOrsApiKey()
        if (stored.isNotEmpty()) return stored
        return BuildConfig.ORS_API_KEY.trim()
    }

    private fun fetchFromOrs(
        originLat: Double,
        originLon: Double,
        destination: PlaceResult,
        apiKey: String
    ): ActiveRoute? {
        val body = JSONObject().apply {
            put(
                "coordinates",
                JSONArray().apply {
                    put(JSONArray().put(originLon).put(originLat))
                    put(JSONArray().put(destination.longitude).put(destination.latitude))
                }
            )
            put("instructions", true)
            put("language", "en")
        }.toString()

        val result = runCatching {
            HttpClient.postJson(
                url = ORS_DIRECTIONS_URL,
                jsonBody = body,
                headers = mapOf("Authorization" to apiKey)
            )
        }.getOrNull() ?: return null

        if (!result.isSuccessful || result.body.isBlank()) return null
        return runCatching {
            RouteMath.parseOrsGeoJson(
                json = result.body,
                destinationName = destination.name,
                destLat = destination.latitude,
                destLon = destination.longitude
            )
        }.getOrNull()
    }

    private fun fetchFromOsrmFallback(
        originLat: Double,
        originLon: Double,
        destination: PlaceResult
    ): ActiveRoute? {
        val url = String.format(
            Locale.US,
            "https://router.project-osrm.org/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson&steps=true",
            originLon,
            originLat,
            destination.longitude,
            destination.latitude
        )
        val result = runCatching { HttpClient.get(url) }.getOrNull() ?: return null
        if (!result.isSuccessful || result.body.isBlank()) return null
        return runCatching {
            RouteMath.parseOsrmJson(
                json = result.body,
                destinationName = destination.name,
                destLat = destination.latitude,
                destLon = destination.longitude
            )
        }.getOrNull()
    }

    private fun computeProgressSnapshot(
        route: ActiveRoute,
        lat: Double,
        lon: Double,
        closestIndex: Int
    ): RouteSnapshot {
        val remainingMeters = RouteMath.distanceAlongRouteMeters(
            lat = lat,
            lon = lon,
            fromIndex = closestIndex,
            toIndex = route.points.lastIndex,
            points = route.points
        )

        // Pick the upcoming maneuver step ahead of the car's current polyline index
        val nextStep = findUpcomingStep(route.steps, closestIndex)
        val distToTurnMeters = if (nextStep != null) {
            RouteMath.distanceAlongRouteMeters(
                lat = lat,
                lon = lon,
                fromIndex = closestIndex,
                toIndex = nextStep.wayPointStart.coerceAtLeast(closestIndex),
                points = route.points
            ).roundToInt()
        } else {
            remainingMeters.roundToInt()
        }

        val remainingDurationSec = if (route.totalDistanceMeters > 1.0) {
            route.totalDurationSec * (remainingMeters / route.totalDistanceMeters).coerceIn(0.0, 1.0)
        } else {
            route.totalDurationSec
        }
        val remainingMinutes = ceil(remainingDurationSec / 60.0).toInt().coerceAtLeast(1)
        val arrivalMillis = System.currentTimeMillis() + (remainingDurationSec * 1000.0).toLong()
        val arrivalLabel = synchronized(etaFormat) { etaFormat.format(Date(arrivalMillis)) }

        return RouteSnapshot(
            isActive = true,
            isRouting = false,
            destinationName = route.destinationName,
            nextTurnDistanceMeters = distToTurnMeters,
            nextTurnInstruction = nextStep?.instruction ?: "Arrive at ${route.destinationName}",
            maneuver = nextStep?.maneuver ?: ManeuverType.ARRIVE,
            remainingMinutes = remainingMinutes,
            remainingDistanceKm = remainingMeters / 1000.0,
            arrivalTimeLabel = arrivalLabel,
            routePoints = route.points
        )
    }

    private fun findUpcomingStep(steps: List<RouteStep>, closestIndex: Int): RouteStep? {
        if (steps.isEmpty()) return null
        // Skip the initial "Depart" step once moving if a subsequent turn exists
        val upcoming = steps.firstOrNull { step ->
            step.wayPointStart > closestIndex
        }
        return upcoming ?: steps.last()
    }

    companion object {
        private const val ORS_DIRECTIONS_URL =
            "https://api.openrouteservice.org/v2/directions/driving-car/geojson"
        const val OFF_ROUTE_THRESHOLD_METERS = 50.0
        const val REROUTE_COOLDOWN_MS = 15_000L
        private const val ARRIVAL_RADIUS_METERS = 35.0
    }
}
