package lt.trafik.app.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lt.trafik.app.LocalContainer
import lt.trafik.app.R
import lt.trafik.app.activityViewModel
import lt.trafik.app.device.LocationState
import lt.trafik.app.model.SearchResult
import lt.trafik.app.model.SearchResultType
import lt.trafik.app.ui.components.*
import lt.trafik.app.ui.format.vehicleTitle
import lt.trafik.app.ui.theme.Ink

@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpenOptions: () -> Unit,
    onOpenLine: (String) -> Unit,
    onOpenStop: (String) -> Unit,
    onPickOnMap: (Field) -> Unit,
) {
    val c = LocalContainer.current
    val vm: PlannerViewModel = activityViewModel()
    val s by vm.state.collectAsStateWithLifecycle()
    val rows by vm.localRows.collectAsStateWithLifecycle()
    val loc by c.location.state.collectAsStateWithLifecycle()
    val online by c.connectivity.online.collectAsStateWithLifecycle()
    val requestLocation = rememberRequestLocation()

    LaunchedEffect(Unit) {
        vm.events.collect { e ->
            when (e) {
                PlannerEvent.OpenOptions -> onOpenOptions()
                is PlannerEvent.OpenLine -> onOpenLine(e.lineId)
            }
        }
    }
    val leave = { vm.cancel(); onBack() }
    BackHandler(onBack = leave)

    ScreenColumn {
        ScreenTopBar(onBack = leave)
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EndpointField(
                        label = stringResource(R.string.search_from), value = endpointLabel(s.from),
                        hint = stringResource(R.string.search_from_hint), active = s.activeField == Field.FROM,
                        locked = s.from is Endpoint.OnVehicle, query = s.query,
                        onQuery = vm::onQueryChange, onActivate = { vm.setActiveField(Field.FROM) },
                        leading = if (s.from is Endpoint.MyLocation) Icons.Default.MyLocation else Icons.Default.TripOrigin,
                    )
                    EndpointField(
                        label = stringResource(R.string.search_to), value = endpointLabel(s.to),
                        hint = stringResource(R.string.search_to_hint), active = s.activeField == Field.TO,
                        locked = false, query = s.query,
                        onQuery = vm::onQueryChange, onActivate = { vm.setActiveField(Field.TO) },
                        leading = Icons.Default.Place,
                    )
                }
                if (s.from !is Endpoint.OnVehicle) IconButton(vm::swap) { Icon(Icons.Default.SwapVert, stringResource(R.string.search_swap)) }
            }
            OutlinedButton(
                onClick = { onPickOnMap(s.activeField) }, shape = RoundedCornerShape(50),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Ink),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(Icons.Default.Place, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.search_choose_on_map))
            }
        }

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (s.from == null) item {
                InfoBanner(stringResource(R.string.search_location_unavailable)) {
                    if (loc is LocationState.PermissionNeeded) TextButton(requestLocation) { Text(stringResource(R.string.search_allow_location), color = Ink) }
                }
            }
            if (!online) item { InfoBanner(stringResource(R.string.offline_planning)) }

            // "My location" can be start or destination (M-6)
            if (s.query.isBlank() && s.from !is Endpoint.OnVehicle || s.activeField == Field.TO) item {
                SuggestionLine(
                    icon = Icons.Default.MyLocation, title = stringResource(R.string.my_location), subtitle = null, typeLabel = null,
                    onClick = { if (loc is LocationState.Available) vm.chooseMyLocation() else requestLocation() },
                )
            }

            if (rows.isNotEmpty()) {
                item { SectionLabel(stringResource(R.string.search_recent_fav), Modifier.padding(top = 12.dp, bottom = 4.dp)) }
                items(rows) { row ->
                    SuggestionLine(
                        icon = if (row.origin == Origin.FAVOURITE) Icons.Default.Star else Icons.Default.History,
                        title = row.title,
                        subtitle = stringResource(if (row.origin == Origin.FAVOURITE) R.string.search_favourite else R.string.search_recent),
                        typeLabel = typeLabel(row.type),
                        onClick = { vm.chooseRow(row) },
                        onDepartures = row.result?.takeIf { it.type == SearchResultType.STOP }?.refId?.let { id -> { onOpenStop(id) } },
                    )
                }
            }

            if (s.query.isNotBlank()) {
                item { SectionLabel(stringResource(R.string.search_results), Modifier.padding(top = 12.dp, bottom = 4.dp)) }
                when (val sg = s.suggestions) {
                    SuggestState.Idle, SuggestState.Loading -> item { LoadingBox() }
                    SuggestState.Empty -> item { CenteredMessage(stringResource(R.string.search_no_results)) }
                    SuggestState.Offline -> item { CenteredMessage(stringResource(R.string.offline_planning)) }
                    SuggestState.Error -> item { CenteredMessage(stringResource(R.string.generic_error)) }
                    is SuggestState.Results -> items(sg.items) { r: SearchResult ->
                        SuggestionLine(
                            icon = iconFor(r.type), title = r.name, subtitle = r.subtitle, typeLabel = typeLabel(r.type),
                            onClick = { vm.chooseResult(r) },
                            onDepartures = if (r.type == SearchResultType.STOP) r.refId?.let { id -> { onOpenStop(id) } } else null,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun endpointLabel(e: Endpoint?): String? = when (e) {
    null -> null
    Endpoint.MyLocation -> stringResource(R.string.my_location)
    is Endpoint.Chosen -> e.place.name
    is Endpoint.OnVehicle -> stringResource(R.string.search_on_vehicle, vehicleTitle(e.vehicle.lineNumber, e.vehicle.lineType, e.vehicle.headsign))
}

@Composable
private fun typeLabel(t: SearchResultType?): String = when (t) {
    SearchResultType.STOP -> stringResource(R.string.type_stop)
    SearchResultType.LINE -> stringResource(R.string.type_line)
    SearchResultType.ADDRESS -> stringResource(R.string.type_address)
    SearchResultType.PLACE -> stringResource(R.string.type_place)
    null -> stringResource(R.string.type_journey)
}

private fun iconFor(t: SearchResultType): ImageVector = when (t) {
    SearchResultType.STOP -> Icons.Default.DirectionsBus
    SearchResultType.LINE -> Icons.Default.DirectionsBus
    else -> Icons.Default.Place
}

/** Inactive: grey tappable row. Active: text field that receives the typing. */
@Composable
private fun EndpointField(
    label: String, value: String?, hint: String, active: Boolean, locked: Boolean,
    query: String, onQuery: (String) -> Unit, onActivate: () -> Unit, leading: ImageVector,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(active) { if (active && !locked) runCatching { focus.requestFocus() } }
    if (active && !locked) {
        OutlinedTextField(
            value = query, onValueChange = onQuery, singleLine = true,
            label = { Text(label) }, placeholder = { Text(value ?: hint) },
            leadingIcon = { Icon(leading, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton({ onQuery("") }) { Icon(Icons.Default.Close, stringResource(R.string.search_clear)) } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
    } else {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                .then(if (locked) Modifier else Modifier.clickable(onClick = onActivate)).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(leading, null)
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value ?: hint, style = MaterialTheme.typography.bodyLarge, color = if (value == null) MaterialTheme.colorScheme.onSurfaceVariant else Ink)
            }
            if (locked) Icon(Icons.Default.Lock, null)
        }
    }
}

@Composable
private fun SuggestionLine(
    icon: ImageVector, title: String, subtitle: String?, typeLabel: String?,
    onClick: () -> Unit, onDepartures: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, null)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        if (typeLabel != null) Text(typeLabel, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Medium)
        if (onDepartures != null) IconButton(onDepartures) { Icon(Icons.Default.Schedule, stringResource(R.string.search_open_departures)) }
    }
}
