package lt.trafik.app.ride.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import lt.trafik.app.model.*
import lt.trafik.app.ride.*
import kotlin.time.Duration.Companion.seconds

class EngineRideController(
    private val sessions: InRideSessionFactory,
    private val mapper: RideUiStateMapper,
    private val alerts: AlertDispatcher,
    private val scope: CoroutineScope,
) : RideController {

    private val _state = MutableStateFlow(RideUiState())
    override val state: StateFlow<RideUiState> = _state.asStateFlow()

    private var session: InRideSession? = null
    private var collector: Job? = null

    override fun start(vehicle: VehicleInfo, journey: JourneyOption?) {
        end()
        val s = sessions.create(vehicle, journey, scope)
        session = s
        collector = scope.launch {
            s.snapshot.collect { snap ->
                if (snap.finished) end()
                else _state.value = alerts.onState(mapper.map(snap))
            }
        }
        s.start()
    }

    override fun end() {
        session?.stop()
        collector?.cancel()
        session = null
        collector = null
        alerts.clear()
        _state.value = RideUiState()
    }

    override fun useJourney(option: JourneyOption) { session?.replaceJourney(option) }
    override fun dismissAlert(alertId: String) { session?.dismissAlert(alertId) }
    override fun confirmNextVehicle() { session?.confirmNextVehicle() }
    override fun rejectNextVehicle() { session?.rejectNextVehicle() }
}

class AlertDispatcher(
    private val notifier: RideNotifier,
    private val settings: StateFlow<Settings>,
) {
    private val notified = mutableSetOf<String>()

    fun onState(state: RideUiState): RideUiState {
        val allowed = state.alert?.takeIf { isEnabled(it) }
        if (allowed != null && notified.add(allowed.id)) notifier.alert(allowed)
        val shown = state.copy(alert = allowed)
        notifier.showOngoing(shown)
        return shown
    }

    fun clear() {
        notified.clear()
        notifier.clear()
    }

    private fun isEnabled(alert: RideAlert): Boolean = when (alert) {
        is RideAlert.GetOff, is RideAlert.StayedPastExit -> settings.value.getOffAlerts
        is RideAlert.TransferAtRisk, is RideAlert.FasterAlternative -> settings.value.transferWarnings
        is RideAlert.EndedAutomatically -> true
    }
}

class RideUiStateMapper(private val clock: Clock, private val config: RideConfig) {

    fun map(s: SessionSnapshot): RideUiState {
        val exit = s.exitIndex
        val times = stopTimes(s)
        val end = exit ?: s.stops.lastIndex
        return RideUiState(
            status = RideStatus.ACTIVE,
            vehicle = s.vehicle,
            guided = s.guided,
            journey = s.journey,
            phase = s.phase,
            nextStopName = s.stops.getOrNull(s.lastPassed + 1)?.name,
            stopsLeft = if (s.stops.isEmpty()) null else (end - s.lastPassed).coerceAtLeast(0),
            exitStopName = exit?.let { s.stops[it].name },
            etaAtExit = exit?.let { times[it] },
            stops = s.stops.mapIndexed { i, stop -> RideStop(stop.name, times[i], kindOf(i, s.lastPassed, exit)) },
            nextTransfer = nextTransfer(s),
            hasRealtime = s.vehicle.vehicle.delay != null && !s.vehicle.isStale,
            alert = s.alert,
        )
    }

    private fun kindOf(i: Int, lastPassed: Int, exit: Int?): RideStopKind = when {
        i <= lastPassed -> RideStopKind.PASSED
        i == exit -> RideStopKind.EXIT
        i == lastPassed + 1 -> RideStopKind.NEXT
        else -> RideStopKind.UPCOMING
    }

    private fun stopTimes(s: SessionSnapshot): List<Instant> {
        if (s.stops.isEmpty()) return emptyList()
        val cumulative = s.stops.runningFoldIndexed(0.0) { i, acc, stop ->
            if (i == 0) 0.0 else acc + distanceM(s.stops[i - 1].point, stop.point)
        }.drop(1)
        val leg = s.currentLeg
        if (leg != null) {
            val total = cumulative.last().coerceAtLeast(1.0)
            val delay = leg.unplannedDelay(s.vehicle.vehicle.delay)
            return cumulative.map { d -> leg.departure + (leg.arrival - leg.departure) * (d / total) + delay }
        }
        val now = clock.now()
        val here = cumulative.getOrElse(s.lastPassed.coerceAtLeast(0)) { 0.0 }
        return cumulative.map { d -> now + ((d - here).coerceAtLeast(0.0) / config.busSpeedMps).seconds }
    }

    private fun nextTransfer(s: SessionSnapshot): TransferInfo? {
        if (s.phase !is RidePhase.OnVehicle) return null
        val journey = s.journey ?: return null
        val current = s.currentLeg ?: return null
        val next = journey.vehicleLegs.getOrNull(s.legIndex + 1) ?: return null
        val walk = journey.legs.getOrNull(journey.legs.indexOf(next) - 1)?.takeIf { it.mode == LegMode.WALK }
        val arrival = current.arrival + current.unplannedDelay(s.vehicle.vehicle.delay)
        return TransferInfo(
            lineNumber = next.lineNumber.orEmpty(),
            departure = next.departure,
            stopName = next.from.name,
            minutesToChange = (next.departure - arrival).inWholeMinutes.toInt(),
            walkMinutes = walk?.walkMinutes ?: 0,
        )
    }
}