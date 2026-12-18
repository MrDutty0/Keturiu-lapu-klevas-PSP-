package com.example.api

import com.example.model.BoardingType
import com.example.model.Route
import com.example.model.RouteType
import com.example.routes
import com.example.stops
import kotlin.math.roundToInt

// Next departures from a stop, scheduled times shifted by the live delay of the trip when there is one.
// Trips after midnight still belong to yesterday's service day, so yesterday is checked as well.
fun departuresAt(stopId: String, windowS: Int, limit: Int): List<Departure> {
    val today = todayVilnius()
    val yesterday = today.minusDays(1)
    val nowS = nowSecondsOfDay()
    val runningToday = activeServiceIds(today)
    val runningYesterday = activeServiceIds(yesterday)
    val delays = liveDelays()
    val trips = tripsById()
    val routesById = routesById()

    val result = mutableListOf<Pair<Int, Departure>>()
    for (stopTime in stopTimesByStop()[stopId].orEmpty()) {
        if (stopTime.pickupType == BoardingType.INACTIVE) continue
        val trip = trips[stopTime.tripId] ?: continue
        val route = routesById[trip.routeId] ?: continue
        val scheduledS = stopTime.departureTime.secondsOfDay
        val delay = delays[trip.id]
        val serviceDay = when {
            trip.serviceId in runningToday && inWindow(scheduledS + (delay ?: 0), nowS, windowS) -> today
            trip.serviceId in runningYesterday && inWindow(scheduledS - 86_400 + (delay ?: 0), nowS, windowS) -> yesterday
            else -> continue
        }
        val departure = Departure(
            tripId = trip.id,
            lineId = route.id,
            lineNumber = route.shortName,
            lineType = lineTypeOf(route.routeType),
            headsign = trip.tripHeadsign,
            scheduled = isoAt(serviceDay, scheduledS),
            expected = delay?.let { isoAt(serviceDay, scheduledS + it) },
            delay = delay,
            isRealtime = delay != null,
        )
        val expectedS = scheduledS + (delay ?: 0) - if (serviceDay == yesterday) 86_400 else 0
        result += expectedS to departure
    }
    return result.sortedBy { it.first }.take(limit).map { it.second }
}

private fun inWindow(timeS: Int, nowS: Int, windowS: Int): Boolean = timeS in (nowS - 30)..(nowS + windowS)

fun stopBoard(stopId: String): StopBoard? {
    val stop = stopsById()[stopId] ?: return null
    return StopBoard(
        stop = stop.toApiStop(),
        departures = departuresAt(stopId, windowS = 90 * 60, limit = 15),
        liveDataAvailable = freshBuses().isNotEmpty(),
    )
}

// Closest stops within 600 m that have a departure in the next hour.
fun nearestStops(lat: Double, lon: Double): List<NearbyStop> {
    val used = stopTimesByStop()
    return stops.asSequence()
        .filter { it.id in used }
        .map { it to distanceM(lat, lon, it.latitude, it.longitude) }
        .filter { it.second <= 600 }
        .sortedBy { it.second }
        .map { (stop, distance) ->
            NearbyStop(stop.toApiStop(), distance.roundToInt(), departuresAt(stop.id, windowS = 60 * 60, limit = 3))
        }
        .filter { it.departures.isNotEmpty() }
        .take(5)
        .toList()
}

fun lineDetails(lineId: String): LineDetails? {
    val route = routesById()[lineId] ?: return null
    val today = todayVilnius()
    val running = activeServiceIds(today)
    val trips = tripsById()
    val directions = linePatterns()[route.id].orEmpty().map { pattern ->
        val departures = pattern.tripIds
            .filter { trips[it]?.serviceId in running }
            .mapNotNull { stopTimesByTrip()[it]?.firstOrNull()?.departureTime?.secondsOfDay }
            .distinct()
            .sorted()
            .map { isoAt(today, it) }
        LineDirection(pattern.directionId, pattern.headsign, pattern.stops.map { it.toApiStop() }, departures)
    }
    return LineDetails(Line(route.id, route.shortName, lineTypeOf(route.routeType), route.longName), directions)
}

// Lines whose number starts with the text, then stops whose name contains it; Lithuanian letters are optional.
fun search(text: String, lang: String): List<SearchResult> {
    val query = normalize(text.trim())
    if (query.isEmpty()) return emptyList()

    val lines = routes
        .filter { normalize(it.shortName).startsWith(query) }
        .sortedWith(compareBy<Route>({ normalize(it.shortName) != query }, { it.shortName.length }, { it.sortOrder }))
        .take(5)
        .map { route ->
            val kind = when {
                route.routeType == RouteType.TROLLEYBUS && lang == "en" -> "Trolleybus"
                route.routeType == RouteType.TROLLEYBUS -> "Troleibusas"
                lang == "en" -> "Bus"
                else -> "Autobusas"
            }
            SearchResult(SearchResultType.LINE, route.shortName, "$kind · ${route.longName}", route.id)
        }

    val used = stopTimesByStop()
    val matchingStops = stops
        .filter { it.id in used && normalize(it.name).contains(query) }
        .sortedWith(compareBy({ !normalize(it.name).startsWith(query) }, { it.name }, { it.description }))
        .take(10)
        .map { stop ->
            SearchResult(
                type = SearchResultType.STOP,
                name = stop.name,
                subtitle = stop.description.ifEmpty { null },
                refId = stop.id,
                place = Place(stop.name, stop.latitude, stop.longitude, stop.id),
            )
        }
    return lines + matchingStops
}
