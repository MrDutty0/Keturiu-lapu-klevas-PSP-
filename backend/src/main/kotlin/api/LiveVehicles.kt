package com.example.api

import com.example.MAX_FEED_AGE_S
import com.example.currentVehicles
import com.example.measurementAgeS
import com.example.model.Bus
import com.example.model.Route
import com.example.model.ServiceTime
import com.example.planner.RealtimeJourneyProvider
import com.example.raptor.Coordinate
import com.example.raptor.TripRealtimeUpdate
import com.example.raptor.VehicleJourneyStart
import kotlinx.datetime.toJavaLocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

// Vehicles whose position is at most MAX_FEED_AGE_S old.
fun freshBuses(): List<Bus> {
    val nowS = nowSecondsOfDay()
    return currentVehicles.filter { abs(measurementAgeS(it.measurementTimestampS, nowS)) <= MAX_FEED_AGE_S }
}

// Delay in seconds (positive = late) of every trip that has a live vehicle on it.
fun liveDelays(): Map<String, Int> =
    freshBuses()
        .filter { it.gtfsTripId.isNotEmpty() && it.timeDeviationS != -1 }
        .associate { it.gtfsTripId to it.timeDeviationS }

// Without a trip id, pick the line direction whose stops run closest to the vehicle and point the same way.
// Far from both (depot, detour) it is only a guess, but the next stop is then left empty by nextStopOn.
fun guessPattern(route: Route?, bus: Bus): LinePattern? {
    val patterns = route?.let { linePatterns()[it.id] } ?: return null
    var best: LinePattern? = null
    var bestScore = Double.MAX_VALUE
    for (pattern in patterns) {
        val match = nearestSegment(pattern.stops, bus.latitude, bus.longitude) ?: continue
        val wrongWay = bearingDifference(match.bearing, bus.azimuthDegrees.toDouble()) > 90
        val score = match.distanceM + if (wrongWay) 500 else 0
        if (score < bestScore) {
            best = pattern
            bestScore = score
        }
    }
    return best
}

fun toVehicleInfo(bus: Bus, fromLat: Double? = null, fromLon: Double? = null): VehicleInfo {
    val route = routeForBus(bus)
    val trip = tripsById()[bus.gtfsTripId]
    val pattern = if (trip == null) guessPattern(route, bus) else null
    val stopsAhead = if (trip != null) tripStops(trip.id) else pattern?.stops.orEmpty()
    val headsign = trip?.tripHeadsign ?: pattern?.headsign ?: bus.directionName.ifEmpty { route?.longName ?: bus.route }
    val next = nextStopOn(stopsAhead, bus.latitude, bus.longitude)
    return VehicleInfo(
        vehicle = VehicleState(
            vehicleId = bus.vehicleId,
            lineId = route?.id ?: bus.route,
            tripId = trip?.id,
            lat = bus.latitude,
            lon = bus.longitude,
            speed = bus.speedKmh.toFloat(),
            bearing = bus.azimuthDegrees,
            delay = if (trip != null && bus.timeDeviationS != -1) bus.timeDeviationS else null,
            nextStopId = next?.id,
            reportedAt = measuredAtIso(bus.measurementTimestampS),
        ),
        lineNumber = route?.shortName ?: bus.route,
        lineType = lineTypeOf(bus.vehicleType),
        headsign = headsign,
        nextStopName = next?.name,
        distanceM = if (fromLat != null && fromLon != null) {
            distanceM(fromLat, fromLon, bus.latitude, bus.longitude).roundToInt()
        } else {
            null
        },
    )
}

// Gives Saba's journey planner the live delays and the position of a vehicle the user is riding.
object LiveRealtimeProvider : RealtimeJourneyProvider {
    override fun tripUpdates(serviceDate: kotlinx.datetime.LocalDate): Map<String, TripRealtimeUpdate> {
        if (serviceDate.toJavaLocalDate() != todayVilnius()) return emptyMap()
        return liveDelays().mapValues { TripRealtimeUpdate(it.value) }
    }

    override fun vehicleStart(
        vehicleId: String,
        tripId: String,
        serviceDate: kotlinx.datetime.LocalDate,
        departureTime: ServiceTime,
    ): VehicleJourneyStart? {
        val bus = freshBuses().firstOrNull { it.vehicleId == vehicleId } ?: return null
        val next = nextStopOn(tripStops(tripId), bus.latitude, bus.longitude) ?: return null
        return VehicleJourneyStart(
            vehicleId = vehicleId,
            tripId = tripId,
            nextStopId = next.id,
            position = Coordinate(bus.latitude, bus.longitude),
            delaySeconds = liveDelays()[tripId],
        )
    }
}
