package com.example.api

import com.example.calendar
import com.example.calendarDates
import com.example.model.Bus
import com.example.model.ExceptionType
import com.example.model.Route
import com.example.model.RouteType
import com.example.model.Stop
import com.example.model.StopTime
import com.example.model.Trip
import com.example.routes
import com.example.stopTimes
import com.example.stops
import com.example.trips
import kotlinx.datetime.toJavaLocalDate
import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt

// Lookups by id. Each map is rebuilt only when InfoRenewal replaces the list (a new GTFS load).

private var tripsSource: List<Trip>? = null
private var tripsIndex: Map<String, Trip> = emptyMap()

@Synchronized
fun tripsById(): Map<String, Trip> {
    if (tripsSource !== trips) {
        tripsIndex = trips.associateBy { it.id }
        tripsSource = trips
    }
    return tripsIndex
}

private var routesSource: List<Route>? = null
private var routesIndex: Map<String, Route> = emptyMap()

@Synchronized
fun routesById(): Map<String, Route> {
    if (routesSource !== routes) {
        routesIndex = routes.associateBy { it.id }
        routesSource = routes
    }
    return routesIndex
}

private var stopsSource: List<Stop>? = null
private var stopsIndex: Map<String, Stop> = emptyMap()

@Synchronized
fun stopsById(): Map<String, Stop> {
    if (stopsSource !== stops) {
        stopsIndex = stops.associateBy { it.id }
        stopsSource = stops
    }
    return stopsIndex
}

private var stopTimesSource: List<StopTime>? = null
@Volatile private var stopTimesByTripIndex: Map<String, List<StopTime>> = emptyMap()
@Volatile private var stopTimesByStopIndex: Map<String, List<StopTime>> = emptyMap()

@Synchronized
private fun refreshStopTimes() {
    if (stopTimesSource !== stopTimes) {
        stopTimesByTripIndex = stopTimes.groupBy { it.tripId }.mapValues { (_, times) -> times.sortedBy { it.stopSequence } }
        stopTimesByStopIndex = stopTimes.groupBy { it.stopId }
        stopTimesSource = stopTimes
    }
}

// Stop times of each trip, in travel order.
fun stopTimesByTrip(): Map<String, List<StopTime>> {
    refreshStopTimes()
    return stopTimesByTripIndex
}

fun stopTimesByStop(): Map<String, List<StopTime>> {
    refreshStopTimes()
    return stopTimesByStopIndex
}

fun tripStops(tripId: String): List<Stop> {
    val byId = stopsById()
    return stopTimesByTrip()[tripId].orEmpty().mapNotNull { byId[it.stopId] }
}

// Service ids that run on the date: calendar.txt weekdays and date range, then calendar_dates.txt exceptions.
fun activeServiceIds(date: LocalDate): Set<String> {
    val active = calendar.filter { c ->
        val inRange = !date.isBefore(c.startDate.toJavaLocalDate()) && !date.isAfter(c.endDate.toJavaLocalDate())
        val runs = when (date.dayOfWeek) {
            DayOfWeek.MONDAY -> c.runsOnMondays
            DayOfWeek.TUESDAY -> c.runsOnTuesdays
            DayOfWeek.WEDNESDAY -> c.runsOnWednesdays
            DayOfWeek.THURSDAY -> c.runsOnThursdays
            DayOfWeek.FRIDAY -> c.runsOnFridays
            DayOfWeek.SATURDAY -> c.runsOnSaturdays
            else -> c.runsOnSundays
        }
        inRange && runs
    }.map { it.serviceId }.toMutableSet()
    for (exception in calendarDates) {
        if (exception.date.toJavaLocalDate() != date) continue
        when (exception.exception) {
            ExceptionType.ADDED -> active += exception.serviceId
            ExceptionType.CANCELED -> active -= exception.serviceId
            ExceptionType.UNKNOWN -> Unit
        }
    }
    return active
}

// The main variant of a line in one direction: its most common headsign and the longest trip with it.
class LinePattern(val directionId: Int, val headsign: String, val stops: List<Stop>, val tripIds: List<String>)

private var patternsSource: List<Trip>? = null
private var patternsIndex: Map<String, List<LinePattern>> = emptyMap()

@Synchronized
fun linePatterns(): Map<String, List<LinePattern>> {
    if (patternsSource !== trips) {
        val timesByTrip = stopTimesByTrip()
        patternsIndex = trips.groupBy { it.routeId }.mapValues { (_, routeTrips) ->
            routeTrips.groupBy { it.directionId }.map { (directionId, directionTrips) ->
                val headsign = directionTrips.groupingBy { it.tripHeadsign }.eachCount().maxBy { it.value }.key
                val main = directionTrips.filter { it.tripHeadsign == headsign }
                val longest = main.maxBy { timesByTrip[it.id]?.size ?: 0 }
                LinePattern(directionId.toIntOrNull() ?: 0, headsign, tripStops(longest.id), main.map { it.id })
            }.sortedBy { it.directionId }
        }
        patternsSource = trips
    }
    return patternsIndex
}

// The live feed has no route id. Use the trip when it is known, otherwise the line number and type
// (numbers repeat: bus "1" and trolleybus "1" are different routes).
fun routeForBus(bus: Bus): Route? {
    val trip = tripsById()[bus.gtfsTripId]
    if (trip != null) return routesById()[trip.routeId]
    return routes.firstOrNull { it.shortName.equals(bus.route, ignoreCase = true) && it.routeType == bus.vehicleType }
}

fun lineTypeOf(type: RouteType): LineType =
    if (type == RouteType.TROLLEYBUS) LineType.TROLLEYBUS else LineType.BUS

fun Stop.toApiStop(): ApiStop = ApiStop(id = id, name = name, lat = latitude, lon = longitude)

// Same flat projection as the app's RideTracker, accurate enough for city distances.
private const val EARTH_M = 6_371_000.0

// Metres east (x) and north (y) of the origin.
private fun local(lat: Double, lon: Double, originLat: Double, originLon: Double): Pair<Double, Double> {
    val x = Math.toRadians(lon - originLon) * cos(Math.toRadians(originLat)) * EARTH_M
    val y = Math.toRadians(lat - originLat) * EARTH_M
    return x to y
}

fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val (x, y) = local(lat2, lon2, lat1, lon1)
    return sqrt(x * x + y * y)
}

class SegmentMatch(val index: Int, val distanceM: Double, val bearing: Double)

// The stop-to-stop segment closest to the point; index i means the segment from stops[i] to stops[i + 1].
fun nearestSegment(stops: List<Stop>, lat: Double, lon: Double): SegmentMatch? {
    var best: SegmentMatch? = null
    for (i in 0 until stops.size - 1) {
        val (ax, ay) = local(stops[i].latitude, stops[i].longitude, lat, lon)
        val (bx, by) = local(stops[i + 1].latitude, stops[i + 1].longitude, lat, lon)
        val dx = bx - ax
        val dy = by - ay
        val length2 = dx * dx + dy * dy
        val t = if (length2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / length2).coerceIn(0.0, 1.0)
        val cx = ax + t * dx
        val cy = ay + t * dy
        val distance = sqrt(cx * cx + cy * cy)
        if (best == null || distance < best.distanceM) {
            best = SegmentMatch(i, distance, (Math.toDegrees(atan2(dx, dy)) + 360) % 360)
        }
    }
    return best
}

const val MAX_OFF_ROUTE_M = 250.0

// The next stop of a vehicle that is at (lat, lon) somewhere along the stops.
fun nextStopOn(stops: List<Stop>, lat: Double, lon: Double): Stop? {
    val match = nearestSegment(stops, lat, lon) ?: return null
    if (match.distanceM > MAX_OFF_ROUTE_M) return null
    return stops[match.index + 1]
}

// Smallest angle between two compass bearings, 0..180.
fun bearingDifference(a: Double, b: Double): Double = abs((a - b + 540) % 360 - 180)

// GTFS and the live feed count time in seconds from midnight, Vilnius time.

val VILNIUS: ZoneId = ZoneId.of("Europe/Vilnius")

fun todayVilnius(): LocalDate = LocalDate.now(VILNIUS)

fun nowSecondsOfDay(): Int = LocalTime.now(VILNIUS).toSecondOfDay()

fun isoAt(date: LocalDate, secondsOfDay: Int): String =
    date.atStartOfDay(VILNIUS).plusSeconds(secondsOfDay.toLong()).toInstant().toString()

// A measurement from 23:59 read just after midnight belongs to yesterday.
fun measuredAtIso(secondsOfDay: Int): String {
    val today = todayVilnius()
    val date = if (secondsOfDay > nowSecondsOfDay() + 3600) today.minusDays(1) else today
    return isoAt(date, secondsOfDay)
}

private val marks = Regex("\\p{Mn}+")

// "Žirmūnų" -> "zirmunu", the same as the app's String.normalized().
fun normalize(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").lowercase()
