package lt.trafik.app.ui.journeys

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lt.trafik.app.FeatureFlags
import lt.trafik.app.LocalContainer
import lt.trafik.app.R
import lt.trafik.app.activityViewModel
import lt.trafik.app.data.has
import lt.trafik.app.model.*
import lt.trafik.app.ride.RideStatus
import lt.trafik.app.ui.components.*
import lt.trafik.app.ui.format.Fmt
import lt.trafik.app.ui.format.plural
import lt.trafik.app.ui.map.TrafikMap
import lt.trafik.app.ui.search.Endpoint
import lt.trafik.app.ui.search.PlannerViewModel

/**
 * Wireframe "Journey details" (S-12 guidance): map, summary, legs with board/exit stops.
 * The bottom button depends on the situation:
 *  - nothing known yet            -> "I'm travelling on bus No. X" -> Select vehicle (journey linked)
 *  - vehicle already known (BF-02) -> "Start ride assistance"       -> starts the ride with this option
 *  - ride already running          -> "Use this journey"            -> replaces the journey of the ride
 */
@Composable
fun JourneyDetailsScreen(
    onBack: () -> Unit,
    onSelectVehicle: () -> Unit,
    onRideStarted: () -> Unit,
    onJourneyReplaced: () -> Unit,
) {
    val c = LocalContainer.current
    val vm: PlannerViewModel = activityViewModel()
    val s by vm.state.collectAsStateWithLifecycle()
    val ride by c.ride.state.collectAsStateWithLifecycle()
    val favs by c.store.favourites.collectAsStateWithLifecycle()
    val option = s.selected ?: run { LaunchedEffect(Unit) { onBack() }; return }

    val pending = s.pendingVehicle
    val from = s.from
    val route = option.legs.flatMap { it.path.ifEmpty { listOf(it.from.point, it.to.point) } }
    val journeyName = remember(s.from, s.to) {
        val f = (s.from as? Endpoint.Chosen)?.place?.name
        val t = (s.to as? Endpoint.Chosen)?.place?.name ?: ""
        if (f != null) "$f → $t" else t
    }

    ScreenColumn {
        ScreenTopBar(onBack = onBack, actions = {
            if (FeatureFlags.tier2 && vm.canFavouriteJourney()) FavouriteStar(vm.journeyIsFavourite(favs), { vm.toggleJourneyFavourite(journeyName) })
        })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            TrafikMap(
                Modifier.fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.large),
                cameraTarget = option.legs.first().from.point, route = route, gesturesEnabled = false,
            )
            Column {
                Text("${Fmt.hhmm(option.departure)} – ${Fmt.hhmm(option.arrival)}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(R.string.min_short, option.totalMinutes) + " · " + plural(R.plurals.transfers, option.transfers) + " · " + stringResource(R.string.walk_min, option.walkMinutes),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                option.legs.forEachIndexed { i, leg ->
                    val next = option.legs.getOrNull(i + 1)
                    val prev = option.legs.getOrNull(i - 1)
                    if (leg.mode == LegMode.WALK) WalkStep(leg, isTransfer = prev != null && next != null, nextLine = next?.lineNumber, isLast = next == null, option.arrival)
                    else RideStep(leg)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Box(Modifier.padding(16.dp)) {
            when {
                ride.status == RideStatus.ACTIVE && from is Endpoint.OnVehicle ->
                    PrimaryButton(stringResource(R.string.use_journey_btn), { c.ride.useJourney(option); vm.rideStarted(); onJourneyReplaced() })
                pending != null ->
                    PrimaryButton(stringResource(R.string.start_ride), { c.ride.start(pending, option); vm.rideStarted(); onRideStarted() })
                else -> PrimaryButton(stringResource(R.string.travelling_btn), onSelectVehicle)
            }
        }
    }
}

@Composable
private fun StepRow(time: String, icon: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(time, Modifier.width(52.dp), fontWeight = FontWeight.Medium)
        Box(Modifier.width(48.dp), contentAlignment = Alignment.TopCenter) { icon() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

@Composable
private fun WalkStep(leg: Leg, isTransfer: Boolean, nextLine: String?, isLast: Boolean, arrival: kotlinx.datetime.Instant) {
    StepRow(Fmt.hhmm(leg.departure), { Icon(Icons.Default.DirectionsWalk, null) }) {
        Text(
            if (isTransfer) stringResource(R.string.details_transfer_walk, leg.walkMinutes, nextLine ?: "")
            else stringResource(R.string.details_walk_to, leg.walkMinutes, leg.to.name),
            style = MaterialTheme.typography.titleMedium,
        )
        if (isLast) Text(stringResource(R.string.details_arrive, Fmt.hhmm(arrival)), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RideStep(leg: Leg) {
    StepRow(Fmt.hhmm(leg.departure), { LineChip(leg.lineNumber ?: "?") }) {
        val dir = leg.headsign
        Text(
            if (dir != null) stringResource(if (leg.mode == LegMode.BUS) R.string.vehicle_title_bus else R.string.vehicle_title_trolleybus, leg.lineNumber ?: "", dir)
            else leg.lineNumber ?: "",
            style = MaterialTheme.typography.titleMedium,
        )
        val stopsCount = (leg.stopIds.size - 1).coerceAtLeast(0)
        val board = stringResource(R.string.details_board, leg.from.name) + if (stopsCount > 0) " · " + plural(R.plurals.ride_stops, stopsCount) else ""
        Text(board, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.details_get_off, leg.to.name, Fmt.hhmm(leg.arrival)), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LiveTag(leg.isRealtime)
    }
}
