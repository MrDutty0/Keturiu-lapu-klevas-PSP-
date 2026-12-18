package lt.trafik.app.ride.engine

import kotlinx.datetime.Instant
import lt.trafik.app.model.LatLon
import lt.trafik.app.model.Leg
import lt.trafik.app.model.VehicleInfo
import lt.trafik.app.ride.RideAlert
import lt.trafik.app.util.normalized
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
 * Transfer: which vehicle to propose for the next leg ("Are you on line X now?").
 * Must be within [maxDistanceM] of the boarding stop, not rejected and not already past the boarding stop.
 * Prefers the planned trip; otherwise any vehicle going the same way (live feeds often have no trip id):
 * heading to the boarding stop right now, or the same headsign (ignoring case and Lithuanian letters). Nearest first.
 */
class NextVehicleMatcher(private val maxDistanceM: Double) {
    fun pick(vehicles: List<VehicleInfo>, next: Leg, rejected: Set<String>): VehicleInfo? {
        val near = vehicles
            .filter { it.vehicle.vehicleId !in rejected && !it.hasPassed(next) }
            .map { it to distanceM(LatLon(it.vehicle.lat, it.vehicle.lon), next.from.point) }
            .filter { (_, d) -> d <= maxDistanceM }
            .sortedBy { (_, d) -> d }
            .map { (v, _) -> v }
        return near.firstOrNull { next.tripId != null && it.vehicle.tripId == next.tripId }
            ?: near.firstOrNull { it.goesSameWayAs(next) }
    }

    private fun VehicleInfo.goesSameWayAs(next: Leg): Boolean =
        (vehicle.nextStopId != null && vehicle.nextStopId == next.stopIds.firstOrNull()) ||
            sameText(headsign, next.headsign)

    /** Its next stop is already one after the boarding stop -> it has left the stop. */
    private fun VehicleInfo.hasPassed(next: Leg): Boolean =
        vehicle.nextStopId != null && vehicle.nextStopId in next.stopIds.drop(1)

    private fun sameText(a: String?, b: String?): Boolean =
        a != null && b != null && a.normalized().trim() == b.normalized().trim()
}

internal fun Leg.unplannedDelay(vehicleDelaySec: Int?): Duration = ((vehicleDelaySec ?: 0) - (delay ?: 0)).seconds

internal val RideAlert.priority: Int get() = when (this) {
    is RideAlert.GetOff, is RideAlert.StayedPastExit -> 3
    is RideAlert.TransferAtRisk -> 2
    is RideAlert.FasterAlternative -> 1
    is RideAlert.EndedAutomatically -> 4
}
