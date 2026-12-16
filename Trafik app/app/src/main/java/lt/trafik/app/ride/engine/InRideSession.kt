package lt.trafik.app.ride.engine

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import lt.trafik.app.data.ApiResult
import lt.trafik.app.data.ServerApi
import lt.trafik.app.model.*
import lt.trafik.app.ride.RideAlert
import lt.trafik.app.ride.RidePhase
import kotlin.time.Duration

data class SessionSnapshot(
    val vehicle: VehicleInfo,
    val journey: JourneyOption?,
    val legIndex: Int = 0,
    val stops: List<RouteStop> = emptyList(),
    val lastPassed: Int = -1,
    val phase: RidePhase = RidePhase.OnVehicle,
    val alert: RideAlert? = null,
    val finished: Boolean = false,
) {
    val guided: Boolean get() = journey != null
    val currentLeg: Leg? get() = journey?.vehicleLegs?.getOrNull(legIndex)
    val exitIndex: Int? get() = if (guided && stops.size >= 2) stops.lastIndex else null
}

class InRideSession internal constructor(
    vehicle: VehicleInfo,
    journey: JourneyOption?,
    private val api: ServerApi,
    private val routes: RouteLoader,
    private val positions: PositionSource,
    private val transferWatch: TransferWatch,
    private val replan: ReplanAdvisor,
    private val getOffRule: GetOffRule,
    private val fasterPolicy: FasterAlternativePolicy,
    private val fasterAlternativesEnabled: Boolean,
    private val clock: Clock,
    private val config: RideConfig,
    parentScope: CoroutineScope,
) {
    private val job = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + job)

    private val _snapshot = MutableStateFlow(SessionSnapshot(vehicle, journey))
    val snapshot: StateFlow<SessionSnapshot> = _snapshot.asStateFlow()

    private var tracker: RideTracker? = null
    private var positionsJob: Job? = null
    private var boarding: Job? = null
    private var arrivedAtExit = false
    private val dismissed = mutableSetOf<String>()
    private val rejectedVehicles = mutableSetOf<String>()
    private var lastFasterSuggestion: Instant? = null

    fun start() {
        scope.launch {
            beginLeg(_snapshot.value.vehicle, legIndex = 0)
            followPositions()
            launch { every(config.vehiclePollInterval) { refreshVehicle() } }
            if (_snapshot.value.guided) launch { every(config.transferCheckInterval) { checkTransfer() } }
            if (_snapshot.value.guided && fasterAlternativesEnabled) launch { every(config.transferCheckInterval) { checkFaster() } }
        }
    }

    fun stop() = job.cancel()

    fun dismissAlert(alertId: String) {
        dismissed += alertId
        _snapshot.update { if (it.alert?.id == alertId) it.copy(alert = null) else it }
    }

    fun replaceJourney(option: JourneyOption) {
        val before = _snapshot.value
        val passedStopId = before.stops.getOrNull(before.lastPassed)?.id
        _snapshot.update { it.copy(journey = option, alert = null) }
        scope.launch { beginLeg(_snapshot.value.vehicle, legIndex = 0, resumeAfterStopId = passedStopId) }
    }

    fun confirmNextVehicle() {
        val proposed = (_snapshot.value.phase as? RidePhase.Transfer)?.proposedVehicle ?: return
        if (boarding?.isActive == true) return
        boarding = scope.launch {
            beginLeg(proposed, _snapshot.value.legIndex + 1)
            followPositions()
        }
    }

    fun rejectNextVehicle() {
        val phase = _snapshot.value.phase as? RidePhase.Transfer ?: return
        phase.proposedVehicle?.let { rejectedVehicles += it.vehicle.vehicleId }
        _snapshot.update { it.copy(phase = phase.copy(proposedVehicle = null)) }
    }

    private suspend fun beginLeg(vehicle: VehicleInfo, legIndex: Int, resumeAfterStopId: String? = null) {
        val leg = _snapshot.value.journey?.vehicleLegs?.getOrNull(legIndex)
        val stops = routes.stopsFor(vehicle, leg).orEmpty()
        val resumed = resumeAfterStopId?.let { id -> stops.indexOfFirst { it.id == id } } ?: -1
        val initialPassed = when {
            resumed >= 0 -> resumed
            leg == null && stops.size >= 2 -> 0
            else -> -1
        }
        tracker = if (stops.size >= 2) RideTracker(stops, config, initialPassed) else null
        arrivedAtExit = false
        _snapshot.update {
            it.copy(vehicle = vehicle, legIndex = legIndex, stops = stops, lastPassed = initialPassed,
                phase = RidePhase.OnVehicle, alert = null)
        }
    }

    private fun followPositions() {
        positionsJob?.cancel()
        val legIndex = _snapshot.value.legIndex
        positionsJob = scope.launch { positions.fixesForLeg(legIndex).collect(::onFix) }
    }

    private fun onFix(fix: GpsFix) {
        val t = tracker ?: return
        val snap = _snapshot.value
        val exit = snap.exitIndex
        if (exit != null && arrivedAtExit && !t.isAt(exit, fix) && (fix.speedMps ?: 0f) <= config.walkingMaxMps) {
            onLegCompleted(); return
        }
        val progress = t.onFix(fix)
        if (progress.ambiguous) return
        _snapshot.update { it.copy(lastPassed = progress.lastPassedIndex) }
        if (exit == null) return
        if (t.isAt(exit, fix)) arrivedAtExit = true
        getOffRule.check(snap.legIndex, progress.lastPassedIndex, exit, snap.stops[exit].name, fix.speedMps)?.let(::raise)
    }

    private fun onLegCompleted() {
        tracker = null
        arrivedAtExit = false
        positionsJob?.cancel()
        positionsJob = null
        val snap = _snapshot.value
        val journey = snap.journey ?: return
        val next = journey.vehicleLegs.getOrNull(snap.legIndex + 1)
        if (next == null) {
            val finalWalk = journey.legs.last().takeIf { it.mode == LegMode.WALK }
            _snapshot.update { it.copy(alert = null,
                phase = RidePhase.FinalWalk(journey.legs.last().to.name, finalWalk?.walkMinutes ?: 0)) }
            scope.launch {
                delay((finalWalk?.let { it.arrival - it.departure } ?: Duration.ZERO) / config.replaySpeedUp)
                _snapshot.update { it.copy(finished = true) }
            }
            return
        }
        val walk = journey.legs.getOrNull(journey.legs.indexOf(next) - 1)?.takeIf { it.mode == LegMode.WALK }
        _snapshot.update { it.copy(alert = null, phase = RidePhase.Transfer(
            walkToStop = next.from.name, walkMinutes = walk?.walkMinutes ?: 0,
            nextLineNumber = next.lineNumber.orEmpty(), nextDeparture = next.departure)) }
        scope.launch { watchForNextVehicle(next) }
    }

    private suspend fun watchForNextVehicle(next: Leg) {
        val number = next.lineNumber ?: return
        while (_snapshot.value.phase is RidePhase.Transfer) {
            val phase = _snapshot.value.phase as RidePhase.Transfer
            if (phase.proposedVehicle == null) {
                val vehicles = (api.vehiclesOnLine(number) as? ApiResult.Success)?.value.orEmpty()
                val candidate = vehicles
                    .filter { it.vehicle.vehicleId !in rejectedVehicles }
                    .filter { distanceM(LatLon(it.vehicle.lat, it.vehicle.lon), next.from.point) <= config.proposeVehicleWithinM }
                    .let { list -> list.firstOrNull { it.vehicle.tripId == next.tripId } ?: list.firstOrNull { it.headsign == next.headsign } }
                if (candidate != null) _snapshot.update { it.copy(phase = phase.copy(proposedVehicle = candidate)) }
            }
            delay(config.vehiclePollInterval)
        }
    }

    private suspend fun refreshVehicle() {
        if (_snapshot.value.phase !is RidePhase.OnVehicle) return
        val id = _snapshot.value.vehicle.vehicle.vehicleId
        (api.vehicle(id) as? ApiResult.Success)?.value?.let { v -> _snapshot.update { it.copy(vehicle = v) } }
    }

    private suspend fun checkTransfer() {
        val snap = _snapshot.value
        if (snap.phase !is RidePhase.OnVehicle) return
        val journey = snap.journey ?: return
        val risk = transferWatch.check(journey, snap.legIndex, snap.vehicle)
        if (risk != null) raise(risk)
        else _snapshot.update { if (it.alert is RideAlert.TransferAtRisk) it.copy(alert = null) else it }
    }

    private suspend fun checkFaster() {
        val snap = _snapshot.value
        val journey = snap.journey ?: return
        if (snap.phase !is RidePhase.OnVehicle || snap.alert != null) return
        val options = replan.optionsFromVehicle(snap.vehicle, journey.legs.last().to.point)
        val best = options.minByOrNull { it.arrival } ?: return
        val now = clock.now()
        if (!fasterPolicy.shouldSuggest(journey.arrival, best.arrival, lastFasterSuggestion, now)) return
        lastFasterSuggestion = now
        val saved = (journey.arrival - best.arrival).inWholeMinutes.toInt()
        raise(RideAlert.FasterAlternative("faster-${best.id}", saved, options.filter { it.arrival < journey.arrival }))
    }

    private fun raise(alert: RideAlert) {
        if (alert.id in dismissed) return
        _snapshot.update { s ->
            val current = s.alert
            if (current == null || alert.priority >= current.priority) s.copy(alert = alert) else s
        }
    }

    private suspend fun every(period: Duration, action: suspend () -> Unit) {
        while (currentCoroutineContext().isActive) {
            delay(period)
            runCatching { action() }
        }
    }
}

class InRideSessionFactory(
    private val api: ServerApi,
    private val routes: RouteLoader,
    private val positions: PositionSource,
    private val clock: Clock,
    private val config: RideConfig,
    private val fasterAlternativesEnabled: Boolean,
) {
    private val replan = ReplanAdvisor(api, clock)
    private val transferWatch = TransferWatch(api, TransferRiskEvaluator(config.boardingMargin), replan)
    private val getOffRule = GetOffRule(config.walkingMaxMps)
    private val fasterPolicy = FasterAlternativePolicy(config.fasterAltMinSaving, config.fasterAltInterval)

    fun create(vehicle: VehicleInfo, journey: JourneyOption?, scope: CoroutineScope) = InRideSession(
        vehicle, journey, api, routes, positions, transferWatch, replan, getOffRule, fasterPolicy,
        fasterAlternativesEnabled, clock, config, scope,
    )
}