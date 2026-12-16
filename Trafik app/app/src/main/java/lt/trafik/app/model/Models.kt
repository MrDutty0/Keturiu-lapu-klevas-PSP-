package lt.trafik.app.model

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

/*
 * Entities of spec section 7, as Kotlin classes.
 * Names, fields and types follow the spec so the Ktor server can reuse this file as is
 * (copy it into a shared module). Fields marked "UI NEEDS" are small additions the screens
 * cannot work without: backend, please include them in the JSON.
 */

/** Spec "duration": whole seconds. */
typealias DurationSec = Int

@Serializable data class LatLon(val lat: Double, val lon: Double)

/** Spec "Place". stopId is set when the place is a transit stop. */
@Serializable
data class Place(val name: String, val lat: Double, val lon: Double, val stopId: String? = null) {
    val point: LatLon get() = LatLon(lat, lon)
}

@Serializable enum class LineType { BUS, TROLLEYBUS }

@Serializable data class Line(val id: String, val number: String, val type: LineType, val name: String)

@Serializable
data class Stop(val id: String, val name: String, val lat: Double, val lon: Double, val wheelchair: Boolean? = null)

/** Spec "VehicleState" (server memory, replaced every 10 s). tripId/delay empty when unmatched. */
@Serializable
data class VehicleState(
    val vehicleId: String,
    val lineId: String,
    val tripId: String? = null,
    val lat: Double,
    val lon: Double,
    val speed: Float,
    val bearing: Int,
    val delay: DurationSec? = null,
    val nextStopId: String? = null,
    val reportedAt: Instant,
)

/**
 * UI NEEDS: VehicleState plus display fields. Used by the map, "closest vehicles" list and the
 * in-ride engine. Backend: GET /vehicles/nearby returns a list of these.
 */
@Serializable
data class VehicleInfo(
    val vehicle: VehicleState,
    val lineNumber: String,        // "3G"
    val lineType: LineType,
    val headsign: String,          // "Fabijoniškės" (direction)
    val nextStopName: String? = null,
    val distanceM: Int? = null,    // from the requested point, for sorting "closest first"
)

@Serializable enum class SearchResultType { STOP, LINE, ADDRESS, PLACE }

/** One search suggestion. STOP/ADDRESS/PLACE carry a place; STOP/LINE carry refId (stop id / line id). */
@Serializable
data class SearchResult(
    val type: SearchResultType,
    val name: String,
    val subtitle: String? = null,
    val refId: String? = null,
    val place: Place? = null,
)

/** UI NEEDS: one departure row (stop board, nearby stops). */
@Serializable
data class Departure(
    val tripId: String,
    val lineId: String,
    val lineNumber: String,
    val lineType: LineType,
    val headsign: String,
    val scheduled: Instant,
    val expected: Instant? = null,       // null when no real-time data
    val delay: DurationSec? = null,
    val isRealtime: Boolean,
)

@Serializable data class NearbyStop(val stop: Stop, val distanceM: Int, val departures: List<Departure>)

/** liveDataAvailable=false -> app shows the "live data unavailable" notice (spec 4.1.4). */
@Serializable
data class StopBoard(val stop: Stop, val departures: List<Departure>, val liveDataAvailable: Boolean)

@Serializable
data class LineDirection(
    val directionId: Int,
    val headsign: String,
    val stops: List<Stop>,                       // in order
    val departuresFromFirstStop: List<Instant>,  // today's scheduled departures (UI decision 6)
)

@Serializable data class LineDetails(val line: Line, val directions: List<LineDirection>)

@Serializable data class VehiclesSnapshot(val vehicles: List<VehicleInfo>, val liveDataAvailable: Boolean)

@Serializable enum class LegMode { WALK, BUS, TROLLEYBUS }

/** Spec "Leg". lineNumber is UI NEEDS (lineId alone is not shown to people). */
@Serializable
data class Leg(
    val mode: LegMode,
    val from: Place,
    val to: Place,
    val departure: Instant,
    val arrival: Instant,
    val isRealtime: Boolean,
    /**
     * Vehicle delay (s) ALREADY INCLUDED in [departure]/[arrival] when the planner used real-time data.
     * null = times are scheduled. The in-ride engine only adds the delay that appeared after planning.
     */
    val delay: DurationSec? = null,
    val lineId: String? = null,
    val lineNumber: String? = null,
    val tripId: String? = null,
    val headsign: String? = null,
    val stopIds: List<String> = emptyList(),   // all stops of a vehicle leg, board..exit
    val path: List<LatLon> = emptyList(),      // line drawn on the map
)

/** Spec "JourneyOption" (calculated by the Trip Planner, never stored on the server). */
@Serializable
data class JourneyOption(
    val id: String,
    val departure: Instant,
    val arrival: Instant,
    val transfers: Int,
    val walkTime: DurationSec,
    val legs: List<Leg>,
)

/**
 * POST /journeys body. Exactly one of [from] / [fromVehicleId] is set (M-15: known vehicle as start).
 * Exactly one of [departAt] / [arriveBy] is set (S-5).
 */
@Serializable
data class JourneyRequest(
    val from: LatLon? = null,
    val fromVehicleId: String? = null,
    val fromTripId: String? = null,
    val to: LatLon,
    val departAt: Instant? = null,
    val arriveBy: Instant? = null,
)

@Serializable enum class ChangeType { LINE, STOP, TIMETABLE }

/** Spec "Change" (Tier 3, S-9). */
@Serializable
data class Change(
    val versionId: Int,
    val type: ChangeType,
    val lineId: String? = null,
    val stopId: String? = null,
    val validFrom: LocalDate,
    val description: String,
)

@Serializable data class ChangeList(val versionId: Int, val changes: List<Change>)

// ---------------- «device» entities (stored on the phone only) ----------------

@Serializable enum class FavouriteType { STOP, PLACE, LINE, JOURNEY }

@Serializable
data class Favourite(
    val id: String,
    val type: FavouriteType,
    val name: String,
    val refId: String? = null,
    val place: Place? = null,
    val createdAt: Instant,
)

@Serializable
data class RecentSearch(
    val text: String,
    val type: SearchResultType,
    val refId: String? = null,
    val place: Place? = null,
    val searchedAt: Instant,
)

/** Spec "Settings" minus language (M-12: follows the phone) and stepFree (out of scope). */
@Serializable
data class Settings(
    val getOffAlerts: Boolean = true,
    val transferWarnings: Boolean = true,
    val routeChangeNotices: Boolean = true,   // Tier 3
)
