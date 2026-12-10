package lt.trafik.app.ui.stops

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import lt.trafik.app.AppContainer
import lt.trafik.app.AppViewModelFactory
import lt.trafik.app.FeatureFlags
import lt.trafik.app.LocalContainer
import lt.trafik.app.R
import lt.trafik.app.data.ApiError
import lt.trafik.app.data.ApiResult
import lt.trafik.app.data.has
import lt.trafik.app.model.*
import lt.trafik.app.ui.components.*
import lt.trafik.app.ui.format.Fmt
import lt.trafik.app.ui.format.delayText

class StopViewModel(private val c: AppContainer) : ViewModel() {
    sealed interface UiState {
        data object Loading : UiState
        data object Offline : UiState
        data object Error : UiState
        data class Ready(val board: StopBoard, val routeChange: String?) : UiState
    }

    private val _s = MutableStateFlow<UiState>(UiState.Loading)
    val state: StateFlow<UiState> = _s.asStateFlow()
    private var routeChange: String? = null

    /** Refreshes every 15 s while the screen is visible (spec 4.1.2). */
    suspend fun poll(stopId: String) {
        if (FeatureFlags.tier3) {   // S-9: notice for this stop
            (c.api.changes(0) as? ApiResult.Success)?.value?.changes
                ?.firstOrNull { it.stopId == stopId }?.let { routeChange = it.description }
        }
        while (true) {
            when (val r = c.api.stopBoard(stopId)) {
                is ApiResult.Success -> _s.value = UiState.Ready(r.value.copy(departures = r.value.departures.sortedBy { it.time }), routeChange)
                is ApiResult.Failure -> if (_s.value !is UiState.Ready) _s.value = if (r.error == ApiError.OFFLINE) UiState.Offline else UiState.Error
            }
            delay(15_000)
        }
    }
}

/** Wireframe "Stop departures" (M-13). */
@Composable
fun StopDeparturesScreen(stopId: String, onBack: () -> Unit, onOpenLine: (String) -> Unit) {
    val c = LocalContainer.current
    val vm: StopViewModel = viewModel(key = "stop-$stopId", factory = AppViewModelFactory)
    val state by vm.state.collectAsStateWithLifecycle()
    val favs by c.store.favourites.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, stopId) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.poll(stopId) } }

    ScreenColumn {
        val ready = state as? StopViewModel.UiState.Ready
        ScreenTopBar(onBack = onBack, actions = {
            if (FeatureFlags.tier2 && ready != null) {
                val st = ready.board.stop
                FavouriteStar(favs.has(FavouriteType.STOP, st.id), { c.store.toggleFavourite(FavouriteType.STOP, st.name, st.id, Place(st.name, st.lat, st.lon, st.id)) })
            }
        })
        when (val s = state) {
            StopViewModel.UiState.Loading -> LoadingBox()
            StopViewModel.UiState.Offline -> CenteredMessage(stringResource(R.string.offline_planning))
            StopViewModel.UiState.Error -> CenteredMessage(stringResource(R.string.generic_error))
            is StopViewModel.UiState.Ready -> LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text(s.board.stop.name, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold) }
                if (!s.board.liveDataAvailable) item { InfoBanner(stringResource(R.string.live_unavailable)) }
                s.routeChange?.let { msg ->
                    item {
                        InfoBanner(msg) { StatusTag(stringResource(R.string.route_change_tag), filled = true) }   // Tier 3 (S-9)
                    }
                }
                item { SectionLabel(stringResource(R.string.stop_next_departures), Modifier.padding(top = 8.dp)) }
                if (s.board.departures.isEmpty()) item { Text(stringResource(R.string.stop_no_departures)) }
                items(s.board.departures, key = { it.tripId + it.scheduled }) { d -> DepartureRow(d) { onOpenLine(d.lineId) } }
            }
        }
    }
}

/** Line chip + direction + "Scheduled 09:36 · 3 min late" on the left; expected time + LIVE/SCHEDULED on the right. */
@Composable
private fun DepartureRow(d: Departure, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = onClick).padding(vertical = 8.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LineChip(d.lineNumber, Modifier.widthIn(min = 48.dp))
        Column(Modifier.weight(1f)) {
            Text(
                d.headsign + if (d.lineType == LineType.TROLLEYBUS) " · " + stringResource(R.string.trolleybus_suffix) else "",
                style = MaterialTheme.typography.titleMedium,
            )
            val parts = listOfNotNull(
                stringResource(R.string.dep_scheduled, Fmt.hhmm(d.scheduled)).takeIf { d.isRealtime },
                if (d.isRealtime) delayText(d.delay) else stringResource(R.string.dep_scheduled_only),
            )
            Text(parts.joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(Fmt.hhmm(d.time), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            LiveTag(d.isRealtime)
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
