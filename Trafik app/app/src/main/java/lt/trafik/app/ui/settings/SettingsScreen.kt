package lt.trafik.app.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lt.trafik.app.FeatureFlags
import lt.trafik.app.LocalContainer
import lt.trafik.app.R
import lt.trafik.app.ui.components.*

/** S-10 (Tier 2): one switch per notification type. Opened from Home -> Menu -> Settings. */
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val s by c.store.settings.collectAsStateWithLifecycle()
    val blocked = !NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    ScreenColumn {
        ScreenTopBar(title = stringResource(R.string.settings_title), onBack = onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (blocked) InfoBanner(stringResource(R.string.settings_notifications_off)) {
                TextButton({ ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }) {
                    Text(stringResource(R.string.settings_open_system), color = MaterialTheme.colorScheme.onSurface)
                }
            }
            SwitchRow(stringResource(R.string.settings_get_off), s.getOffAlerts) { v -> c.store.updateSettings { it.copy(getOffAlerts = v) } }
            SwitchRow(stringResource(R.string.settings_transfer), s.transferWarnings) { v -> c.store.updateSettings { it.copy(transferWarnings = v) } }
            if (FeatureFlags.tier3) SwitchRow(stringResource(R.string.settings_route_change), s.routeChangeNotices) { v -> c.store.updateSettings { it.copy(routeChangeNotices = v) } }
            Spacer(Modifier.height(24.dp))
            Text(stringResource(R.string.settings_attribution), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, onValueChange = onChange, role = Role.Switch),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Switch(checked, null)
    }
}
