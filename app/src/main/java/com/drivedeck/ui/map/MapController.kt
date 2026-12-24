package com.drivedeck.ui.map

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.os.SystemClock
import android.view.animation.LinearInterpolator
import com.drivedeck.sources.RouteMath
import com.drivedeck.sources.RoutePoint
import com.drivedeck.state.LocationSnapshot
import com.drivedeck.state.RouteSnapshot
import com.drivedeck.storage.PrefsStore
import com.drivedeck.util.GeoMath
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * Owns MapLibre Native Android lifecycle, online OpenFreeMap / offline PMTiles style loading,
 * continuous linear 60 FPS puck + camera interpolation (Google Maps style), and zoom/recenter controls.
 */
class MapController(
    private val context: Context,
    private val mapView: MapView,
    private val prefsStore: PrefsStore,
    private val onFollowStateChanged: (Boolean) -> Unit
) {
    private var mapLibreMap: MapLibreMap? = null
    private var routeSource: GeoJsonSource? = null
    private var destinationSource: GeoJsonSource? = null
    private var carPuckSource: GeoJsonSource? = null
    private var carPuckLayer: SymbolLayer? = null

    private var lastRoutePoints: List<RoutePoint> = emptyList()
    private var routeTrimSegmentIndex: Int = 0

    private var isFollowingCar: Boolean = true
    private var isRecentering: Boolean = false
    private var preferredZoom: Double = DEFAULT_FOLLOW_ZOOM
    private var isUsingOfflineMap: Boolean = false

    // Latest raw target received from GPS
    private var targetLat: Double? = null
    private var targetLon: Double? = null
    private var targetBearing: Double = 0.0
    private var lastUpdateRealtimeMs: Long = 0L

    // Currently rendered (interpolated) puck & camera state
    private var currentLat: Double? = null
    private var currentLon: Double? = null
    private var currentBearing: Double = 0.0

    private var glideAnimator: ValueAnimator? = null
    private val linearInterpolator = LinearInterpolator()

    fun onCreate(savedInstanceState: Bundle?) {
        mapView.onCreate(savedInstanceState)
        mapView.getMapAsync { map ->
            mapLibreMap = map
            configureMapUi(map)
            loadConfiguredStyle(map)
        }
    }

    fun onStart() = mapView.onStart()
    fun onResume() = mapView.onResume()

    fun onPause() {
        cancelGlideAnimation()
        mapView.onPause()
    }

    fun onStop() {
        cancelGlideAnimation()
        mapView.onStop()
    }

    fun onSaveInstanceState(outState: Bundle) = mapView.onSaveInstanceState(outState)
    fun onLowMemory() = mapView.onLowMemory()

    fun onDestroy() {
        cancelGlideAnimation()
        mapView.onDestroy()
    }

    fun isUsingOfflineStyle(): Boolean = isUsingOfflineMap

    fun reloadStyle() {
        val map = mapLibreMap ?: return
        loadConfiguredStyle(map)
    }

    fun updateRoute(route: RouteSnapshot) {
        val points = if (route.isActive) route.routePoints else emptyList()
        if (points === lastRoutePoints) return
        if (points.size == lastRoutePoints.size &&
            points.firstOrNull() == lastRoutePoints.firstOrNull() &&
            points.lastOrNull() == lastRoutePoints.lastOrNull()
        ) {
            return
        }
        lastRoutePoints = points
        routeTrimSegmentIndex = 0
        renderRouteOnMap(points)
    }

    fun updateLocation(location: LocationSnapshot) {
        val nextLat = location.latitude ?: return
        val nextLon = location.longitude ?: return
        val nextBearing = GeoMath.normalizeDegrees(location.bearingDeg.toDouble())

        val sameTarget = targetLat == nextLat &&
            targetLon == nextLon &&
            targetBearing == nextBearing
        if (sameTarget) return

        val nowMs = SystemClock.elapsedRealtime()
        val measuredIntervalMs = if (lastUpdateRealtimeMs > 0L) {
            (nowMs - lastUpdateRealtimeMs).coerceIn(MIN_GLIDE_MS, MAX_GLIDE_MS)
        } else {
            DEFAULT_GLIDE_MS
        }
        lastUpdateRealtimeMs = nowMs

        targetLat = nextLat
        targetLon = nextLon
        targetBearing = nextBearing

        val startLat = currentLat
        val startLon = currentLon

        // Snap immediately on first fix or after a large jump (> 500 m)
        if (startLat == null || startLon == null ||
            GeoMath.haversineMeters(startLat, startLon, nextLat, nextLon) > MAX_GLIDE_JUMP_METERS
        ) {
            cancelGlideAnimation()
            applyFrame(nextLat, nextLon, nextBearing)
            return
        }

        startContinuousGlide(
            startLat = startLat,
            startLon = startLon,
            startBearing = currentBearing,
            endLat = nextLat,
            endLon = nextLon,
            endBearing = nextBearing,
            durationMs = measuredIntervalMs
        )
    }

    fun zoomIn() {
        val map = mapLibreMap ?: return
        val targetZoom = (map.cameraPosition.zoom + 1.0).coerceAtMost(MAX_ZOOM)
        preferredZoom = targetZoom
        map.animateCamera(CameraUpdateFactory.zoomTo(targetZoom), CONTROL_ANIMATION_MS)
    }

    fun zoomOut() {
        val map = mapLibreMap ?: return
        val targetZoom = (map.cameraPosition.zoom - 1.0).coerceAtLeast(MIN_ZOOM)
        preferredZoom = targetZoom
        map.animateCamera(CameraUpdateFactory.zoomTo(targetZoom), CONTROL_ANIMATION_MS)
    }

    fun recenter() {
        preferredZoom = DEFAULT_FOLLOW_ZOOM
        setFollowState(true)
        val lat = currentLat ?: targetLat
        val lon = currentLon ?: targetLon
        if (lat != null && lon != null) {
            val map = mapLibreMap ?: return
            isRecentering = true
            map.animateCamera(
                CameraUpdateFactory.newCameraPosition(buildFollowCamera(lat, lon, currentBearing)),
                RECENTER_ANIMATION_MS,
                object : MapLibreMap.CancelableCallback {
                    override fun onFinish() {
                        isRecentering = false
                    }

                    override fun onCancel() {
                        isRecentering = false
                    }
                }
            )
        } else {
            moveToDefaultIslamabad()
        }
    }

    private fun startContinuousGlide(
        startLat: Double,
        startLon: Double,
        startBearing: Double,
        endLat: Double,
        endLon: Double,
        endBearing: Double,
        durationMs: Long
    ) {
        cancelGlideAnimation()

        // Shortest-arc angular delta in [-180, +180] so 355° -> 5° rotates +10°, not -350°
        val bearingDelta = shortestAngleDelta(startBearing, endBearing)

        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = linearInterpolator
            addUpdateListener { anim ->
                val t = (anim.animatedValue as Float).toDouble()
                val lat = startLat + (endLat - startLat) * t
                val lon = startLon + (endLon - startLon) * t
                val bearing = GeoMath.normalizeDegrees(startBearing + bearingDelta * t)
                applyFrame(lat, lon, bearing)
            }
        }
        glideAnimator = animator
        animator.start()
    }

    private fun applyFrame(lat: Double, lon: Double, bearing: Double) {
        currentLat = lat
        currentLon = lon
        currentBearing = bearing

        carPuckSource?.setGeoJson(Point.fromLngLat(lon, lat))
        carPuckLayer?.setProperties(PropertyFactory.iconRotate(bearing.toFloat()))

        // Continuously eat passed route behind the car arrow at 60 FPS (Google Maps style)
        if (lastRoutePoints.size >= 2) {
            renderRemainingRouteFromCar(lat, lon)
        }

        if (isFollowingCar && !isRecentering) {
            mapLibreMap?.moveCamera(
                CameraUpdateFactory.newCameraPosition(buildFollowCamera(lat, lon, bearing))
            )
        }
    }

    private fun buildFollowCamera(lat: Double, lon: Double, bearingDeg: Double): CameraPosition {
        val topPadding = (mapView.height * 0.30).coerceAtLeast(0.0)
        return CameraPosition.Builder()
            .target(LatLng(lat, lon))
            .zoom(preferredZoom)
            .bearing(bearingDeg)
            .tilt(FOLLOW_TILT_DEG)
            .padding(0.0, topPadding, 0.0, 0.0)
            .build()
    }

    private fun shortestAngleDelta(fromDeg: Double, toDeg: Double): Double {
        var delta = (toDeg - fromDeg) % 360.0
        if (delta > 180.0) delta -= 360.0
        if (delta < -180.0) delta += 360.0
        return delta
    }

    private fun cancelGlideAnimation() {
        glideAnimator?.cancel()
        glideAnimator = null
    }

    private fun configureMapUi(map: MapLibreMap) {
        map.uiSettings.apply {
            isCompassEnabled = false
            isLogoEnabled = false
            isAttributionEnabled = false
            isTiltGesturesEnabled = true
            isRotateGesturesEnabled = true
        }

        // Disengage follow-car mode immediately when the driver manually pans the map
        map.addOnCameraMoveStartedListener { reason ->
            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                setFollowState(false)
            }
        }

        moveToDefaultIslamabad()
    }

    private fun isNightUiMode(): Boolean {
        val mask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mask == Configuration.UI_MODE_NIGHT_YES
    }

    private fun loadConfiguredStyle(map: MapLibreMap) {
        val preferOffline = prefsStore.isOfflineMapEnabled()
        val customPath = prefsStore.getOfflineMapPath()
        val isDark = isNightUiMode()
        val (styleBuilder, usingOffline) = MapStyleProvider.buildStyle(
            context = context,
            preferOffline = preferOffline,
            customPath = customPath,
            isDarkTheme = isDark
        )
        isUsingOfflineMap = usingOffline

        map.setStyle(styleBuilder) { style ->
            setupDriveDeckLayers(style)
            renderRouteOnMap(lastRoutePoints)
            val lat = currentLat ?: targetLat
            val lon = currentLon ?: targetLon
            if (lat != null && lon != null) {
                applyFrame(lat, lon, currentBearing)
            }
        }
    }

    private fun renderRouteOnMap(points: List<RoutePoint>) {
        val rSource = routeSource ?: return
        val dSource = destinationSource ?: return
        if (points.size < 2) {
            rSource.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            dSource.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            return
        }
        val dest = points.last()
        dSource.setGeoJson(Feature.fromGeometry(Point.fromLngLat(dest.longitude, dest.latitude)))

        val lat = currentLat ?: targetLat
        val lon = currentLon ?: targetLon
        if (lat != null && lon != null) {
            renderRemainingRouteFromCar(lat, lon)
        } else {
            val geoPoints = ArrayList<Point>(points.size)
            for (p in points) {
                geoPoints.add(Point.fromLngLat(p.longitude, p.latitude))
            }
            rSource.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(geoPoints)))
        }
    }

    private fun renderRemainingRouteFromCar(carLat: Double, carLon: Double) {
        val rSource = routeSource ?: return
        val points = lastRoutePoints
        if (points.size < 2) return

        val (sliced, newSegIdx) = RouteMath.sliceRemainingRoute(
            lat = carLat,
            lon = carLon,
            points = points,
            minSegmentIndex = routeTrimSegmentIndex
        )
        routeTrimSegmentIndex = newSegIdx

        if (sliced.size < 2) {
            rSource.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            return
        }
        val geoPoints = ArrayList<Point>(sliced.size)
        for (p in sliced) {
            geoPoints.add(Point.fromLngLat(p.longitude, p.latitude))
        }
        rSource.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(geoPoints)))
    }

    private fun setupDriveDeckLayers(style: Style) {
        val rSource = (style.getSource(ROUTE_SOURCE_ID) as? GeoJsonSource)
            ?: GeoJsonSource(ROUTE_SOURCE_ID, FeatureCollection.fromFeatures(emptyArray()))
                .also { style.addSource(it) }
        routeSource = rSource

        val routeHex = if (isNightUiMode()) "#74C0FC" else "#1D72E8"
        if (style.getLayer(ROUTE_GLOW_LAYER_ID) == null) {
            style.addLayer(
                LineLayer(ROUTE_GLOW_LAYER_ID, ROUTE_SOURCE_ID).withProperties(
                    PropertyFactory.lineColor(routeHex),
                    PropertyFactory.lineOpacity(0.28f),
                    PropertyFactory.lineBlur(3f),
                    PropertyFactory.lineWidth(16f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
            )
        }
        if (style.getLayer(ROUTE_LINE_LAYER_ID) == null) {
            style.addLayer(
                LineLayer(ROUTE_LINE_LAYER_ID, ROUTE_SOURCE_ID).withProperties(
                    PropertyFactory.lineColor(routeHex),
                    PropertyFactory.lineWidth(6f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
            )
        }

        val dSource = (style.getSource(DEST_SOURCE_ID) as? GeoJsonSource)
            ?: GeoJsonSource(DEST_SOURCE_ID, FeatureCollection.fromFeatures(emptyArray()))
                .also { style.addSource(it) }
        destinationSource = dSource

        if (style.getLayer(DEST_LAYER_ID) == null) {
            style.addLayer(
                CircleLayer(DEST_LAYER_ID, DEST_SOURCE_ID).withProperties(
                    PropertyFactory.circleRadius(8f),
                    PropertyFactory.circleColor("#EF4444"),
                    PropertyFactory.circleStrokeWidth(2.5f),
                    PropertyFactory.circleStrokeColor("#F8FAFC")
                )
            )
        }

        if (style.getImage(CAR_PUCK_IMAGE_ID) == null) {
            style.addImage(CAR_PUCK_IMAGE_ID, CarPuckBitmapFactory.create(context))
        }

        val initialLat = currentLat ?: targetLat ?: DEFAULT_LAT
        val initialLon = currentLon ?: targetLon ?: DEFAULT_LON
        val initialFeature = Feature.fromGeometry(Point.fromLngLat(initialLon, initialLat))

        val puckSource = (style.getSource(CAR_PUCK_SOURCE_ID) as? GeoJsonSource)
            ?: GeoJsonSource(CAR_PUCK_SOURCE_ID, initialFeature).also { style.addSource(it) }
        carPuckSource = puckSource

        val puckLayer = (style.getLayer(CAR_PUCK_LAYER_ID) as? SymbolLayer)
            ?: SymbolLayer(CAR_PUCK_LAYER_ID, CAR_PUCK_SOURCE_ID).withProperties(
                PropertyFactory.iconImage(CAR_PUCK_IMAGE_ID),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
                PropertyFactory.iconRotate(currentBearing.toFloat())
            ).also { style.addLayer(it) }
        carPuckLayer = puckLayer
    }

    private fun moveToDefaultIslamabad() {
        val map = mapLibreMap ?: return
        val camera = CameraPosition.Builder()
            .target(LatLng(DEFAULT_LAT, DEFAULT_LON))
            .zoom(DEFAULT_IDLE_ZOOM)
            .bearing(0.0)
            .tilt(0.0)
            .padding(0.0, 0.0, 0.0, 0.0)
            .build()
        map.moveCamera(CameraUpdateFactory.newCameraPosition(camera))
    }

    private fun setFollowState(following: Boolean) {
        if (isFollowingCar == following) return
        isFollowingCar = following
        onFollowStateChanged(following)
    }

    companion object {
        private const val ROUTE_SOURCE_ID = "drivedeck-route-source"
        private const val ROUTE_GLOW_LAYER_ID = "drivedeck-route-glow"
        private const val ROUTE_LINE_LAYER_ID = "drivedeck-route-line"
        private const val DEST_SOURCE_ID = "drivedeck-dest-source"
        private const val DEST_LAYER_ID = "drivedeck-dest-layer"

        private const val CAR_PUCK_IMAGE_ID = "drivedeck-car-puck-img"
        private const val CAR_PUCK_SOURCE_ID = "drivedeck-car-puck-source"
        private const val CAR_PUCK_LAYER_ID = "drivedeck-car-puck-layer"

        // Default camera center before first GPS fix: Islamabad, Pakistan
        private const val DEFAULT_LAT = 33.6844
        private const val DEFAULT_LON = 73.0479
        private const val DEFAULT_IDLE_ZOOM = 13.0
        private const val DEFAULT_FOLLOW_ZOOM = 16.0
        private const val FOLLOW_TILT_DEG = 35.0
        private const val MIN_ZOOM = 3.0
        private const val MAX_ZOOM = 19.0

        // Continuous linear interpolation matching the 1 Hz GPS stream (no stop-start pauses)
        private const val DEFAULT_GLIDE_MS = 1_000L
        private const val MIN_GLIDE_MS = 750L
        private const val MAX_GLIDE_MS = 1_200L
        private const val MAX_GLIDE_JUMP_METERS = 500.0

        private const val RECENTER_ANIMATION_MS = 450
        private const val CONTROL_ANIMATION_MS = 250
    }
}

