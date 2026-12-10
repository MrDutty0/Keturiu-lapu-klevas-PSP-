package lt.trafik.app.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import lt.trafik.app.model.LatLon
import lt.trafik.app.ui.theme.Grey200
import lt.trafik.app.ui.theme.Ink
import kotlin.math.roundToInt

data class MapMarker(val id: String, val position: LatLon, val label: String, val live: Boolean = true)

/*
 * ============================ MAP SEAM ============================
 * Every screen calls ONLY this composable. Today it draws a pannable grey placeholder so the
 * whole UI works with no tile source. When the tile source is confirmed (week 1), replace the
 * BODY with a MapLibre MapView in an AndroidView (camera -> cameraTarget, symbols -> markers,
 * line layer -> route, onCameraIdle -> map idle listener). Keep the signature.
 * The OSM attribution must stay visible (licence, spec 4.5.5) - MapLibre shows it itself.
 */
@Composable
fun TrafikMap(
    modifier: Modifier = Modifier,
    cameraTarget: LatLon,
    cameraKey: Any? = null,                     // change it to force the camera back to cameraTarget
    markers: List<MapMarker> = emptyList(),
    userLocation: LatLon? = null,
    route: List<LatLon> = emptyList(),
    gesturesEnabled: Boolean = true,
    onCameraIdle: (LatLon) -> Unit = {},
) {
    var cam by remember { mutableStateOf(cameraTarget) }
    LaunchedEffect(cameraTarget, cameraKey) { cam = cameraTarget }
    val dens = LocalDensity.current.density
    val latPerDp = 0.00003            // ~3 m per dp
    val lonPerDp = latPerDp / 0.58    // cos(54.7°)

    fun dx(p: LatLon) = ((p.lon - cam.lon) / lonPerDp * dens)
    fun dy(p: LatLon) = (-(p.lat - cam.lat) / latPerDp * dens)

    Box(
        modifier.clipToBounds().background(Grey200).pointerInput(gesturesEnabled) {
            if (gesturesEnabled) detectDragGestures(onDragEnd = { onCameraIdle(cam) }) { change, drag ->
                change.consume()
                cam = LatLon(cam.lat + drag.y / dens * latPerDp, cam.lon - drag.x / dens * lonPerDp)
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // fake streets that move with the camera
            val grid = 140.dp.toPx()
            val ox = (((cam.lon / lonPerDp * dens).toFloat()) % grid + grid) % grid
            val oy = (((-cam.lat / latPerDp * dens).toFloat()) % grid + grid) % grid
            var x = -ox
            while (x < size.width) { drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 14.dp.toPx()); x += grid }
            var y = -oy
            while (y < size.height) { drawLine(Color.White, Offset(0f, y), Offset(size.width, y), 14.dp.toPx()); y += grid }
            if (route.size >= 2) {
                val c = Offset(size.width / 2, size.height / 2)
                val path = Path()
                route.forEachIndexed { i, p ->
                    val o = Offset(c.x + dx(p).toFloat(), c.y + dy(p).toFloat())
                    if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                }
                drawPath(path, Ink, style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        if (userLocation != null) {
            Box(
                Modifier.align(Alignment.Center).offset { IntOffset(dx(userLocation).roundToInt(), dy(userLocation).roundToInt()) }
                    .size(22.dp).background(Color.White, CircleShape).border(3.dp, Ink, CircleShape).padding(5.dp).background(Ink, CircleShape),
            )
        }
        markers.forEach { m ->
            val ox = dx(m.position).roundToInt(); val oy = dy(m.position).roundToInt()
            if (kotlin.math.abs(ox) < 5000 && kotlin.math.abs(oy) < 5000) {
                Text(
                    m.label,
                    Modifier.align(Alignment.Center).offset { IntOffset(ox, oy) }
                        .background(if (m.live) Ink else Color.White, RoundedCornerShape(8.dp))
                        .border(1.5.dp, Ink, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                    color = if (m.live) Color.White else Ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        Text(
            "© OpenStreetMap contributors",
            Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color.White.copy(alpha = 0.7f)).padding(horizontal = 4.dp),
            style = MaterialTheme.typography.labelSmall, color = Color(0xFF444444),
        )
    }
}
