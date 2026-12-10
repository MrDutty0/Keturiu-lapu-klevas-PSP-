@file:OptIn(ExperimentalLayoutApi::class)

package lt.trafik.app.ui.lines

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.toLocalDateTime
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
import lt.trafik.app.ui.theme.Ink
import java.util.Locale
import androidx.compose.runtime.saveable.rememberSaveable
class LineViewModel(private val c: AppContainer) : ViewModel() {
    sealed interface UiState {
        data object Loading : UiState
        data object Offline : UiState
        data object Error : UiState
        data class Ready(val details: LineDetails) : UiState
    }

    private val _s = MutableStateFlow<UiState>(UiState.Loading)
    val state: StateFlow<UiState> = _s.asStateFlow()
    private var loadedFor: String? = null

    fun load(lineId: String) {
        if (loadedFor == lineId && _s.value is UiState.Ready) return
        loadedFor = lineId
        _s.value = UiState.Loading
        viewModelScope.launch {
            _s.value = when (val r = c.api.lineDetails(lineId)) {
                is ApiResult.Success -> UiState.Ready(r.value)
                is ApiResult.Failure -> if (r.error == ApiError.OFFLINE) UiState.Offline else UiState.Error
            }
        }
    }
}

/** Wireframe "Line" (M-3): direction switch, ordered stops, today's departures from the FIRST stop only. */
@Composable
fun LineScreen(lineId: String, onBack: () -> Unit, onOpenStop: (String) -> Unit) {
    val c = LocalContainer.current
    val vm: LineViewModel = viewModel(key = "line-$lineId", factory = AppViewModelFactory)
    val state by vm.state.collectAsStateWithLifecycle()
    val favs by c.store.favourites.collectAsStateWithLifecycle()
    LaunchedEffect(lineId) { vm.load(lineId) }

    ScreenColumn {
        val ready = state as? LineViewModel.UiState.Ready
        ScreenTopBar(onBack = onBack, actions = {
            if (FeatureFlags.tier2 && ready != null) {
                val l = ready.details.line
                FavouriteStar(favs.has(FavouriteType.LINE, l.id), { c.store.toggleFavourite(FavouriteType.LINE, l.number, l.id) })
            }
        })
        when (val s = state) {
            LineViewModel.UiState.Loading -> LoadingBox()
            LineViewModel.UiState.Offline -> CenteredMessage(stringResource(R.string.offline_planning))
            LineViewModel.UiState.Error -> CenteredMessage(stringResource(R.string.generic_error), action = { SecondaryButton(stringResource(R.string.retry), { vm.load(lineId) }) })
            is LineViewModel.UiState.Ready -> LineContent(s.details, onOpenStop)
        }
    }
}

@Composable
private fun LineContent(d: LineDetails, onOpenStop: (String) -> Unit) {
    var dirIndex by rememberSaveable { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val dir = d.directions.getOrNull(dirIndex) ?: return

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LineChip(d.line.number)
            Text(
                stringResource(if (d.line.type == LineType.BUS) R.string.line_title_bus else R.string.line_title_trolleybus, d.line.number),
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
            )
        }
        // direction switch: selected one carries a check mark (not colour alone)
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(4.dp)) {
            d.directions.forEachIndexed { i, dd ->
                val sel = i == dirIndex
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp))
                        .then(if (sel) Modifier.background(Color.White).border(2.dp, Ink, RoundedCornerShape(16.dp)) else Modifier)
                        .clickable { dirIndex = i; expanded = false },
                    contentAlignment = Alignment.Center,
                ) { Text((if (sel) "✓ " else "") + dd.headsign, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) }
            }
        }

        SectionLabel(stringResource(R.string.line_stops))
        val stops = dir.stops
        val collapsedHead = 5
        val shown: List<Stop?> = if (expanded || stops.size <= collapsedHead + 2) stops else stops.take(collapsedHead) + listOf(null) + stops.last()
        Column {
            shown.forEach { st ->
                if (st == null) {
                    val hidden = stops.size - collapsedHead - 1
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { expanded = true }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(14.dp).border(2.dp, Color(0xFFBDBDBD), CircleShape))
                        Text(
                            LocalContext.current.resources.getQuantityString(R.plurals.line_more_stops, hidden, hidden),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    val terminal = st == stops.first() || st == stops.last()
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onOpenStop(st.id) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(14.dp).then(if (terminal) Modifier.background(Ink, CircleShape) else Modifier.border(2.dp, Ink, CircleShape)))
                        Text(st.name, style = MaterialTheme.typography.titleMedium, fontWeight = if (terminal) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(stringResource(R.string.line_departures_from, stops.firstOrNull()?.name ?: ""), Modifier.weight(1f))
            StatusTag(stringResource(R.string.line_today))
        }
        // grouped by hour: "09   06 18 30 42 54"
        val byHour = dir.departuresFromFirstStop.map { it.toLocalDateTime(Fmt.zone) }.groupBy { it.hour }
        Column {
            byHour.forEach { (hour, times) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(String.format(Locale.ROOT, "%02d", hour), Modifier.width(32.dp), fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        times.forEach { Text(String.format(Locale.ROOT, "%02d", it.minute)) }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
