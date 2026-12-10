package lt.trafik.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import lt.trafik.app.AppContainer
import lt.trafik.app.FeatureFlags
import lt.trafik.app.data.ApiError
import lt.trafik.app.data.ApiResult
import lt.trafik.app.data.has
import lt.trafik.app.device.LocationState
import lt.trafik.app.model.*
import lt.trafik.app.ride.RideStatus
import lt.trafik.app.util.normalized
import java.util.Locale

/*
 * One planning session shared by Search -> Journey options -> Journey details -> Select vehicle.
 * Scoped to the Activity (activityViewModel()), so state survives back navigation between those screens.
 */

sealed interface Endpoint {
    /** M-6 "My location": routed from exact device coordinates. */
    data object MyLocation : Endpoint
    /** A stop, address, place or map pin (M-7). */
    data class Chosen(val place: Place) : Endpoint
    /** M-15: start = live position of the known vehicle; cannot be changed. */
    data class OnVehicle(val vehicle: VehicleInfo) : Endpoint
}

enum class Field { FROM, TO }

sealed interface TimeSpec {
    data object DepartNow : TimeSpec
    data class DepartAt(val at: Instant) : TimeSpec
    data class ArriveBy(val at: Instant) : TimeSpec     // S-5 (Tier 2)
}

sealed interface SuggestState {
    data object Idle : SuggestState
    data object Loading : SuggestState
    data class Results(val items: List<SearchResult>) : SuggestState
    data object Empty : SuggestState
    data object Offline : SuggestState
    data object Error : SuggestState
}

sealed interface OptionsState {
    data object Idle : OptionsState
    data object Loading : OptionsState
    data class Success(val options: List<JourneyOption>) : OptionsState
    data object Empty : OptionsState
    data object Offline : OptionsState
    data object Error : OptionsState
}

data class PlannerUiState(
    /** null = nothing set yet, user must enter a start (M-9 when location is unavailable). */
    val from: Endpoint? = Endpoint.MyLocation,
    val to: Endpoint? = null,
    val time: TimeSpec = TimeSpec.DepartNow,
    val activeField: Field = Field.TO,
    val query: String = "",
    val suggestions: SuggestState = SuggestState.Idle,
    val options: OptionsState = OptionsState.Idle,
    val selected: JourneyOption? = null,
    /** Vehicle the user picked but whose ride has not started yet (waiting for a destination). */
    val pendingVehicle: VehicleInfo? = null,
)

enum class Origin { FAVOURITE, RECENT }

/** A local (favourite / recent) row shown before the server results (BF-01 step 2, S-3). */
data class SuggestionRow(
    val title: String,
    val type: SearchResultType?,           // null for JOURNEY favourites
    val origin: Origin,
    val result: SearchResult?,
    val favourite: Favourite? = null,
)

sealed interface PlannerEvent {
    data object OpenOptions : PlannerEvent
    data class OpenLine(val lineId: String) : PlannerEvent
}

class PlannerViewModel(private val c: AppContainer) : ViewModel() {
    private val _s = MutableStateFlow(PlannerUiState())
    val state: StateFlow<PlannerUiState> = _s.asStateFlow()

    private val _events = Channel<PlannerEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var searchJob: Job? = null
    private var planJob: Job? = null

    /** Favourites + recents, filtered by what is typed (S-2, S-3). Empty when Tier 2 is off. */
    val localRows: StateFlow<List<SuggestionRow>> =
        combine(c.store.favourites, c.store.recents, _s.map { it.query }.distinctUntilChanged()) { favs, recents, q ->
            if (!FeatureFlags.tier2) emptyList() else {
                val nq = q.normalized().trim()
                val f = favs.filter { nq.isEmpty() || it.name.normalized().contains(nq) }.take(6).map {
                    SuggestionRow(it.name, it.type.toResultType(), Origin.FAVOURITE, it.toResult(), it)
                }
                val r = recents.filter { nq.isEmpty() || it.text.normalized().contains(nq) }
                    .filterNot { rc -> favs.any { it.refId == rc.refId && it.place?.lat == rc.place?.lat && it.name == rc.text } }
                    .take(6).map { SuggestionRow(it.text, it.type, Origin.RECENT, SearchResult(it.type, it.text, null, it.refId, it.place)) }
                f + r
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ---------------- entering the planner ----------------

    /** Called when the user opens Search from Home. */
    fun startNewSearch() {
        val rideVehicle = c.ride.state.value.takeIf { it.status == RideStatus.ACTIVE }?.vehicle
        val vehicle = rideVehicle ?: _s.value.pendingVehicle
        val hasLocation = c.location.state.value is LocationState.Available
        searchJob?.cancel(); planJob?.cancel()
        _s.value = PlannerUiState(
            from = when { vehicle != null -> Endpoint.OnVehicle(vehicle); hasLocation -> Endpoint.MyLocation; else -> null },
            activeField = if (vehicle == null && !hasLocation) Field.FROM else Field.TO,
            pendingVehicle = _s.value.pendingVehicle,
        )
    }

    /** BF-02 step 4: vehicle chosen, now routing FROM it. */
    fun startFromVehicle(v: VehicleInfo) {
        _s.value = PlannerUiState(from = Endpoint.OnVehicle(v), activeField = Field.TO, pendingVehicle = v)
    }

    /** Selected journey is cleared when the user starts "I'm travelling" from Home. */
    fun clearJourney() { _s.update { it.copy(selected = null, pendingVehicle = null) } }

    fun setPendingVehicle(v: VehicleInfo) { _s.update { it.copy(pendingVehicle = v) } }

    fun rideStarted() { _s.value = PlannerUiState() }

    /** Leaving Search without planning. */
    fun cancel() {
        searchJob?.cancel(); planJob?.cancel()
        _s.update { PlannerUiState(pendingVehicle = null) }
    }

    // ---------------- typing + suggestions ----------------

    fun setActiveField(f: Field) {
        if (f == Field.FROM && _s.value.from is Endpoint.OnVehicle) return   // locked
        searchJob?.cancel()
        _s.update { it.copy(activeField = f, query = "", suggestions = SuggestState.Idle) }
    }

    fun onQueryChange(text: String) {
        _s.update { it.copy(query = text) }
        searchJob?.cancel()
        if (text.isBlank()) { _s.update { it.copy(suggestions = SuggestState.Idle) }; return }
        searchJob = viewModelScope.launch {
            delay(250)                                         // debounce; spec target: < 1 s total
            _s.update { it.copy(suggestions = SuggestState.Loading) }
            val lang = Locale.getDefault().language
            val next = when (val r = c.api.search(text.trim(), lang)) {
                is ApiResult.Success -> if (r.value.isEmpty()) SuggestState.Empty else SuggestState.Results(r.value)
                is ApiResult.Failure -> if (r.error == ApiError.OFFLINE) SuggestState.Offline else SuggestState.Error
            }
            _s.update { it.copy(suggestions = next) }
        }
    }

    // ---------------- choosing endpoints ----------------

    fun chooseRow(row: SuggestionRow) {
        val fav = row.favourite
        if (fav != null && fav.type == FavouriteType.JOURNEY) { openFavouriteJourney(fav); return }
        row.result?.let(::chooseResult)
    }

    fun chooseResult(r: SearchResult) {
        if (r.type == SearchResultType.LINE) {
            if (FeatureFlags.tier2) c.store.addRecent(r.name, r.type, r.refId, null)
            r.refId?.let { _events.trySend(PlannerEvent.OpenLine(it)) }
            return
        }
        val place = r.place ?: return
        if (FeatureFlags.tier2) c.store.addRecent(r.name, r.type, r.refId, place)
        setEndpoint(Endpoint.Chosen(place))
    }

    fun chooseMyLocation() = setEndpoint(Endpoint.MyLocation)

    /** M-7: exact coordinates of the pin. [label] is a display name only. */
    fun pinChosen(field: Field, point: LatLon, label: String) {
        _s.update { it.copy(activeField = field) }
        setEndpoint(Endpoint.Chosen(Place(label, point.lat, point.lon)))
    }

    private fun setEndpoint(ep: Endpoint) {
        searchJob?.cancel()
        _s.update {
            val s = it.copy(query = "", suggestions = SuggestState.Idle)
            if (s.activeField == Field.FROM) s.copy(from = ep) else s.copy(to = ep)
        }
        val s = _s.value
        when {
            s.from != null && s.to != null -> { plan(); _events.trySend(PlannerEvent.OpenOptions) }
            s.from == null -> _s.update { it.copy(activeField = Field.FROM) }
            else -> _s.update { it.copy(activeField = Field.TO) }
        }
    }

    fun swap() {
        val s = _s.value
        if (s.from is Endpoint.OnVehicle || s.to is Endpoint.OnVehicle) return
        _s.update { it.copy(from = s.to, to = s.from) }
    }

    fun setTime(t: TimeSpec) {
        _s.update { it.copy(time = t) }
        if (_s.value.from != null && _s.value.to != null) plan()
    }

    // ---------------- planning ----------------

    private fun Endpoint?.latLon(): LatLon? = when (this) {
        Endpoint.MyLocation -> (c.location.state.value as? LocationState.Available)?.point
        is Endpoint.Chosen -> place.point
        is Endpoint.OnVehicle -> LatLon(vehicle.vehicle.lat, vehicle.vehicle.lon)
        null -> null
    }

    fun plan() {
        val s = _s.value
        planJob?.cancel()
        planJob = viewModelScope.launch {
            if (!c.connectivity.online.value) { _s.update { it.copy(options = OptionsState.Offline) }; return@launch }
            val to = s.to.latLon()
            val fromEp = s.from
            val from = fromEp.latLon()
            if (to == null || from == null) {                  // My location lost -> ask for a start (M-9)
                _s.update { it.copy(from = if (fromEp is Endpoint.MyLocation) null else fromEp, options = OptionsState.Idle, activeField = Field.FROM) }
                return@launch
            }
            val now = Clock.System.now()
            val request = JourneyRequest(
                from = if (fromEp is Endpoint.OnVehicle) null else from,
                fromVehicleId = (fromEp as? Endpoint.OnVehicle)?.vehicle?.vehicle?.vehicleId,
                fromTripId = (fromEp as? Endpoint.OnVehicle)?.vehicle?.vehicle?.tripId,
                to = to,
                departAt = when (val t = s.time) { is TimeSpec.DepartAt -> t.at; is TimeSpec.ArriveBy -> null; else -> now },
                arriveBy = (s.time as? TimeSpec.ArriveBy)?.at,
            )
            _s.update { it.copy(options = OptionsState.Loading, selected = null) }
            val next = when (val r = c.api.plan(request)) {
                is ApiResult.Success -> if (r.value.isEmpty()) OptionsState.Empty else OptionsState.Success(
                    if (s.time is TimeSpec.ArriveBy) r.value.sortedByDescending { it.departure } else r.value.sortedBy { it.arrival })
                is ApiResult.Failure -> if (r.error == ApiError.OFFLINE) OptionsState.Offline else OptionsState.Error
            }
            _s.update { it.copy(options = next) }
        }
    }

    fun select(option: JourneyOption) { _s.update { it.copy(selected = option) } }

    // ---------------- favourites (S-1, Tier 2) ----------------

    fun toggleJourneyFavourite(name: String) {
        val s = _s.value
        val dest = (s.to as? Endpoint.Chosen)?.place ?: return
        val origin = (s.from as? Endpoint.Chosen)?.place?.let { "${it.lat},${it.lon}|${it.name}" }
        c.store.toggleFavourite(FavouriteType.JOURNEY, name, origin, dest)
    }

    fun canFavouriteJourney(): Boolean = _s.value.to is Endpoint.Chosen

    fun journeyIsFavourite(favs: List<Favourite>): Boolean {
        val s = _s.value
        val dest = (s.to as? Endpoint.Chosen)?.place ?: return false
        val origin = (s.from as? Endpoint.Chosen)?.place?.let { "${it.lat},${it.lon}|${it.name}" }
        return favs.has(FavouriteType.JOURNEY, origin, dest)
    }

    private fun openFavouriteJourney(f: Favourite) {
        val place = f.place ?: return
        val origin = f.refId?.split("|", limit = 2)?.let { parts ->
            val ll = parts[0].split(",")
            val lat = ll.getOrNull(0)?.toDoubleOrNull(); val lon = ll.getOrNull(1)?.toDoubleOrNull()
            if (lat != null && lon != null) Place(parts.getOrElse(1) { "" }, lat, lon) else null
        }
        val hasLocation = c.location.state.value is LocationState.Available
        _s.update {
            it.copy(
                to = Endpoint.Chosen(place),
                from = when { it.from is Endpoint.OnVehicle -> it.from; origin != null -> Endpoint.Chosen(origin); hasLocation -> Endpoint.MyLocation; else -> null },
                query = "", suggestions = SuggestState.Idle,
            )
        }
        if (_s.value.from != null) { plan(); _events.trySend(PlannerEvent.OpenOptions) } else _s.update { it.copy(activeField = Field.FROM) }
    }
}

private fun FavouriteType.toResultType(): SearchResultType? = when (this) {
    FavouriteType.STOP -> SearchResultType.STOP
    FavouriteType.LINE -> SearchResultType.LINE
    FavouriteType.PLACE -> SearchResultType.PLACE
    FavouriteType.JOURNEY -> null
}

private fun Favourite.toResult(): SearchResult? {
    val t = type.toResultType() ?: return null
    return SearchResult(t, name, null, refId, place)
}
