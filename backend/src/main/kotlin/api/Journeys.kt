package com.example.api

import com.example.model.RouteType
import com.example.model.ServiceTime
import com.example.planner.PlanningRequest
import com.example.planner.VehicleProgressUnavailableException
import com.example.planner.journeyPlanningService
import com.example.raptor.Coordinate
import com.example.raptor.JourneyLegMode
import com.example.raptor.JourneyPoint
import com.example.raptor.JourneyTimeStatus
import kotlinx.datetime.toKotlinLocalDate
import java.time.Instant
import java.time.LocalDate
import com.example.raptor.JourneyLeg as PlannerLeg
import com.example.raptor.JourneyOption as PlannerOption

private const val MAX_TRANSFERS = 2
// The planner only searches forward in time, so "arrive by" starts this much earlier and drops late options.
private const val ARRIVE_BY_LEAD_S = 75 * 60L

// Turns the app's request into a planner request, runs Saba's planner and converts the answer to the app's format.
fun planJourneys(request: JourneyRequest): List<JourneyOption> {
    val arriveBy = request.arriveBy?.let { Instant.parse(it) }
    val start = when {
        arriveBy != null -> arriveBy.minusSeconds(ARRIVE_BY_LEAD_S)
        request.departAt != null -> Instant.parse(request.departAt)
        else -> Instant.now()
    }.atZone(VILNIUS)
    val serviceDate = start.toLocalDate()
    val departureTime = ServiceTime(start.toLocalTime().toSecondOfDay())

    val base = PlanningRequest(
        destination = Coordinate(request.to.lat, request.to.lon),
        serviceDate = serviceDate.toKotlinLocalDate(),
        departureTime = departureTime,
        maxTransfers = MAX_TRANSFERS,
    )
    val planned = if (request.fromVehicleId != null) {
        planFromVehicle(base, request.fromVehicleId, request.fromTripId)
    } else {
        val from = requireNotNull(request.from) { "Provide from or fromVehicleId" }
        journeyPlanningService.plan(base.copy(origin = Coordinate(from.lat, from.lon))).options
    }

    val options = planned.mapIndexed { index, option -> toAppOption(option, serviceDate, index) }
    if (arriveBy == null) return options
    return options.filter { !Instant.parse(it.arrival).isAfter(arriveBy) }
}

// On a vehicle: start from its next stop when its trip is known, otherwise from where it is now.
private fun planFromVehicle(base: PlanningRequest, vehicleId: String, tripId: String?): List<PlannerOption> {
    if (!tripId.isNullOrEmpty()) {
        try {
            return journeyPlanningService.plan(base.copy(vehicleId = vehicleId, tripId = tripId)).options
        } catch (e: VehicleProgressUnavailableException) {
            // Fall through to planning from the vehicle's position.
        }
    }
    val bus = freshBuses().firstOrNull { it.vehicleId == vehicleId }
        ?: throw VehicleProgressUnavailableException("No live position for vehicle '$vehicleId'")
    return journeyPlanningService.plan(base.copy(origin = Coordinate(bus.latitude, bus.longitude))).options
}

private fun toAppOption(option: PlannerOption, serviceDate: LocalDate, index: Int): JourneyOption {
    val legs = option.legs.map { toAppLeg(it, serviceDate) }
    val walkTime = option.legs
        .filter { it.mode == JourneyLegMode.WALK }
        .sumOf { it.arrivalTime.secondsOfDay - it.departureTime.secondsOfDay }
    return JourneyOption(
        id = "$serviceDate-${option.departureTime.secondsOfDay}-${option.arrivalTime.secondsOfDay}-$index",
        departure = isoAt(serviceDate, option.departureTime.secondsOfDay),
        arrival = isoAt(serviceDate, option.arrivalTime.secondsOfDay),
        transfers = option.transfers,
        walkTime = walkTime,
        legs = legs,
    )
}

private fun toAppLeg(leg: PlannerLeg, serviceDate: LocalDate): Leg {
    val from = place(leg.from)
    val to = place(leg.to)
    val departure = isoAt(serviceDate, leg.departureTime.secondsOfDay)
    val arrival = isoAt(serviceDate, leg.arrivalTime.secondsOfDay)
    if (leg.mode == JourneyLegMode.WALK) {
        return Leg(
            mode = LegMode.WALK, from = from, to = to, departure = departure, arrival = arrival,
            isRealtime = false, path = listOf(LatLon(from.lat, from.lon), LatLon(to.lat, to.lon)),
        )
    }

    val route = leg.routeId?.let { routesById()[it] }
    val trip = leg.tripId?.let { tripsById()[it] }
    val times = leg.tripId?.let { stopTimesByTrip()[it] }.orEmpty()
    val exit = times.indexOfFirst { it.stopId == leg.to.stopId }
    val board = when {
        leg.from.stopId != null -> times.indexOfFirst { it.stopId == leg.from.stopId }
        else -> {
            // Planned from a moving vehicle: the leg starts at the vehicle's next stop.
            val next = nextStopOn(tripStops(leg.tripId.orEmpty()), from.lat, from.lon)
            times.indexOfFirst { it.stopId == next?.id }
        }
    }
    val legTimes = if (board in 0..exit) times.subList(board, exit + 1) else emptyList()
    val stopIds = legTimes.map { it.stopId }
    val byId = stopsById()
    val realtime = leg.timeStatus == JourneyTimeStatus.REAL_TIME
    // The planner shifts the whole trip by its delay, so the difference to the timetable is the delay it added.
    val delay = if (realtime && exit >= 0) leg.arrivalTime.secondsOfDay - times[exit].arrivalTime.secondsOfDay else null

    return Leg(
        mode = if (route?.routeType == RouteType.TROLLEYBUS) LegMode.TROLLEYBUS else LegMode.BUS,
        from = from,
        to = to,
        departure = departure,
        arrival = arrival,
        isRealtime = realtime,
        delay = delay,
        lineId = leg.routeId,
        lineNumber = leg.routeShortName ?: route?.shortName,
        tripId = leg.tripId,
        headsign = trip?.tripHeadsign ?: leg.direction,
        stopIds = stopIds,
        path = stopIds.mapNotNull { byId[it] }.map { LatLon(it.latitude, it.longitude) }
            .ifEmpty { listOf(LatLon(from.lat, from.lon), LatLon(to.lat, to.lon)) },
    )
}

private fun place(point: JourneyPoint): Place =
    Place(point.name ?: "", point.latitude, point.longitude, point.stopId)
