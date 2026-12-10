package lt.trafik.app.ui.ride

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import lt.trafik.app.AppContainer
import lt.trafik.app.AppViewModelFactory
import lt.trafik.app.LocalContainer
import lt.trafik.app.R
import lt.trafik.app.activityViewModel
import lt.trafik.app.data.ApiError
import lt.trafik.app.data.ApiResult
import lt.trafik.app.device.LocationState
import lt.trafik.app.model.*
import lt.trafik.app.ui.components.*
import lt.trafik.app.ui.format.title
import lt.trafik.app.ui.search.PlannerViewModel
import lt.trafik.app.ui.theme.Ink

class SelectVehicleViewModel(private val c: AppContainer) : ViewModel() {
    sealed interface ListState {
        data object Loading : ListState
        data object NoLocation : ListState
        data object Offline : ListState
        data object Error : ListState
        data class Ok(val items: List<VehicleInfo>) : ListState
    }

    private val _nearby = MutableStateFlow<ListState>(ListState.Loading)
    val nearby: StateFlow<ListState> = _nearby.asStateFlow()
    private val _byLine = MutableStateFlow<ListState?>(null)
    val byLine: StateFlow<ListState?> = _byLine.asStateFlow()

    /** M-14: closest vehicles first. No location -> user types the line number instead (M-9 variant). */
    fun loadNearby() = viewModelScope.launch {
        val loc = c.location.state.value as? LocationState.Available
        if (loc == null) { _nearby.value = ListState.NoLocation; return@launch }
        _nearby.value = when (val r = c.api.nearbyVehicles(loc.point, 1500)) {
            is ApiResult.Success -> ListState.Ok(r.value.vehicles.sortedBy { it.distanceM ?: Int.MAX_VALUE })
            is ApiResult.Failure -> if (r.error == ApiError.OFFLINE) ListState.Offline else ListState.Error
        }
    }

    fun searchLine(number: String) = viewModelScope.launch {
        if (number.isBlank()) { _byLine.value = null; return@launch }
        _byLine.value = ListState.Loading
        _byLine.value = when (val r = c.api.vehiclesOnLine(number.trim())) {
            is ApiResult.Success -> ListState.Ok(r.value)
            is ApiResult.Failure -> if (r.error == ApiError.OFFLINE) ListState.Offline else ListState.Error
        }
    }
}

private sealed interface VehicleDialog {
    data object NoLivePosition : VehicleDialog
    data class AskDestination(val v: VehicleInfo) : VehicleDialog
    data class Mismatch(val v: VehicleInfo) : VehicleDialog
}

/** BF-02 manual flow. Wireframe "Select vehicle". */
@Composable
fun SelectVehicleScreen(
    withJourney: Boolean,
    preselect: Boolean,
    onClose: () -> Unit,
    onRideStarted: () -> Unit,
    onPlanFromVehicle: () -> Unit,
) {
    val c = LocalContainer.current
    val vm: SelectVehicleViewModel = viewModel(factory = AppViewModelFactory)
    val planner: PlannerViewModel = activityViewModel()
    val nearby by vm.nearby.collectAsStateWithLifecycle()
    val byLine by vm.byLine.collectAsStateWithLifecycle()
    var line by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf<VehicleDialog?>(null) }

    fun start(v: VehicleInfo, journey: JourneyOption?) { c.ride.start(v, journey); planner.rideStarted(); onRideStarted() }

    fun onVehicle(v: VehicleInfo) {
        if (v.isStale) { dialog = VehicleDialog.NoLivePosition; return }     // BF-02: no live position -> do not start
        val journey = if (withJourney) planner.state.value.selected else null
        dialog = when {
            journey == null -> VehicleDialog.AskDestination(v)
            journey.usesVehicle(v) -> { start(v, journey); null }
            else -> VehicleDialog.Mismatch(v)
        }
    }

    LaunchedEffect(Unit) {
        vm.loadNearby()
        if (preselect) planner.state.value.pendingVehicle?.let { dialog = VehicleDialog.AskDestination(it) }   // Tier 3 detection
    }

    ScreenColumn {
        ScreenTopBar(onBack = onClose, closeIcon = true)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Text(stringResource(R.string.travelling_btn), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.select_subtitle), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 16.dp))
            }
            item { SectionLabel(stringResource(R.string.select_closest), Modifier.padding(bottom = 4.dp)) }
            when (val n = nearby) {
                SelectVehicleViewModel.ListState.Loading -> item { LoadingBox() }
                SelectVehicleViewModel.ListState.NoLocation -> item { InfoBanner(stringResource(R.string.select_no_location)) }
                SelectVehicleViewModel.ListState.Offline -> item { InfoBanner(stringResource(R.string.offline_planning)) }
                SelectVehicleViewModel.ListState.Error -> item { InfoBanner(stringResource(R.string.generic_error)) }
                is SelectVehicleViewModel.ListState.Ok ->
                    if (n.items.isEmpty()) item { Text(stringResource(R.string.select_none_nearby)) }
                    else items(n.items, key = { it.vehicle.vehicleId }) { VehicleRow(it, ::onVehicle) }
            }
            item {
                SectionLabel(stringResource(R.string.select_not_listed), Modifier.padding(top = 20.dp, bottom = 4.dp))
                OutlinedTextField(
                    value = line, onValueChange = { line = it; if (it.isBlank()) vm.searchLine("") },
                    placeholder = { Text(stringResource(R.string.select_enter_line)) },
                    leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { vm.searchLine(line) }),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
                )
            }
            when (val b = byLine) {
                null -> {}
                SelectVehicleViewModel.ListState.Loading -> item { LoadingBox() }
                SelectVehicleViewModel.ListState.Offline -> item { InfoBanner(stringResource(R.string.offline_planning)) }
                SelectVehicleViewModel.ListState.NoLocation, SelectVehicleViewModel.ListState.Error -> item { InfoBanner(stringResource(R.string.generic_error)) }
                is SelectVehicleViewModel.ListState.Ok ->
                    if (b.items.isEmpty()) item { Text(stringResource(R.string.select_none_on_line), Modifier.padding(top = 8.dp)) }
                    else {
                        // "select the vehicle by its direction and next stop": grouped by direction
                        b.items.groupBy { it.headsign }.forEach { (dir, list) ->
                            item { Text(dir, Modifier.padding(top = 12.dp), fontWeight = FontWeight.Bold) }
                            items(list, key = { "l-" + it.vehicle.vehicleId }) { VehicleRow(it, ::onVehicle) }
                        }
                    }
            }
        }
    }

    when (val d = dialog) {
        null -> {}
        VehicleDialog.NoLivePosition -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.select_no_live_title)) },
            text = { Text(stringResource(R.string.select_no_live_body)) },
            confirmButton = { TextButton({ dialog = null }) { Text(stringResource(R.string.ok), color = Ink) } },
        )
        is VehicleDialog.AskDestination -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.select_dest_title)) },
            text = { Text(stringResource(R.string.select_dest_body)) },
            confirmButton = { TextButton({ dialog = null; planner.startFromVehicle(d.v); onPlanFromVehicle() }) { Text(stringResource(R.string.select_dest_choose), color = Ink) } },
            dismissButton = { TextButton({ dialog = null; start(d.v, null) }) { Text(stringResource(R.string.select_dest_skip), color = Ink) } },
        )
        is VehicleDialog.Mismatch -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.select_mismatch_title)) },
            text = { Text(stringResource(R.string.select_mismatch_body)) },
            confirmButton = { TextButton({ dialog = null; planner.startFromVehicle(d.v); onPlanFromVehicle() }) { Text(stringResource(R.string.select_plan_new), color = Ink) } },
            dismissButton = { TextButton({ dialog = null; start(d.v, null) }) { Text(stringResource(R.string.select_dest_skip), color = Ink) } },
        )
    }
}

@Composable
private fun VehicleRow(v: VehicleInfo, onClick: (VehicleInfo) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable { onClick(v) }.padding(vertical = 8.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LineChip(v.lineNumber, Modifier.widthIn(min = 48.dp))
        Column(Modifier.weight(1f)) {
            Text(v.title(), style = MaterialTheme.typography.titleMedium)
            v.nextStopName?.let { Text(stringResource(R.string.next_stop_colon, it), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
