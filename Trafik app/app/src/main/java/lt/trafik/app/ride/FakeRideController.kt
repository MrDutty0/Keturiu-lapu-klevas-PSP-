package lt.trafik.app.ride

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import lt.trafik.app.data.DemoData
import lt.trafik.app.model.JourneyOption
import lt.trafik.app.model.VehicleInfo
import kotlin.time.Duration.Companion.minutes

/**
 * Simulated ride so every screen state can be seen without GPS or server.
 * One tick = one stop (every 5 s). Guided ride: stop 2 -> TRANSFER AT RISK, stop 4 -> GET OFF,
 * then transfer walk -> "Are you on line 35?" -> second bus -> final walk -> ends.
 * Unguided ride: stops advance, no alerts, ends only on End.
 */
class FakeRideController(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    private val tickMs: Long = 5_000,
) : RideController {

    private val _state = MutableStateFlow(RideUiState())
    override val state: StateFlow<RideUiState> = _state.asStateFlow()
    private var job: Job? = null

    private val leg1 = listOf("Katedros a.", "Žaliasis tiltas", "Šeimyniškių g.", "Tuskulėnų g.", "Kalvarijų turgus")
    private val leg2 = listOf("Kalvarijų turgus", "Tuskulėnų g.", "Žalgirio g.", "Didlaukio g. 1", "Didlaukio g.")
    private var proposed: VehicleInfo? = null

    private fun stopsFor(names: List<String>, passed: Int, base: Instant, exitIndex: Int?): List<RideStop> =
        names.mapIndexed { i, n ->
            val kind = when {
                i <= passed -> RideStopKind.PASSED
                i == exitIndex -> RideStopKind.EXIT
                i == passed + 1 -> RideStopKind.NEXT
                else -> RideStopKind.UPCOMING
            }
            RideStop(n, base + (i * 2).minutes, kind)
        }

    private fun riding(v: VehicleInfo, names: List<String>, passed: Int, guided: Boolean, journey: JourneyOption?, second: Boolean): RideUiState {
        val now = Clock.System.now()
        val exit = names.lastIndex
        val stops = stopsFor(names, passed, now - (passed * 2).minutes, if (guided) exit else null)
        return RideUiState(
            status = RideStatus.ACTIVE, vehicle = v, guided = guided, journey = journey, phase = RidePhase.OnVehicle,
            nextStopName = names.getOrNull(passed + 1), stopsLeft = if (guided) exit - passed else names.lastIndex - passed,
            exitStopName = if (guided) names[exit] else null,
            etaAtExit = if (guided) stops[exit].time else null,
            stops = stops,
            nextTransfer = if (guided && !second && (journey?.legs?.count { it.mode.name != "WALK" } ?: 0) > 1)
                TransferInfo("35", now + 8.minutes, "Kalvarijų turgus", 3, 1) else null,
            hasRealtime = true,
        )
    }

    override fun start(vehicle: VehicleInfo, journey: JourneyOption?) {
        job?.cancel()
        val guided = journey != null
        _state.value = riding(vehicle, leg1, 0, guided, journey, false)
        job = scope.launch {
            var passed = 0
            var riskShown = false
            while (passed < leg1.lastIndex) {
                delay(tickMs)
                passed++
                var s = riding(vehicle, leg1, passed, guided, journey, false)
                if (guided && passed == 2 && !riskShown) {
                    riskShown = true
                    s = s.copy(alert = RideAlert.TransferAtRisk(
                        "risk-1", "3G", 3, "35", Clock.System.now() + 8.minutes, "Kalvarijų turgus",
                        DemoData.riskOptions(Clock.System.now()), Clock.System.now() + 15.minutes))
                } else if (guided && passed == leg1.lastIndex - 1) {
                    s = s.copy(alert = RideAlert.GetOff("getoff-1", leg1.last()))
                }
                _state.value = s
            }
            if (!guided) return@launch               // unguided: runs until the user taps End
            delay(tickMs)
            _state.value = _state.value.copy(
                alert = null,
                phase = RidePhase.Transfer("Kalvarijų turgus", 1, "35", Clock.System.now() + 3.minutes),
                nextStopName = null, stopsLeft = null, nextTransfer = null)
            delay(tickMs)
            proposed = DemoData.vehicles(Clock.System.now()).first { it.lineNumber == "35" }
            (_state.value.phase as? RidePhase.Transfer)?.let { _state.value = _state.value.copy(phase = it.copy(proposedVehicle = proposed)) }
        }
    }

    override fun confirmNextVehicle() {
        val v = proposed ?: return
        proposed = null
        job?.cancel()
        val journey = _state.value.journey
        _state.value = riding(v, leg2, 0, true, journey, true)
        job = scope.launch {
            var passed = 0
            while (passed < leg2.lastIndex) {
                delay(tickMs); passed++
                _state.value = riding(v, leg2, passed, true, journey, true).let {
                    if (passed == leg2.lastIndex - 1) it.copy(alert = RideAlert.GetOff("getoff-2", leg2.last())) else it
                }
            }
            delay(tickMs)
            _state.value = _state.value.copy(alert = null, phase = RidePhase.FinalWalk("Didlaukio g. 47", 2))
            delay(tickMs * 2)
            end()
        }
    }

    override fun rejectNextVehicle() {
        (_state.value.phase as? RidePhase.Transfer)?.let { _state.value = _state.value.copy(phase = it.copy(proposedVehicle = null)) }
    }

    override fun useJourney(option: JourneyOption) {
        _state.value = _state.value.copy(journey = option, alert = null)
    }

    override fun dismissAlert(alertId: String) {
        if (_state.value.alert?.id == alertId) _state.value = _state.value.copy(alert = null)
    }

    override fun end() {
        job?.cancel()
        proposed = null
        _state.value = RideUiState()
    }
}
