package lt.trafik.app.ui.ride

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lt.trafik.app.LocalContainer
import lt.trafik.app.R
import lt.trafik.app.activityViewModel
import lt.trafik.app.model.VehicleInfo
import lt.trafik.app.ride.*
import lt.trafik.app.ui.components.*
import lt.trafik.app.ui.format.Fmt
import lt.trafik.app.ui.format.plural
import lt.trafik.app.ui.format.title
import lt.trafik.app.ui.search.PlannerViewModel
import lt.trafik.app.ui.theme.Ink
import androidx.compose.runtime.saveable.rememberSaveable
/**
 * Wireframe "Tracking". Everything comes from RideController.state (see ride/RideController.kt).
 * Glanceable (spec 4.3.2): next stop and stops left are at the top, no scrolling or tapping needed.
 */
@Composable
fun TrackingScreen(
    onEnded: () -> Unit,
    onOpenReplan: () -> Unit,
    onPlanFromVehicle: () -> Unit,
) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val ride by c.ride.state.collectAsStateWithLifecycle()
    val planner: PlannerViewModel = activityViewModel()
    val settings by c.store.settings.collectAsStateWithLifecycle()

    // Ride over (End tapped, or the engine ended it) -> back to Home
    LaunchedEffect(ride.status) { if (ride.status != RideStatus.ACTIVE) onEnded() }

    // Notification permission: ask when the ride starts (first need); if refused, alerts stay in-app (spec 4.4.2)
    var notificationsOn by remember { mutableStateOf(NotificationManagerCompat.from(ctx).areNotificationsEnabled()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notificationsOn = NotificationManagerCompat.from(ctx).areNotificationsEnabled() }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && !notificationsOn) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // Transfer at risk / faster alternative -> open the replan screen once per alert
    var handledAlertId by rememberSaveable { mutableStateOf<String?>(null) }
    val alert = ride.alert
    LaunchedEffect(alert?.id) {
        val needsReplan = alert is RideAlert.TransferAtRisk || alert is RideAlert.FasterAlternative
        if (needsReplan && alert?.id != handledAlertId) {
            handledAlertId = alert?.id
            if (settings.transferWarnings) onOpenReplan()
        }
    }

    val vehicle = ride.vehicle
    ScreenColumn {
        if (vehicle != null) VehicleHeader(vehicle, ride.hasRealtime)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {

            // ---------- alerts ----------
            when (alert) {
                is RideAlert.GetOff -> if (settings.getOffAlerts) GetOffBanner(alert, onClose = { c.ride.dismissAlert(alert.id) })
                is RideAlert.TransferAtRisk -> if (settings.transferWarnings) AlertCard(
                    tag = stringResource(R.string.tag_transfer_risk),
                    text = stringResource(R.string.alert_risk_text, alert.lateLineNumber, alert.delayMinutes, alert.missLineNumber, Fmt.hhmm(alert.missDeparture), alert.atStopName),
                    action = stringResource(R.string.alert_risk_view), onAction = onOpenReplan)
                is RideAlert.FasterAlternative -> AlertCard(
                    tag = stringResource(R.string.tag_faster), text = stringResource(R.string.alert_faster_text, alert.minutesSaved),
                    action = stringResource(R.string.alert_risk_view), onAction = onOpenReplan)
                is RideAlert.StayedPastExit -> AlertCard(
                    tag = stringResource(R.string.alert_past_exit_title), text = stringResource(R.string.alert_past_exit_body),
                    action = stringResource(R.string.select_plan_new), onAction = { planner.startNewSearch(); onPlanFromVehicle() })
                is RideAlert.EndedAutomatically -> AlertCard(
                    tag = null, text = stringResource(R.string.alert_ended_auto),
                    action = stringResource(R.string.ok), onAction = { c.ride.dismissAlert(alert.id) })
                null -> {}
            }
            if (!notificationsOn) InfoBanner(stringResource(R.string.ride_notifications_off))
            if (!ride.guided) InfoBanner(stringResource(R.string.ride_unguided))
            else if (!ride.hasRealtime) InfoBanner(stringResource(R.string.ride_no_realtime))

            // ---------- main content by phase ----------
            when (val p = ride.phase) {
                RidePhase.OnVehicle -> OnVehicleContent(ride)
                is RidePhase.Transfer -> TransferContent(p)
                is RidePhase.FinalWalk -> WalkCard(stringResource(R.string.details_walk_to, p.walkMinutes, p.destinationName))
            }
        }
        Box(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) { SecondaryButton(stringResource(R.string.ride_end), { c.ride.end() }) }
    }

    // Transfer: "Are you on line X now?" (BF-03 step 6)
    (ride.phase as? RidePhase.Transfer)?.proposedVehicle?.let { v: VehicleInfo ->
        AlertDialog(
            onDismissRequest = { c.ride.rejectNextVehicle() },
            title = { Text(stringResource(R.string.transfer_confirm_title, v.lineNumber)) },
            text = { Text(v.title()) },
            confirmButton = { TextButton({ c.ride.confirmNextVehicle() }) { Text(stringResource(R.string.yes), color = Ink) } },
            dismissButton = { TextButton({ c.ride.rejectNextVehicle() }) { Text(stringResource(R.string.no), color = Ink) } },
        )
    }
}

@Composable
private fun VehicleHeader(v: VehicleInfo, live: Boolean) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LineChip(v.lineNumber)
        Text(v.title(), Modifier.weight(1f), fontWeight = FontWeight.Medium)
        LiveTag(live)
    }
}

@Composable
private fun OnVehicleContent(ride: RideUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column {
            SectionLabel(stringResource(R.string.ride_next_stop))
            // live region: TalkBack announces when the next stop changes
            Text(
                ride.nextStopName ?: "–", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold,
            )
        }
        if (ride.guided) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(Modifier.weight(1f), (ride.stopsLeft ?: 0).toString(), plural(R.plurals.ride_stops_left_label, ride.stopsLeft ?: 0))
            StatCard(Modifier.weight(1f), ride.etaAtExit?.let { Fmt.hhmm(it) } ?: "–", stringResource(R.string.ride_arrive_at, ride.exitStopName ?: ""))
        }
        ride.nextTransfer?.let { t ->
            Column(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.ride_next_transfer))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LineChip(t.lineNumber)
                    Text(stringResource(R.string.ride_transfer_line, t.lineNumber, Fmt.hhmm(t.departure), t.stopName), fontWeight = FontWeight.Medium)
                }
                Text(stringResource(R.string.ride_transfer_margin, t.minutesToChange, t.walkMinutes), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        SectionLabel(stringResource(R.string.ride_upcoming))
        ride.stops.forEach { StopRow(it) }
    }
}

@Composable
private fun StopRow(s: RideStop) {
    val passed = s.kind == RideStopKind.PASSED
    val emphasised = s.kind == RideStopKind.NEXT || s.kind == RideStopKind.EXIT
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(16.dp).clip(CircleShape).then(
                when {
                    passed -> Modifier.background(Color(0xFFBDBDBD))
                    emphasised -> Modifier.background(Ink)
                    else -> Modifier.border(2.dp, Ink, CircleShape)
                }
            ),
        )
        Text(
            s.name, Modifier.weight(1f),
            color = if (passed) Color(0xFF9E9E9E) else Ink,
            fontWeight = if (emphasised) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.titleMedium,
        )
        when (s.kind) {
            RideStopKind.NEXT -> StatusTag(stringResource(R.string.tag_next))
            RideStopKind.EXIT -> StatusTag(stringResource(R.string.tag_get_off), filled = true)
            else -> {}
        }
        Text(Fmt.hhmm(s.time), color = if (passed) Color(0xFF9E9E9E) else Ink)
    }
}

@Composable
private fun StatCard(modifier: Modifier, big: String, label: String) {
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(16.dp)) {
        Text(big, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TransferContent(p: RidePhase.Transfer) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SectionLabel(stringResource(R.string.transfer_walk_title))
        WalkCard(stringResource(R.string.transfer_walk_text, p.walkMinutes, p.nextLineNumber, p.walkToStop))
        p.nextDeparture?.let { Text(stringResource(R.string.transfer_next_departure, p.nextLineNumber, Fmt.hhmm(it)), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun WalkCard(text: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Default.DirectionsWalk, null)
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
    }
}

/** GET OFF: filled black, impossible to miss, and spoken by TalkBack as soon as it appears. */
@Composable
private fun GetOffBanner(a: RideAlert.GetOff, onClose: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ink).padding(16.dp).semantics { liveRegion = LiveRegionMode.Assertive },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.tag_get_off), color = Color.White, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleLarge)
        }
        Text(stringResource(R.string.alert_get_off_title), color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(a.stopName, color = Color.White)
        TextButton(onClose, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(stringResource(R.string.ok)) }
    }
}

@Composable
private fun AlertCard(tag: String?, text: String, action: String, onAction: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().border(2.dp, Ink, RoundedCornerShape(20.dp)).padding(16.dp).semantics { liveRegion = LiveRegionMode.Assertive },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (tag != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Warning, null); StatusTag(tag, filled = true)
        }
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        TextButton(onAction, colors = ButtonDefaults.textButtonColors(contentColor = Ink)) { Text(action, fontWeight = FontWeight.Bold) }
    }
}
