package lt.trafik.app.ui.search

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import lt.trafik.app.LocalContainer
import lt.trafik.app.R
import lt.trafik.app.activityViewModel
import lt.trafik.app.device.LocationState
import lt.trafik.app.model.LatLon
import lt.trafik.app.ui.components.PrimaryButton
import lt.trafik.app.ui.components.ScreenTopBar
import lt.trafik.app.ui.home.VilniusCentre
import lt.trafik.app.ui.map.TrafikMap

/** M-7: place a pin; the exact coordinates under the crosshair are used. */
@Composable
fun PinPickerScreen(field: Field, onClose: () -> Unit) {
    val c = LocalContainer.current
    val vm: PlannerViewModel = activityViewModel()
    val start = remember { (c.location.state.value as? LocationState.Available)?.point ?: VilniusCentre }
    var centre by remember { mutableStateOf(start) }
    val label = stringResource(R.string.pin_label)

    Box(Modifier.fillMaxSize()) {
        TrafikMap(Modifier.fillMaxSize(), cameraTarget = start, onCameraIdle = { centre = it })
        Icon(Icons.Default.Place, null, Modifier.align(Alignment.Center).size(48.dp).offset(y = (-24).dp))
        Column(Modifier.align(Alignment.TopStart).safeDrawingPadding()) {
            Surface(shape = MaterialTheme.shapes.large, shadowElevation = 4.dp, modifier = Modifier.padding(8.dp)) {
                ScreenTopBar(title = stringResource(R.string.pin_hint), onBack = onClose, closeIcon = true, modifier = Modifier.padding(end = 12.dp))
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp)) {
            PrimaryButton(stringResource(R.string.pin_use), onClick = { vm.pinChosen(field, LatLon(centre.lat, centre.lon), label); onClose() })
        }
    }
}
