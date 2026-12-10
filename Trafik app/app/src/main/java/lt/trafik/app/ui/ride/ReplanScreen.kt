package lt.trafik.app.ui.ride

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lt.trafik.app.LocalContainer
import lt.trafik.app.R
import lt.trafik.app.model.*
import lt.trafik.app.ride.RideAlert
import lt.trafik.app.ui.components.*
import lt.trafik.app.ui.format.Fmt
import lt.trafik.app.ui.journeys.LineChain
import lt.trafik.app.ui.format.title
import lt.trafik.app.ui.theme.Ink

/** Wireframe "Transfer at risk" (M-16, M-17) and the Tier 2 "faster alternative" (S-11). */
@Composable
fun ReplanScreen(onClose: () -> Unit) {
    val c = LocalContainer.current
    val ride by c.ride.state.collectAsStateWithLifecycle()
    val alert = ride.alert

    val options = when (alert) {
        is RideAlert.TransferAtRisk -> alert.options
        is RideAlert.FasterAlternative -> alert.options
        else -> null
    }
    // alert gone (dismissed / ended) -> back to tracking
    if (alert == null || options == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    var selectedId by remember(alert.id) { mutableStateOf(options.firstOrNull()?.id) }
    val vehicle = ride.vehicle

    ScreenColumn {
        if (vehicle != null) Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LineChip(vehicle.lineNumber); Text(vehicle.title(), Modifier.weight(1f), fontWeight = FontWeight.Medium); LiveTag(ride.hasRealtime)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // header card
            Column(Modifier.fillMaxWidth().border(2.dp, Ink, RoundedCornerShape(20.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Warning, null)
                    StatusTag(stringResource(if (alert is RideAlert.TransferAtRisk) R.string.tag_transfer_risk else R.string.tag_faster), filled = true)
                }
                Text(
                    when (alert) {
                        is RideAlert.TransferAtRisk -> stringResource(R.string.alert_risk_text, alert.lateLineNumber, alert.delayMinutes, alert.missLineNumber, Fmt.hhmm(alert.missDeparture), alert.atStopName)
                        is RideAlert.FasterAlternative -> stringResource(R.string.alert_faster_text, alert.minutesSaved)
                        else -> ""
                    },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                )
            }

            if (options.isEmpty()) {
                // BF-03: "No alternative found: the warning stays, and the next departure of the planned line is shown."
                Text(stringResource(R.string.replan_none), fontWeight = FontWeight.Medium)
                (alert as? RideAlert.TransferAtRisk)?.nextDepartureOfPlannedLine?.let {
                    Text(stringResource(R.string.replan_next_departure, alert.missLineNumber, Fmt.hhmm(it)))
                }
            } else {
                SectionLabel(stringResource(R.string.replan_options))
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    options.forEach { o -> ReplanOption(o, selected = o.id == selectedId, onSelect = { selectedId = o.id }) }
                }
                ride.journey?.let { Text(stringResource(R.string.replan_planned, Fmt.hhmm(it.arrival)), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Spacer(Modifier.height(8.dp))
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (options.isNotEmpty()) PrimaryButton(stringResource(R.string.use_journey_btn), {
                options.firstOrNull { it.id == selectedId }?.let { c.ride.useJourney(it) }
                onClose()
            })
            QuietButton(stringResource(if (options.isEmpty()) R.string.replan_back else R.string.keep_journey), {
                c.ride.dismissAlert(alert.id); onClose()
            })
        }
    }
}

@Composable
private fun ReplanOption(o: JourneyOption, selected: Boolean, onSelect: () -> Unit) {
    val first = o.vehicleLegs.firstOrNull()
    val second = o.vehicleLegs.getOrNull(1)
    Column(
        Modifier.fillMaxWidth()
            .border(if (selected) 2.dp else 1.dp, if (selected) Ink else MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.replan_arrive, Fmt.hhmm(o.arrival)), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (selected) Text(stringResource(R.string.replan_selected), fontWeight = FontWeight.Bold)   // text, not colour alone
        }
        LineChain(o)
        Row(verticalAlignment = Alignment.CenterVertically) {
            val summary = if (first != null && second != null)
                stringResource(R.string.replan_get_off_then, first.to.name, second.lineNumber ?: "", Fmt.hhmm(second.departure))
            else first?.let { stringResource(R.string.details_get_off, it.to.name, Fmt.hhmm(it.arrival)) } ?: ""
            Text(summary, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            LiveTag(o.isFullyLive)
        }
    }
}
