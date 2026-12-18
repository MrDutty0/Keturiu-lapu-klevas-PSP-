package com.example.api

import kotlinx.serialization.Serializable

// JSON shapes the Android app expects (copied from the app's model/Models.kt).
// Field names must match the app exactly. Times are ISO-8601 UTC strings, e.g. "2026-12-17T16:05:00Z".

@Serializable data class LatLon(val lat: Double, val lon: Double)

@Serializable data class Place(val name: String, val lat: Double, val lon: Double, val stopId: String? = null)

@Serializable enum class LineType { BUS, TROLLEYBUS }

@Serializable data class Line(val id: String, val number: String, val type: LineType, val name: String)

@Serializable
data class ApiStop(val id: String, val name: String, val lat: Double, val lon: Double, val wheelchair: Boolean? = null)

@Serializable
data class VehicleState(
    val vehicleId: String,
    val lineId: String,
    val tripId: String? = null,
    val lat: Double,
    val lon: Double,
    val speed: Float,
    val bearing: Int,
    val delay: Int? = null,
    val nextStopId: String? = null,
    val reportedAt: String,
)

@Serializable
data class VehicleInfo(
    val vehicle: VehicleState,
    val lineNumber: String,
    val lineType: LineType,
    val headsign: String,
    val nextStopName: String? = null,
    val distanceM: Int? = null,
)

@Serializable data class VehiclesSnapshot(val vehicles: List<VehicleInfo>, val liveDataAvailable: Boolean)

@Serializable enum class SearchResultType { STOP, LINE, ADDRESS, PLACE }

@Serializable
data class SearchResult(
    val type: SearchResultType,
    val name: String,
    val subtitle: String? = null,
    val refId: String? = null,
    val place: Place? = null,
)

@Serializable
data class Departure(
    val tripId: String,
    val lineId: String,
    val lineNumber: String,
    val lineType: LineType,
    val headsign: String,
    val scheduled: String,
    val expected: String? = null,
    val delay: Int? = null,
    val isRealtime: Boolean,
)

@Serializable data class NearbyStop(val stop: ApiStop, val distanceM: Int, val departures: List<Departure>)

@Serializable data class StopBoard(val stop: ApiStop, val departures: List<Departure>, val liveDataAvailable: Boolean)

@Serializable
data class LineDirection(
    val directionId: Int,
    val headsign: String,
    val stops: List<ApiStop>,
    val departuresFromFirstStop: List<String>,
)

@Serializable data class LineDetails(val line: Line, val directions: List<LineDirection>)

@Serializable enum class LegMode { WALK, BUS, TROLLEYBUS }

@Serializable
data class Leg(
    val mode: LegMode,
    val from: Place,
    val to: Place,
    val departure: String,
    val arrival: String,
    val isRealtime: Boolean,
    val delay: Int? = null,
    val lineId: String? = null,
    val lineNumber: String? = null,
    val tripId: String? = null,
    val headsign: String? = null,
    val stopIds: List<String> = emptyList(),
    val path: List<LatLon> = emptyList(),
)

@Serializable
data class JourneyOption(
    val id: String,
    val departure: String,
    val arrival: String,
    val transfers: Int,
    val walkTime: Int,
    val legs: List<Leg>,
)

@Serializable
data class JourneyRequest(
    val from: LatLon? = null,
    val fromVehicleId: String? = null,
    val fromTripId: String? = null,
    val to: LatLon,
    val departAt: String? = null,
    val arriveBy: String? = null,
)
