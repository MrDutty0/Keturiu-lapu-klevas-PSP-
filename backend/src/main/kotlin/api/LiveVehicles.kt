package com.example.api

import com.example.MAX_FEED_AGE_S
import com.example.currentVehicles
import com.example.measurementAgeS
import com.example.model.Bus
import com.example.model.Route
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
