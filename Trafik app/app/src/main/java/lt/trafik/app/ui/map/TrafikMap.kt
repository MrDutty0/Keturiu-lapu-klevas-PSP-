package lt.trafik.app.ui.map

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import lt.trafik.app.BuildConfig
import lt.trafik.app.model.LatLon

/** One label on the map (a bus). live=false is drawn hollow (spec 4.1.2: stale positions are not "live"). */
data class MapMarker(val id: String, val position: LatLon, val label: String, val live: Boolean = true)

/*
 * THE MAP. Every screen calls only this function.
 *  - USE_REAL_MAP=true  -> MapLibreMapView (real OpenStreetMap-based tiles, see MapLibreMapView.kt)
 *  - USE_REAL_MAP=false -> PlaceholderMap (grey, offline)
 * Tile source = BuildConfig.MAP_STYLE_URL in app/build.gradle.kts.
 */
@Composable
fun TrafikMap(
    modifier: Modifier = Modifier,
    cameraTarget: LatLon,
    cameraKey: Any? = null,                 // change it to force the camera back to cameraTarget (recenter button)
    markers: List<MapMarker> = emptyList(),
    userLocation: LatLon? = null,
    route: List<LatLon> = emptyList(),      // 2+ points: drawn as a line and the camera fits it
    gesturesEnabled: Boolean = true,
    onCameraIdle: (LatLon) -> Unit = {},    // map centre after the user stops moving it
) {
    if (BuildConfig.USE_REAL_MAP) {
        MapLibreMapView(modifier, cameraTarget, cameraKey, markers, userLocation, route, gesturesEnabled, onCameraIdle)
    } else {
        PlaceholderMap(modifier, cameraTarget, cameraKey, markers, userLocation, route, gesturesEnabled, onCameraIdle)
    }
}
