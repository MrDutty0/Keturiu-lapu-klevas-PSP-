package lt.trafik.app.ride.engine

import kotlinx.datetime.Clock
import lt.trafik.app.data.ApiResult
import lt.trafik.app.data.ServerApi
import lt.trafik.app.model.*
import lt.trafik.app.ride.RideAlert
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private fun <T> ApiResult<T>.orNull(): T? = (this as? ApiResult.Success)?.value

class ServerVehicleFeed(private val api: ServerApi) : VehicleFeed {
    override suspend fun vehicle(vehicleId: String): VehicleInfo? = api.vehicle(vehicleId).orNull()
    override suspend fun vehiclesOnLine(lineNumber: String): List<VehicleInfo> =
        api.vehiclesOnLine(lineNumber).orNull().orEmpty()
}

class ServerRouteLoader(private val api: ServerApi) : RouteLoader {
    override suspend fun stopsFor(vehicle: VehicleInfo, leg: Leg?): List<RouteStop>? {
        val details = api.lineDetails(vehicle.vehicle.lineId).orNull() ?: return null
        fun Stop.toRouteStop() = RouteStop(id, name, LatLon(lat, lon))
        if (leg != null && leg.stopIds.isNotEmpty()) {
            // Guided: the planner already gave the leg's stops. Look them up in every direction/variant of the line,
            // so a headsign that differs between planner and live feed cannot pick the wrong variant.
            val byId = details.directions.flatMap { it.stops }.associateBy { it.id }
            return leg.stopIds.mapNotNull { byId[it]?.toRouteStop() }.takeIf { it.size >= 2 }
        }
        val direction = details.directions.firstOrNull { it.headsign == vehicle.headsign }
            ?: details.directions.firstOrNull { d -> d.stops.any { it.id == vehicle.vehicle.nextStopId } }
            ?: details.directions.firstOrNull() ?: return null
        val all = direction.stops.map { it.toRouteStop() }
        val next = all.indexOfFirst { it.id == vehicle.vehicle.nextStopId }
        return all.drop((next - 1).coerceAtLeast(0)).takeIf { it.size >= 2 }
    }
}

class ReplanAdvisor(private val api: ServerApi, private val clock: Clock) {
    suspend fun optionsFromVehicle(vehicle: VehicleInfo, destination: LatLon): List<JourneyOption> =
        api.plan(
            JourneyRequest(
                fromVehicleId = vehicle.vehicle.vehicleId,
                fromTripId = vehicle.vehicle.tripId,
                to = destination,
                departAt = clock.now(),
            )
        ).orNull().orEmpty()
}

class TransferWatch(
    private val api: ServerApi,
    private val evaluator: TransferRiskEvaluator,
    private val replan: ReplanAdvisor,
) {
    suspend fun check(journey: JourneyOption, legIndex: Int, vehicle: VehicleInfo): RideAlert.TransferAtRisk? {
        val legs = journey.vehicleLegs
        val current = legs.getOrNull(legIndex) ?: return null
        val next = legs.getOrNull(legIndex + 1) ?: return null
        val delaySec = vehicle.vehicle.delay ?: return null
        val delay = delaySec.seconds
        val board = next.from.stopId?.let { api.stopBoard(it).orNull() }
        val nextDeparture = board?.departures?.firstOrNull { it.tripId == next.tripId }?.time ?: next.departure
        val arrival = current.arrival + current.unplannedDelay(delaySec)   // a real-time plan already holds part of the delay
        val check = evaluator.evaluate(arrival, walkBetween(journey, current, next), nextDeparture)
        if (!check.atRisk) return null
        return RideAlert.TransferAtRisk(
            id = "risk-${next.tripId ?: legIndex}",
            lateLineNumber = vehicle.lineNumber,
            delayMinutes = delay.inWholeMinutes.toInt(),
            missLineNumber = next.lineNumber.orEmpty(),
            missDeparture = nextDeparture,
            atStopName = next.from.name,
            options = replan.optionsFromVehicle(vehicle, journey.legs.last().to.point),
            nextDepartureOfPlannedLine = board?.departures
                ?.firstOrNull { it.lineId == next.lineId && it.time > nextDeparture }?.time,
        )
    }

    private fun walkBetween(journey: JourneyOption, a: Leg, b: Leg): Duration {
        val from = journey.legs.indexOf(a); val to = journey.legs.indexOf(b)
        return journey.legs.subList(from + 1, to).filter { it.mode == LegMode.WALK }
            .fold(Duration.ZERO) { acc, l -> acc + (l.arrival - l.departure) }
    }
}
