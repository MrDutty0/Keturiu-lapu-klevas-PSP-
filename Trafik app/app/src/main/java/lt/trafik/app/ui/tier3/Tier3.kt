package lt.trafik.app.ui.tier3

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import lt.trafik.app.R
import lt.trafik.app.model.VehicleInfo

/*
 * TIER 3 (S-6, S-7, S-9): dropped first. Everything is behind FeatureFlags.tier3 (TIER3 in
 * app/build.gradle.kts, default false). These are stateless pieces so a missing backend never
 * breaks the Core flows.
 */

/** S-6/S-7: engine/server proposes a vehicle when the phone moves faster than 7 km/h with the app open. */
interface VehicleDetector {
    val proposal: StateFlow<VehicleInfo?>
    fun confirm()
    fun reject()          // the vehicle is not proposed again during this ride
}

object NoopVehicleDetector : VehicleDetector {
    override val proposal: StateFlow<VehicleInfo?> = MutableStateFlow(null)
    override fun confirm() {}
    override fun reject() {}
}

/** UI decision 5: a dialog with Yes and No buttons. */
@Composable
fun AutoDetectDialog(vehicle: VehicleInfo, onYes: () -> Unit, onNo: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNo,
        title = { Text(stringResource(R.string.detect_title, vehicle.lineNumber, vehicle.headsign)) },
        text = { Column { Text(stringResource(R.string.detect_body)) } },
        confirmButton = { TextButton(onYes) { Text(stringResource(R.string.yes)) } },
        dismissButton = { TextButton(onNo) { Text(stringResource(R.string.no)) } },
    )
}
