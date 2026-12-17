package com.example

import com.example.model.Bus
import com.example.model.Calendar
import com.example.model.CalendarDate
import com.example.model.AllowStatus
import com.example.model.BoardingType
import com.example.model.ExceptionType
import com.example.model.Route
import com.example.model.RouteType
import com.example.model.ServiceTime
import com.example.model.Shape
import com.example.model.Stop
import com.example.model.StopTime
import com.example.model.Trip
import com.example.planner.TimetableSnapshot
import com.example.planner.journeyPlanningService
import io.ktor.server.application.Application
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.server.application.ApplicationStopped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.apache.commons.csv.CSVFormat
import java.io.StringReader
import java.util.zip.ZipInputStream


private const val POLL_INTERVAL_MS = 6_000L

@Volatile
var calendar: List<Calendar> = emptyList()
@Volatile
var calendarDates: List<CalendarDate> = emptyList()
@Volatile
var routes: List<Route> = emptyList()
@Volatile
var shapes: List<Shape> = emptyList()
@Volatile
var stops: List<Stop> = emptyList()
@Volatile
var stopTimes: List<StopTime> = emptyList()
@Volatile
var trips: List<Trip> = emptyList()
@Volatile
var currentVehicles: List<Bus> = emptyList()


suspend fun getZippedGtfs(client: HttpClient): Map<String, String> {
    println("Started GTFS zip download")

    val bytes: ByteArray = client.get("https://www.stops.lt/vilnius/vilnius/gtfs.zip").bodyAsBytes()
    val files = mutableMapOf<String, String>()
    println("Finished GTFS zip download")

    ZipInputStream(bytes.inputStream()).use() { zip ->
        var entry = zip.nextEntry

        while (entry != null) {
            if (!entry.isDirectory) {
                files[entry.name] = zip.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")
            }

            entry = zip.nextEntry
        }
    }
    println("Finished GTFS zip extraction")

    return files
}


suspend fun getResource(client: HttpClient, urlString: String): String {
    val response: HttpResponse = client.get(urlString)
    val body: String = response.bodyAsText()

    return body
}


fun parseBusCSV(busCSV: String, csvFormat: CSVFormat): List<Bus> {
    val records = csvFormat.parse(StringReader(busCSV)).use { it.records }

    val buses: List<Bus> = records.map { r ->
        val flags = r["MasinosTipas"]
        val vehicleTypeId = when (r["Transportas"]) {
            "Autobusai" -> 3
            "Troleibusai" -> 11
            else -> 3
        }

        Bus(
            vehicleType = RouteType.getByGtfsOrExtendedGtfsId(vehicleTypeId),
            route = r["Marsrutas"],
            vehicleId = r["MasinosNumeris"],
            longitude = r["Ilguma"].toDouble() / 1_000_000,
            latitude = r["Platuma"].toDouble() / 1_000_000,
            speedKmh = r["Greitis"].toInt(),
            azimuthDegrees = r["Azimutas"].toInt(),
            tripStartTimeM = if (r["ReisoPradziaMinutemis"].isEmpty()) -1 else r["ReisoPradziaMinutemis"].toInt(),
            timeDeviationS = if (r["NuokrypisSekundemis"].isEmpty()) -1 else r["NuokrypisSekundemis"].toInt(),
            measurementTimestampS = r["MatavimoLaikas"].toInt(),
            K = flags.contains("K"),
            W = flags.contains("W"),
            N = flags.contains("N"),
            Z = flags.contains("Z"),
            D = flags.contains("D"),
            directionType = r["KryptiesTipas"].lowercase().replace(">","-"),
            directionName = r["KryptiesPavadinimas"],
            gtfsTripId = r["ReisoIdGTFS"],
        )
    }

    return buses
}


fun parseCalendarCSV(calendarCSV: String, csvFormat: CSVFormat): List<Calendar> {
    val records = csvFormat.parse(StringReader(calendarCSV)).use { it.records }

    val calendars: List<Calendar> = records.map { r ->
        Calendar(
            serviceId = r["service_id"],
            runsOnMondays = r["monday"] == "1",
            runsOnTuesdays = r["tuesday"] == "1",
            runsOnWednesdays = r["wednesday"] == "1",
            runsOnThursdays = r["thursday"] == "1",
            runsOnFridays = r["friday"] == "1",
            runsOnSaturdays = r["saturday"] == "1",
            runsOnSundays = r["sunday"] == "1",
            startDate = LocalDate.parse( r["start_date"], LocalDate.Formats.ISO_BASIC),
            endDate =  LocalDate.parse( r["end_date"],LocalDate.Formats.ISO_BASIC),
        )
    }

    return calendars
}


fun parseCalendarDatesCSV(calendarDatesCSV: String, csvFormat: CSVFormat): List<CalendarDate> {
    val records = csvFormat.parse(StringReader(calendarDatesCSV)).use { it.records }

    val calendarDates: List<CalendarDate> = records.map { r ->
        CalendarDate(
            serviceId = r["service_id"],
            date = LocalDate.parse(r["date"], LocalDate.Formats.ISO_BASIC),
            exception = ExceptionType.getById(r["exception_type"].toIntOrNull()),
        )
    }

    return calendarDates
}


fun parseRouteCSV(routeCSV: String, csvFormat: CSVFormat): List<Route> {
    val records = csvFormat.parse(StringReader(routeCSV)).use { it.records }

    val routes: List<Route> = records.map { r ->
        Route(
            id = r["route_id"],
            shortName = r["route_short_name"],
            longName = r["route_long_name"],
            routeType = RouteType.getByGtfsOrExtendedGtfsId(r["route_type"].toIntOrNull()),
            url = r["route_url"],
            color = r["route_color"],
            foregroundColor = r["route_text_color"],
            sortOrder = r["route_sort_order"].toIntOrNull() ?: 0,
        )
    }.sortedBy { it.sortOrder }

    return routes
}


fun parseShapeCSV(shapeCSV: String, csvFormat: CSVFormat): List<Shape>  {
    val records = csvFormat.parse(StringReader(shapeCSV)).use { it.records }

    val shapes: List<Shape> = records.map { r ->
        Shape(
            id = r["shape_id"],
            longitude = r["shape_pt_lon"].toDouble(),
            latitude = r["shape_pt_lat"].toDouble(),
            sequence = r["shape_pt_sequence"].toIntOrNull() ?: 0,
        )
    }

    return shapes
}


fun parseStopCSV(stopCSV: String, csvFormat: CSVFormat): List<Stop>  {
    val records = csvFormat.parse(StringReader(stopCSV)).use { it.records }

    val stops: List<Stop> = records.map { r ->
        Stop(
            id = r["stop_id"],
            name = r["stop_name"],
            description = r["stop_desc"],
            longitude = r["stop_lon"].toDouble(),
            latitude = r["stop_lat"].toDouble(),
            url = r["stop_url"],
        )
    }

    return stops
}


fun parseStopTimeCSV(stopTimeCSV: String, csvFormat: CSVFormat): List<StopTime>  {
    val records = csvFormat.parse(StringReader(stopTimeCSV)).use { it.records }

    val stopTimes: List<StopTime> = records.map { r ->
        StopTime(
            tripId = r["trip_id"],
            stopId = r["stop_id"],
            arrivalTime = ServiceTime.parse(r["arrival_time"]),
            departureTime = ServiceTime.parse(r["departure_time"]),
            stopSequence = r["stop_sequence"].toIntOrNull() ?: 0,
            pickupType = BoardingType.getById(r["pickup_type"].toIntOrNull()),
            dropOffType = BoardingType.getById(r["drop_off_type"].toIntOrNull()),
        )
    }

    return stopTimes
}


fun parseTripCSV(tripCSV: String, csvFormat: CSVFormat): List<Trip>  {
    val records = csvFormat.parse(StringReader(tripCSV)).use { it.records }

    val trips: List<Trip> = records.map { r ->
        Trip(
            id = r["trip_id"],
            blockId = r["block_id"],
            routeId = r["route_id"],
            serviceId = r["service_id"],
            shapeId = r["shape_id"],
            directionId = r["direction_id"],
            tripHeadsign = r["trip_headsign"],
            directionName = r["direction_name"],
            bikesAllowed = AllowStatus.getById(r["bikes_allowed"].toIntOrNull()),
            wheelchairAccessible = AllowStatus.getById(r["wheelchair_accessible"].toIntOrNull()),
        )
    }

    return trips
}


fun Application.startPolling() {
    val client = HttpClient(CIO)
    val csvFormat = CSVFormat.DEFAULT.builder().setHeader().setAllowMissingColumnNames(true).build()

    monitor.subscribe(ApplicationStopped) { client.close() }

    launch {
        try {
            val files = getZippedGtfs(client)
            val calendarFile = files["calendar.txt"]
            val newCalendar = if (calendarFile != null) {
                parseCalendarCSV(calendarFile, csvFormat)
            } else {
                emptyList()
            }

            val calendarDatesFile = files["calendar_dates.txt"]
            val newCalendarDates = if (calendarDatesFile != null) {
                parseCalendarDatesCSV(calendarDatesFile, csvFormat)
            } else {
                emptyList()
            }

            val routesFile = files["routes.txt"]
                ?: throw IllegalArgumentException("GTFS feed is missing routes.txt")
            val newRoutes = parseRouteCSV(routesFile, csvFormat)

            val shapesFile = files["shapes.txt"]
            val newShapes = if (shapesFile != null) {
                parseShapeCSV(shapesFile, csvFormat)
            } else {
                emptyList()
            }

            val stopsFile = files["stops.txt"]
                ?: throw IllegalArgumentException("GTFS feed is missing stops.txt")
            val newStops = parseStopCSV(stopsFile, csvFormat)

            val stopTimesFile = files["stop_times.txt"]
                ?: throw IllegalArgumentException("GTFS feed is missing stop_times.txt")
            val newStopTimes = parseStopTimeCSV(stopTimesFile, csvFormat)

            val tripsFile = files["trips.txt"]
                ?: throw IllegalArgumentException("GTFS feed is missing trips.txt")
            val newTrips = parseTripCSV(tripsFile, csvFormat)

            val snapshot = TimetableSnapshot(
                stops = newStops,
                stopTimes = newStopTimes,
                trips = newTrips,
                routes = newRoutes,
                calendars = newCalendar,
                calendarDates = newCalendarDates,
            )
            journeyPlanningService.publish(snapshot)

            calendar = newCalendar
            calendarDates = newCalendarDates
            routes = newRoutes
            shapes = newShapes
            stops = newStops
            stopTimes = newStopTimes
            trips = newTrips
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            environment.log.warn("Initial data load failed", e)
        }
    }

    launch {
        while (isActive) {
            try {
                val busCSV: String = getResource(client, "https://www.stops.lt/vilnius/gps_full.txt")
                currentVehicles = parseBusCSV(busCSV, csvFormat)
            } catch (e: CancellationException) {
                throw(e)
            }
            catch (e: Exception) {
                environment.log.warn("Polling failed; keeping the last successful vehicle data", e)
            }
            delay(POLL_INTERVAL_MS)
        }
    }
}