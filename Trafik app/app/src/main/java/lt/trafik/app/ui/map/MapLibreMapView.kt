package lt.trafik.app.ui.map

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import lt.trafik.app.BuildConfig
import lt.trafik.app.model.LatLon
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.textAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

private const val SRC_ROUTE = "trafik-route"
private const val SRC_USER = "trafik-user"
private const val SRC_VEHICLES = "trafik-vehicles"

/**
 * Font used for the bus labels. It MUST be a font the style's "glyphs" server provides.
 * OpenFreeMap styles use Noto Sans. If labels do not appear, open the style JSON, look at any
 * "text-font" value and copy it here.
 */
private val LABEL_FONT = arrayOf("Noto Sans Bold")

private const val DEFAULT_ZOOM = 15.0

/**
 * Real map. Style (= tile source) comes from BuildConfig.MAP_STYLE_URL.
 * Buses, the route and the user dot are GeoJSON layers that are updated in place (no re-creation every 10 s).
 */
@Composable
fun MapLibreMapView(
    modifier: Modifier,
    cameraTarget: LatLon,
    cameraKey: Any?,
    markers: List<MapMarker>,
    userLocation: LatLon?,
    route: List<LatLon>,
    gesturesEnabled: Boolean,
    onCameraIdle: (LatLon) -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val target by rememberUpdatedState(cameraTarget)
    val idleCallback by rememberUpdatedState(onCameraIdle)

    val mapView = remember {
        MapLibre.getInstance(context.applicationContext)
        // texture mode: behaves better with Compose animations and overlays than a SurfaceView
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true))
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(false) }

    // MapView must follow the screen's lifecycle, otherwise it leaks or crashes.
    DisposableEffect(lifecycle, mapView) {
        var destroyed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_CREATE -> mapView.onCreate(null)
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> if (!destroyed) { destroyed = true; mapView.onDestroy() }
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            // the composable can leave while the screen's lifecycle is still running
            val state = lifecycle.currentState
            if (state.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (state.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            if (!destroyed) { destroyed = true; mapView.onDestroy() }
        }
    }

    AndroidView(modifier = modifier, factory = {
        mapView.also { mv ->
            mv.getMapAsync { m ->
                m.uiSettings.setRotateGesturesEnabled(false)
                m.uiSettings.setTiltGesturesEnabled(false)
                m.uiSettings.setCompassEnabled(false)
                // the OpenStreetMap attribution is shown by the SDK (info icon): keep it enabled (licence, spec 4.5.5)
                m.uiSettings.setAttributionEnabled(true)
                m.setCameraPosition(
                    CameraPosition.Builder().target(LatLng(target.lat, target.lon)).zoom(DEFAULT_ZOOM).build()
                )
                m.addOnCameraIdleListener {
                    m.cameraPosition.target?.let { idleCallback(LatLon(it.latitude, it.longitude)) }
                }
                map = m
                m.setStyle(BuildConfig.MAP_STYLE_URL) { style ->
                    addTrafikLayers(style)
                    styleReady = true
                }
            }
        }
    })

    // camera -> cameraTarget (skipped when a route is shown: the route effect fits the camera instead)
    LaunchedEffect(map, cameraTarget, cameraKey) {
        val m = map ?: return@LaunchedEffect
        if (route.size < 2) m.moveCamera(CameraUpdateFactory.newLatLng(LatLng(cameraTarget.lat, cameraTarget.lon)))
    }

    LaunchedEffect(map, gesturesEnabled) {
        map?.uiSettings?.apply {
            setScrollGesturesEnabled(gesturesEnabled)
            setZoomGesturesEnabled(gesturesEnabled)
        }
    }

    // buses (updated every ~10 s by Home)
    LaunchedEffect(map, styleReady, markers) {
        if (!styleReady) return@LaunchedEffect
        val features = markers.map { m ->
            Feature.fromGeometry(Point.fromLngLat(m.position.lon, m.position.lat)).also {
                it.addStringProperty("label", m.label)
                it.addStringProperty("fill", if (m.live) "#111111" else "#FFFFFF")
                it.addStringProperty("ink", if (m.live) "#FFFFFF" else "#111111")
            }
        }
        map?.style?.getSourceAs<GeoJsonSource>(SRC_VEHICLES)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    // user dot
    LaunchedEffect(map, styleReady, userLocation) {
        if (!styleReady) return@LaunchedEffect
        val features = listOfNotNull(userLocation?.let { Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)) })
        map?.style?.getSourceAs<GeoJsonSource>(SRC_USER)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    // journey route + fit camera to it
    LaunchedEffect(map, styleReady, route) {
        if (!styleReady) return@LaunchedEffect
        val m = map ?: return@LaunchedEffect
        val features = if (route.size >= 2)
            listOf(Feature.fromGeometry(LineString.fromLngLats(route.map { Point.fromLngLat(it.lon, it.lat) })))
        else emptyList()
        m.style?.getSourceAs<GeoJsonSource>(SRC_ROUTE)?.setGeoJson(FeatureCollection.fromFeatures(features))
        if (route.size >= 2) runCatching {
            val bounds = LatLngBounds.Builder().includes(route.map { LatLng(it.lat, it.lon) }).build()
            m.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, 80))
        }
    }
}

/** Adds our three layers on top of whatever style was loaded. Black/white only, like the wireframes. */
private fun addTrafikLayers(style: Style) {
    style.addSource(GeoJsonSource(SRC_ROUTE))
    style.addLayer(
        LineLayer("trafik-route-line", SRC_ROUTE).withProperties(
            lineColor("#111111"), lineWidth(5f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        )
    )
    style.addSource(GeoJsonSource(SRC_USER))
    style.addLayer(
        CircleLayer("trafik-user-dot", SRC_USER).withProperties(
            circleRadius(8f), circleColor("#111111"), circleStrokeColor("#FFFFFF"), circleStrokeWidth(3f),
        )
    )
    style.addSource(GeoJsonSource(SRC_VEHICLES))
    style.addLayer(
        CircleLayer("trafik-vehicle-bg", SRC_VEHICLES).withProperties(
            circleRadius(15f), circleColor(Expression.toColor(Expression.get("fill"))),
            circleStrokeColor("#111111"), circleStrokeWidth(2f),
        )
    )
    style.addLayer(
        SymbolLayer("trafik-vehicle-label", SRC_VEHICLES).withProperties(
            textField(Expression.get("label")), textSize(12f), textFont(LABEL_FONT),
            textColor(Expression.toColor(Expression.get("ink"))),
            textAllowOverlap(true), textIgnorePlacement(true),
        )
    )
}
