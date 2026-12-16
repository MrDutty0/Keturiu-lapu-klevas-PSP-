package lt.trafik.app.ride.engine

import kotlinx.datetime.Instant
import lt.trafik.app.model.LatLon
import lt.trafik.app.model.Leg
import lt.trafik.app.model.VehicleInfo
import lt.trafik.app.ride.RideAlert
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

data class TransferCheck(val atRisk: Boolean, val slack: Duration)

class TransferRiskEvaluator(private val boardingMargin: Duration) {
    fun evaluate(arrivalAtTransferStop: Instant, walk: Duration, nextDeparture: Instant): TransferCheck {
        val readyAt = arrivalAtTransferStop + walk + boardingMargin
        val slack = nextDeparture - readyAt
        return TransferCheck(atRisk = slack.isNegative(), slack = slack)
    }
}

class GetOffRule(private val walkingMaxMps: Float) {
    fun check(legIndex: Int, lastPassed: Int, exitIndex: Int, exitStopName: String, speedMps: Float?): RideAlert? = when {
        lastPassed >= exitIndex && (speedMps ?: 0f) > walkingMaxMps -> RideAlert.StayedPastExit("stayed-$legIndex")
        lastPassed == exitIndex - 1 -> RideAlert.GetOff("getoff-$legIndex", exitStopName)
        else -> null
    }
}

class FasterAlternativePolicy(private val minSaving: Duration, private val interval: Duration) {
    fun shouldSuggest(plannedArrival: Instant, bestArrival: Instant, lastSuggestedAt: Instant?, now: Instant): Boolean {
        val savesEnough = plannedArrival - bestArrival >= minSaving
        val notTooOften = lastSuggestedAt == null || now - lastSuggestedAt >= interval
        return savesEnough && notTooOften
    }
}

/**
 * BF-03 step 6: which vehicle to propose for the next leg ("Are you on line X now?").
 * Must be close to the transfer stop and not rejected by the user; prefers the planned trip,
 * then the same headsign.
 */
class NextVehicleMatcher(private val maxDistanceM: Double) {
    fun pick(vehicles: List<VehicleInfo>, next: Leg, rejected: Set<String>): VehicleInfo? {
        val near = vehicles
            .filter { it.vehicle.vehicleId !in rejected }
            .filter { distanceM(LatLon(it.vehicle.lat, it.vehicle.lon), next.from.point) <= maxDistanceM }
        return near.firstOrNull { it.vehicle.tripId == next.tripId } ?: near.firstOrNull { it.headsign == next.headsign }
    }
}

/**
 * Delay to add to this leg's times: the vehicle's current delay minus what the planner already put
 * into them ([Leg.delay], real-time plans). Negative when the vehicle caught up since planning.
 */
internal fun Leg.unplannedDelay(vehicleDelaySec: Int?): Duration = ((vehicleDelaySec ?: 0) - (delay ?: 0)).seconds

internal val RideAlert.priority: Int get() = when (this) {
    is RideAlert.GetOff, is RideAlert.StayedPastExit -> 3
    is RideAlert.TransferAtRisk -> 2
    is RideAlert.FasterAlternative -> 1
    is RideAlert.EndedAutomatically -> 4
}
