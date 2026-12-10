package lt.trafik.app.ui.components

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import lt.trafik.app.LocalContainer
import lt.trafik.app.R

/**
 * Spec 4.4.2: ask for location only when first needed, explain why, work with "while using the app".
 * Returns a function: call it to show the explanation, then the system prompt.
 */
@Composable
fun rememberRequestLocation(): () -> Unit {
    val location = LocalContainer.current.location
    var showRationale by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { location.start() }
    if (showRationale) {
        AlertDialog(
            onDismissRequest = { showRationale = false },
            title = { Text(stringResource(R.string.perm_title)) },
            text = { Text(stringResource(R.string.perm_text)) },
            confirmButton = {
                TextButton({
                    showRationale = false
                    launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }) { Text(stringResource(R.string.perm_allow)) }
            },
            dismissButton = { TextButton({ showRationale = false }) { Text(stringResource(R.string.perm_not_now)) } },
        )
    }
    return { showRationale = true }
}
