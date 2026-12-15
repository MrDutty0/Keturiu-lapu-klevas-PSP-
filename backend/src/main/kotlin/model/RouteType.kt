package com.example.model

import kotlinx.serialization.Serializable

// According to https://gtfs.org/documentation/schedule/reference/#routestxt
// and https://developers.google.com/transit/gtfs/reference/extended-route-types
// VVT uses a mix of both
@Serializable
enum class RouteType(val gtfsRouteType: Int, val extendedGtfsRouteType: Int) {
    TRAM(0, 900),
    URBAN_RAILWAY(1, 400),
    RAILWAY(2,100),
    BUS(3, 200),
    FERRY(4, 1200),
    CABLE_TRAM(5, 901),
    AERIAL_LIFT(6, 1300),
    FUNICULAR(7, 1400),
    TROLLEYBUS(11,800),
    MONORAIL(12, 405);

    companion object {
        private val gtfsIds = entries.associateBy { it.gtfsRouteType }
        private val extendedGtfsIds = entries.associateBy { it.extendedGtfsRouteType }

        fun getByGtfsOrExtendedGtfsId(id: Int?): RouteType {
            return (gtfsIds[id] ?: extendedGtfsIds[id]) ?: throw IllegalArgumentException("Unknown RouteType id: $id")
        }

    }
}