package com.example.api

import com.example.model.Bus
import com.example.model.Route
import com.example.model.RouteType
import com.example.model.Stop
import com.example.model.Trip
import com.example.routes
import com.example.stops
import com.example.trips
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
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

// Same formula as the app's RideTracker.distanceM, accurate enough for city distances.
private const val EARTH_M = 6_371_000.0

fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val x = Math.toRadians(lon2 - lon1) * cos(Math.toRadians(lat1)) * EARTH_M
    val y = Math.toRadians(lat2 - lat1) * EARTH_M
    return sqrt(x * x + y * y)
}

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
