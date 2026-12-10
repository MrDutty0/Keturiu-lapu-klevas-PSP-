@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package lt.trafik.app.ui.home

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import lt.trafik.app.AppContainer
import lt.trafik.app.AppViewModelFactory
import lt.trafik.app.FeatureFlags
import lt.trafik.app.LocalContainer
import lt.trafik.app.R
import lt.trafik.app.data.ApiResult
import lt.trafik.app.device.LocationState
import lt.trafik.app.model.*
import lt.trafik.app.ride.RideStatus
import lt.trafik.app.ui.components.*
import lt.trafik.app.ui.format.Fmt
import lt.trafik.app.ui.format.title
import lt.trafik.app.ui.map.MapMarker
import lt.trafik.app.ui.map.TrafikMap
import lt.trafik.app.ui.theme.Ink
import lt.trafik.app.ui.tier3.AutoDetectDialog

/** Centre of Vilnius, used until the phone has a location. */
val VilniusCentre = LatLon(54.6872, 25.2797)

data class CameraTarget(val point: LatLon, val nonce: Int = 0)

class HomeViewModel(private val c: AppContainer) : androidx.lifecycle.ViewModel() {
    data class State(
        val vehicles: List<VehicleInfo> = emptyList(),
        val liveAvailable: Boolean = true,
        val nearby: List<NearbyStop> = emptyList(),
        val nearbyLoaded: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private val _target = MutableStateFlow(CameraTarget((c.location.state.value as? LocationState.Available)?.point ?: VilniusCentre))
    val target: StateFlow<CameraTarget> = _target.asStateFlow()
    private var camera: LatLon = _target.value.point
    private var centredOnce = c.location.state.value is LocationState.Available

    fun onCameraIdle(p: LatLon) { camera = p }

    fun recenter() {
        (c.location.state.value as? LocationState.Available)?.let { camera = it.point; _target.update { t -> CameraTarget(it.point, t.nonce + 1) } }
    }

    /** Runs only while Home is visible (repeatOnLifecycle STARTED). Refreshes every 10 s (M-11, spec 4.1.2). */
    suspend fun pollLoop() {
        while (true) {
            refresh()
            delay(10_000)
        }
    }

    private suspend fun refresh() = kotlinx.coroutines.coroutineScope {
        val loc = c.location.state.value as? LocationState.Available
        if (loc != null && !centredOnce) { centredOnce = true; camera = loc.point; _target.update { CameraTarget(loc.point, it.nonce + 1) } }
        val vehiclesJob: Job = launch {
            when (val r = c.api.nearbyVehicles(camera, 2000)) {
                is ApiResult.Success -> _state.update { it.copy(vehicles = r.value.vehicles.filterNot { v -> v.isStale }, liveAvailable = r.value.liveDataAvailable) }
                is ApiResult.Failure -> _state.update { it.copy(vehicles = it.vehicles.filterNot { v -> v.isStale }, liveAvailable = false) }
            }
        }
        if (FeatureFlags.tier2 && loc != null) launch {
            when (val r = c.api.nearestStops(loc.point)) {
                is ApiResult.Success -> _state.update { it.copy(nearby = r.value, nearbyLoaded = true) }
                is ApiResult.Failure -> _state.update { it.copy(nearbyLoaded = true) }
            }
        }
        vehiclesJob.join()
    }
}

@Composable
fun HomeScreen(
    onSearch: () -> Unit,
    onTravelling: () -> Unit,
    onOpenStop: (String) -> Unit,
    onSettings: () -> Unit,
    onReturnToRide: () -> Unit,
    onDetected: (VehicleInfo) -> Unit,
) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val vm: HomeViewModel = viewModel(factory = AppViewModelFactory)
    val state by vm.state.collectAsStateWithLifecycle()
    val target by vm.target.collectAsStateWithLifecycle()
    val loc by c.location.state.collectAsStateWithLifecycle()
    val ride by c.ride.state.collectAsStateWithLifecycle()
    val online by c.connectivity.online.collectAsStateWithLifecycle()
    val requestLocation = rememberRequestLocation()
    var showList by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.pollLoop() } }
    LaunchedEffect(loc) {
        if (loc is LocationState.PermissionNeeded && !c.store.locationPermissionAsked) {
            c.store.locationPermissionAsked = true
            requestLocation()
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            TrafikMap(
                Modifier.fillMaxSize(),
                cameraTarget = target.point, cameraKey = target.nonce,
                markers = state.vehicles.map { MapMarker(it.vehicle.vehicleId, LatLon(it.vehicle.lat, it.vehicle.lon), it.lineNumber) },
                userLocation = (loc as? LocationState.Available)?.point,
                onCameraIdle = vm::onCameraIdle,
            )
            // Search field (M-1): tapping opens the Search screen.
            Surface(
                onClick = onSearch, shape = CircleShape, shadowElevation = 4.dp,
                modifier = Modifier.statusBarsPadding().padding(16.dp).fillMaxWidth().heightIn(min = 56.dp),
            ) {
                Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Search, null)
                    Text(
                        stringResource(R.string.home_search_hint), Modifier.weight(1f).padding(horizontal = 12.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
                    )
                    if (FeatureFlags.tier2) Box {
                        IconButton({ menuOpen = true }) { Icon(Icons.Default.Menu, stringResource(R.string.home_menu)) }
                        DropdownMenu(menuOpen, { menuOpen = false }) {
                            DropdownMenuItem({ Text(stringResource(R.string.home_settings)) }, { menuOpen = false; onSettings() })
                        }
                    }
                }
            }
            // Map info also as a list (accessibility, spec 4.3.3)
            Surface(
                onClick = { showList = true }, shape = CircleShape, shadowElevation = 4.dp,
                modifier = Modifier.align(Alignment.BottomStart).padding(16.dp).heightIn(min = 48.dp),
            ) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.AutoMirrored.Filled.List, null)
                    Text(stringResource(R.string.home_list), fontWeight = FontWeight.Medium)
                }
            }
            SmallFloatingActionButton(
                onClick = vm::recenter, shape = CircleShape, containerColor = MaterialTheme.colorScheme.surface, contentColor = Ink,
                modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 28.dp, end = 16.dp),
            ) { Icon(Icons.Default.MyLocation, stringResource(R.string.home_recenter)) }
        }

        Surface(shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), shadowElevation = 8.dp) {
            Column(
                Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 16.dp).heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!online || !state.liveAvailable) InfoBanner(stringResource(R.string.live_unavailable))
                if (FeatureFlags.tier2) NearbySection(state, loc, onOpenStop, onEnableLocation = {
                    if (loc is LocationState.PermissionNeeded) requestLocation()
                    else ctx.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                })
                if (ride.status == RideStatus.ACTIVE) PrimaryButton(stringResource(R.string.back_to_ride), onReturnToRide)
                else SecondaryButton(stringResource(R.string.travelling_btn), onTravelling)
            }
        }
    }

    if (showList) ModalBottomSheet({ showList = false }) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.home_vehicles_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            state.vehicles.forEach { v ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LineChip(v.lineNumber)
                    Column {
                        Text(v.title(), fontWeight = FontWeight.Medium)
                        v.nextStopName?.let { Text(stringResource(R.string.next_stop_colon, it), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            if (state.vehicles.isEmpty()) Text(stringResource(R.string.select_none_nearby))
        }
    }

    // Tier 3: automatic detection (S-6/S-7)
    if (FeatureFlags.tier3) {
        val proposal by c.detector.proposal.collectAsStateWithLifecycle()
        proposal?.let { v -> AutoDetectDialog(v, onYes = { c.detector.confirm(); onDetected(v) }, onNo = { c.detector.reject() }) }
    }
}

@Composable
private fun NearbySection(state: HomeViewModel.State, loc: LocationState, onOpenStop: (String) -> Unit, onEnableLocation: () -> Unit) {
    SectionHeader(stringResource(R.string.home_nearby_title))
    when {
        loc !is LocationState.Available -> InfoBanner(stringResource(R.string.home_location_off)) {
            TextButton(onEnableLocation) { Text(stringResource(R.string.home_turn_on), color = Ink) }
        }
        !state.nearbyLoaded -> LoadingBox()
        state.nearby.isEmpty() -> Text(stringResource(R.string.home_no_nearby), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> state.nearby.take(3).forEach { n ->
            Column(Modifier.fillMaxWidth().clickable { onOpenStop(n.stop.id) }.heightIn(min = 48.dp).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(n.stop.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                    Text(stringResource(R.string.distance_m, n.distanceM), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        n.departures.take(3).forEach { d ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                LineChip(d.lineNumber)
                                Text(if (d.isRealtime) stringResource(R.string.min_short, Fmt.minutesUntil(d.time)) else Fmt.hhmm(d.time))
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    LiveTag(n.departures.any { it.isRealtime })
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
fun SectionHeader(text: String) = Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
