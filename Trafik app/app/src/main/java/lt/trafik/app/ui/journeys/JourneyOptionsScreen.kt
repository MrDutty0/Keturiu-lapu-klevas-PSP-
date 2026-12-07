@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package lt.trafik.app.ui.journeys

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.datetime.*
import lt.trafik.app.FeatureFlags
import lt.trafik.app.LocalContainer
import lt.trafik.app.R
import lt.trafik.app.activityViewModel
import lt.trafik.app.model.*
import lt.trafik.app.ui.components.*
import lt.trafik.app.ui.format.Fmt
import lt.trafik.app.ui.format.plural
import lt.trafik.app.ui.format.vehicleTitle
import lt.trafik.app.ui.search.*
import lt.trafik.app.ui.theme.Ink

@Composable
fun JourneyOptionsScreen(onBack: () -> Unit, onOpenDetails: () -> Unit) {
    val vm: PlannerViewModel = activityViewModel()
    val s by vm.state.collectAsStateWithLifecycle()
    var timeSheet by remember { mutableStateOf(false) }

    ScreenColumn {
        ScreenTopBar(title = stringResource(R.string.options_title), onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // From / To summary: tap to edit (goes back to Search)
            Surface(onClick = onBack, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SummaryRow(stringResource(R.string.search_from), endpointText(s.from))
                    SummaryRow(stringResource(R.string.search_to), endpointText(s.to))
                }
            }
            OutlinedButton(
                onClick = { timeSheet = true }, enabled = FeatureFlags.tier2, shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Ink, disabledContentColor = Ink),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(Icons.Default.Schedule, null); Spacer(Modifier.width(8.dp))
                Text(when (val t = s.time) {
                    TimeSpec.DepartNow -> stringResource(R.string.time_depart_now)
                    is TimeSpec.DepartAt -> stringResource(R.string.time_depart_at, Fmt.hhmm(t.at))
                    is TimeSpec.ArriveBy -> stringResource(R.string.time_arrive_by, Fmt.hhmm(t.at))
                })
            }
        }
        when (val o = s.options) {
            OptionsState.Idle, OptionsState.Loading -> LoadingBox(stringResource(R.string.options_finding))
            OptionsState.Empty -> CenteredMessage(stringResource(R.string.options_empty_title), stringResource(R.string.options_empty_body))
            OptionsState.Offline -> CenteredMessage(stringResource(R.string.offline_planning), action = { SecondaryButton(stringResource(R.string.retry), vm::plan) })
            OptionsState.Error -> CenteredMessage(stringResource(R.string.generic_error), action = { SecondaryButton(stringResource(R.string.retry), vm::plan) })
            is OptionsState.Success -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text(
                        stringResource(if (s.time is TimeSpec.ArriveBy) R.string.sorted_departure else R.string.sorted_arrival),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (o.options.none { op -> op.vehicleLegs.any { it.isRealtime } }) item { InfoBanner(stringResource(R.string.options_no_live)) }
                items(o.options, key = { it.id }) { option ->
                    JourneyOptionCard(option, onClick = { vm.select(option); onOpenDetails() })
                }
            }
        }
    }

    if (timeSheet) TimeSheet(s.time, onDismiss = { timeSheet = false }, onPick = { vm.setTime(it); timeSheet = false })
}

@Composable
private fun SummaryRow(label: String, value: String) = Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Text(label, Modifier.widthIn(min = 48.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, fontWeight = FontWeight.Bold)
}

@Composable
private fun endpointText(e: Endpoint?): String = when (e) {
    null -> "–"
    Endpoint.MyLocation -> stringResource(R.string.my_location)
    is Endpoint.Chosen -> e.place.name
    is Endpoint.OnVehicle -> vehicleTitle(e.vehicle.lineNumber, e.vehicle.lineType, e.vehicle.headsign)
}

/** Wireframe "Journey options" card (M-5): times, total time, lines, transfers, walking, LIVE/SCHEDULED. */
@Composable
fun JourneyOptionCard(option: JourneyOption, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedCard(onClick, modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${Fmt.hhmm(option.departure)} – ${Fmt.hhmm(option.arrival)}", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.min_short, option.totalMinutes), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            LineChain(option)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    plural(R.plurals.transfers, option.transfers) + " · " + stringResource(R.string.walk_min, option.walkMinutes),
                    Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LiveTag(option.isFullyLive)
            }
        }
    }
}

/** "7 › 3G › 35" */
@Composable
fun LineChain(option: JourneyOption) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        option.vehicleLegs.forEachIndexed { i, leg ->
            if (i > 0) Text("›", Modifier.align(Alignment.CenterVertically), color = MaterialTheme.colorScheme.onSurfaceVariant)
            LineChip(leg.lineNumber ?: "?")
        }
    }
}

/** S-5: departure now / depart at / arrive by. */
@Composable
private fun TimeSheet(current: TimeSpec, onDismiss: () -> Unit, onPick: (TimeSpec) -> Unit) {
    var mode by remember { mutableStateOf(if (current is TimeSpec.ArriveBy) 2 else if (current is TimeSpec.DepartAt) 1 else 0) }
    val now = remember { Clock.System.now().toLocalDateTime(Fmt.zone) }
    val picker = rememberTimePickerState(initialHour = now.hour, initialMinute = now.minute, is24Hour = true)

    fun pickedInstant(): Instant {
        val today = Clock.System.now().toLocalDateTime(Fmt.zone).date
        var at = LocalDateTime(today, LocalTime(picker.hour, picker.minute)).toInstant(Fmt.zone)
        if (at < Clock.System.now()) at = at.plus(1, DateTimeUnit.DAY, Fmt.zone)     // earlier than now = tomorrow
        return at
    }

    ModalBottomSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.time_sheet_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            listOf(0 to R.string.time_option_now, 1 to R.string.time_option_depart, 2 to R.string.time_option_arrive).forEach { (m, label) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { mode = m }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = mode == m, onClick = { mode = m })
                    Text(stringResource(label))
                }
            }
            if (mode != 0) {
                Text(stringResource(R.string.time_pick), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(state = picker) }
            }
            PrimaryButton(stringResource(R.string.time_done), onClick = {
                onPick(when (mode) { 1 -> TimeSpec.DepartAt(pickedInstant()); 2 -> TimeSpec.ArriveBy(pickedInstant()); else -> TimeSpec.DepartNow })
            })
        }
    }
}
