package lt.trafik.app.model

import kotlinx.datetime.Clock
import kotlin.time.Duration.Companion.minutes

/** Spec 4.1.2: positions older than 2 minutes are not shown as live. */
val LIVE_MAX_AGE = 2.minutes

val VehicleInfo.isStale: Boolean get() = Clock.System.now() - vehicle.reportedAt > LIVE_MAX_AGE

val Departure.time get() = expected ?: scheduled

val JourneyOption.vehicleLegs: List<Leg> get() = legs.filter { it.mode != LegMode.WALK }

/** UI decision 6.5.3: an option is LIVE only if ALL its vehicle legs have real-time data. */
val JourneyOption.isFullyLive: Boolean get() = vehicleLegs.isNotEmpty() && vehicleLegs.all { it.isRealtime }

val JourneyOption.totalMinutes: Int get() = (((arrival - departure).inWholeSeconds + 30) / 60).toInt()

/** Walking minutes, rounded up. */
val JourneyOption.walkMinutes: Int get() = (walkTime + 59) / 60

val Leg.walkMinutes: Int get() = (((arrival - departure).inWholeSeconds + 59) / 60).toInt()

/** BF-02: does the selected journey use the vehicle the user just picked? */
fun JourneyOption.usesVehicle(v: VehicleInfo): Boolean =
    vehicleLegs.any { it.lineId == v.vehicle.lineId || it.lineNumber == v.lineNumber }
