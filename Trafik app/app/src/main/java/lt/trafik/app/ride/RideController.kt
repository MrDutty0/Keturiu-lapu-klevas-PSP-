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

/** Next transfer of the guided journey ("NEXT TRANSFER" card). */
data class TransferInfo(
    val lineNumber: String,
    val departure: Instant,
    val stopName: String,
    val minutesToChange: Int,
    val walkMinutes: Int,
)

sealed interface RidePhase {
    /** Sitting on the vehicle: show next stop, stops left, upcoming stops. */
    data object OnVehicle : RidePhase

    /**
     * Between two vehicles: show walking directions to the next stop (BF-03 step 6).
     * When the next vehicle arrives the engine sets [proposedVehicle]; the UI asks
     * "Are you on line X now?" and calls confirmNextVehicle() / rejectNextVehicle().
     */
    data class Transfer(
        val walkToStop: String,
        val walkMinutes: Int,
        val nextLineNumber: String,
        val nextDeparture: Instant?,
        val proposedVehicle: VehicleInfo? = null,
    ) : RidePhase

    /** After the last vehicle: walking directions to the destination. Engine ends the ride itself afterwards. */
    data class FinalWalk(val destinationName: String, val walkMinutes: Int) : RidePhase
}

/** Things the user must notice. One at a time; each has a stable id so the UI reacts once per alert. */
sealed interface RideAlert {
    val id: String

    /** Vehicle left the stop before the exit stop (M-18). */
    data class GetOff(override val id: String, val stopName: String) : RideAlert

    /** M-16 / M-17. [options] may be empty ("no alternative found"): then show [nextDepartureOfPlannedLine]. */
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

    /** S-11 (Tier 2): alternative saving at least 3 minutes. */
    data class FasterAlternative(
        override val id: String,
        val minutesSaved: Int,
        val options: List<JourneyOption>,
    ) : RideAlert

    /** BF-03: user stayed on past the exit stop -> offer a new journey from the vehicle. */
    data class StayedPastExit(override val id: String) : RideAlert

    /** Tier 3 (S-8): assistance ended by itself. UI shows a notice; dismissAlert() then ends the session. */
    data class EndedAutomatically(override val id: String) : RideAlert
}

data class RideUiState(
    val status: RideStatus = RideStatus.IDLE,
    val vehicle: VehicleInfo? = null,
    /** false = unguided tracking: upcoming stops only, no get-off / transfer alerts (BF-02). */
    val guided: Boolean = false,
    val journey: JourneyOption? = null,
    val phase: RidePhase = RidePhase.OnVehicle,
    val nextStopName: String? = null,
    val stopsLeft: Int? = null,            // to the exit stop (guided) or end of line (unguided)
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

    /** Start in-ride assistance on [vehicle]. [journey] null = unguided tracking. */
    fun start(vehicle: VehicleInfo, journey: JourneyOption?)

    /** M-19: user taps End. Must work at any time and remove alerts/notification. */
    fun end()

    /** "Use selected journey" on the replan screen (M-17 / S-11): replace the planned journey. */
    fun useJourney(option: JourneyOption)

    /** "Keep current journey", closing a GET OFF banner, or acknowledging an auto-end notice. */
    fun dismissAlert(alertId: String)

    /** Transfer: user answered Yes / No to "Are you on line X now?". */
    fun confirmNextVehicle()
    fun rejectNextVehicle()
}
