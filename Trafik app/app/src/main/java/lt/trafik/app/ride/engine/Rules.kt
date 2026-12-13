package lt.trafik.app.ride.engine

import kotlinx.datetime.Instant
import lt.trafik.app.ride.RideAlert
import kotlin.time.Duration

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

internal val RideAlert.priority: Int get() = when (this) {
    is RideAlert.GetOff, is RideAlert.StayedPastExit -> 3
    is RideAlert.TransferAtRisk -> 2
    is RideAlert.FasterAlternative -> 1
    is RideAlert.EndedAutomatically -> 4
}
