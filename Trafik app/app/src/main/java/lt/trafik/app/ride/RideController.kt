package lt.trafik.app.ride

import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.Instant
import lt.trafik.app.model.JourneyOption
import lt.trafik.app.model.VehicleInfo

/*
 * ============================ SEAM TO THE IN-RIDE ENGINE ============================
 * The UI never touches GPS or timers. It shows [RideUiState] and calls [RideController].
 * Engine owner: implement RideController by wrapping InRideSession / RideTracker /
 * ReplanAdvisor / AlertDispatcher (spec Figure 2) and map their state into RideUiState.
 * Then set USE_FAKE_RIDE=false in app/build.gradle.kts. FakeRideController is a working
 * example of every state the screens can show.
 */

enum class RideStatus { IDLE, ACTIVE }

enum class RideStopKind { PASSED, NEXT, UPCOMING, EXIT }

data class RideStop(val name: String, val time: Instant, val kind: RideStopKind)


data class TransferInfo(
    val lineNumber: String,
    val departure: Instant,
    val stopName: String,
    val minutesToChange: Int,
    val walkMinutes: Int,
)

sealed interface RidePhase {

    data object OnVehicle : RidePhase

    data class Transfer(
        val walkToStop: String,
        val walkMinutes: Int,
        val nextLineNumber: String,
        val nextDeparture: Instant?,
        val proposedVehicle: VehicleInfo? = null,
    ) : RidePhase
    data class FinalWalk(val destinationName: String, val walkMinutes: Int) : RidePhase
}

sealed interface RideAlert {
    val id: String

    data class GetOff(override val id: String, val stopName: String) : RideAlert

    data class TransferAtRisk(
        override val id: String,
        val lateLineNumber: String,
        val delayMinutes: Int,
        val missLineNumber: String,
        val missDeparture: Instant,
        val atStopName: String,
        val options: List<JourneyOption>,
        val nextDepartureOfPlannedLine: Instant?,
    ) : RideAlert

    data class FasterAlternative(
        override val id: String,
        val minutesSaved: Int,
        val options: List<JourneyOption>,
    ) : RideAlert

    data class StayedPastExit(override val id: String) : RideAlert

    data class EndedAutomatically(override val id: String) : RideAlert
}

data class RideUiState(
    val status: RideStatus = RideStatus.IDLE,
    val vehicle: VehicleInfo? = null,
    val guided: Boolean = false,
    val journey: JourneyOption? = null,
    val phase: RidePhase = RidePhase.OnVehicle,
    val nextStopName: String? = null,
    val stopsLeft: Int? = null,            
    val exitStopName: String? = null,
    val etaAtExit: Instant? = null,
    val stops: List<RideStop> = emptyList(),
    val nextTransfer: TransferInfo? = null,
    /** false = no real-time data: times are scheduled and no transfer warnings are given. */
    val hasRealtime: Boolean = true,
    val alert: RideAlert? = null,
)

interface RideController {
    val state: StateFlow<RideUiState>

    fun start(vehicle: VehicleInfo, journey: JourneyOption?)

    fun end()

    fun useJourney(option: JourneyOption)

    fun dismissAlert(alertId: String)

    fun confirmNextVehicle()
    fun rejectNextVehicle()
}
