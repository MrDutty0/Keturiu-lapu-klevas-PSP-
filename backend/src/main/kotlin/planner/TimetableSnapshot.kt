package com.example.planner

import com.example.model.Calendar
import com.example.model.CalendarDate
import com.example.model.Route
import com.example.model.Stop
import com.example.model.StopTime
import com.example.model.Trip
import com.example.raptor.RaptorPlanner

class TimetableSnapshot(
    stops: List<Stop>,
    stopTimes: List<StopTime>,
    trips: List<Trip>,
    routes: List<Route>,
    calendars: List<Calendar>,
    calendarDates: List<CalendarDate>,
) {
    val stops: List<Stop> = stops.toList()
    val stopTimes: List<StopTime> = stopTimes.toList()
    val trips: List<Trip> = trips.toList()
    val routes: List<Route> = routes.toList()
    val calendars: List<Calendar> = calendars.toList()
    val calendarDates: List<CalendarDate> = calendarDates.toList()

    init {
        if (this.stops.isEmpty()) {
            throw IllegalArgumentException("GTFS snapshot has no stops")
        }
        if (this.stopTimes.isEmpty()) {
            throw IllegalArgumentException("GTFS snapshot has no stop times")
        }
        if (this.trips.isEmpty()) {
            throw IllegalArgumentException("GTFS snapshot has no trips")
        }
        if (this.routes.isEmpty()) {
            throw IllegalArgumentException("GTFS snapshot has no routes")
        }
        if (this.calendars.isEmpty() && this.calendarDates.isEmpty()) {
            throw IllegalArgumentException(
                "GTFS snapshot has neither service calendars nor date exceptions"
            )
        }
    }

    fun createPlanner(): RaptorPlanner {
        return RaptorPlanner(
            stops = stops,
            stopTimes = stopTimes,
            trips = trips,
            routes = routes,
            calendars = calendars,
            calendarDates = calendarDates,
        )
    }
}
