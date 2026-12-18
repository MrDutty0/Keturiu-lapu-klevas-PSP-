package com.example

import com.example.api.JourneyOption
import com.example.api.LegMode
import com.example.api.LineDetails
import com.example.api.SearchResult
import com.example.api.SearchResultType
import com.example.api.StopBoard
import com.example.api.VehicleInfo
import com.example.api.VehiclesSnapshot
import com.example.api.configureAppApi
import com.example.api.nowSecondsOfDay
import com.example.api.todayVilnius
import com.example.model.AllowStatus
import com.example.model.BoardingType
import com.example.model.Bus
import com.example.model.Calendar
import com.example.model.Route
import com.example.model.RouteType
import com.example.model.ServiceTime
import com.example.model.Stop
import com.example.model.StopTime
import com.example.model.Trip
import com.example.planner.TimetableSnapshot
import com.example.planner.journeyPlanningService
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.datetime.toKotlinLocalDate
import kotlinx.serialization.json.Json
import java.time.Duration
import java.time.Instant
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// A tiny made-up network: four stops on a north-south street, line 3G both ways,
// and two different lines numbered "1" (a bus and a trolleybus).
class AppApiTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val lon = 25.28
    private val stopA = Stop("A", "Katedros aikštė", "į šiaurę", lon, 54.680, "")
    private val stopB = Stop("B", "Žaliasis tiltas", "į šiaurę", lon, 54.686, "")
    private val stopC = Stop("C", "Žirmūnų st.", "į šiaurę", lon, 54.692, "")
    private val stopD = Stop("D", "Fabijoniškės", "galas", lon, 54.698, "")

    private var startS = 0

    private fun route(id: String, number: String, type: RouteType) =
        Route(id, number, "Linija $number", type, "", "", "", 0)

    private fun trip(id: String, routeId: String, direction: String, headsign: String) =
        Trip(id, "", routeId, "S", "", direction, headsign, "", AllowStatus.NO_INFO, AllowStatus.NO_INFO)

    // Two minutes between stops; no boarding at the last stop, no alighting at the first.
    private fun times(tripId: String, stopIds: List<String>, firstDepartureS: Int) = stopIds.mapIndexed { i, stopId ->
        val time = ServiceTime(firstDepartureS + i * 120)
        StopTime(
            tripId, stopId, i + 1, time, time,
            pickupType = if (i == stopIds.lastIndex) BoardingType.INACTIVE else BoardingType.ACTIVE,
            dropOffType = if (i == 0) BoardingType.INACTIVE else BoardingType.ACTIVE,
        )
    }

    private fun bus(id: String, line: String, type: RouteType, lat: Double, azimuth: Int, tripId: String = "", delayS: Int = -1, ageS: Int = 0) = Bus(
        vehicleType = type, gtfsTripId = tripId, route = line, longitude = lon, latitude = lat, speedKmh = 20,
        azimuthDegrees = azimuth, vehicleId = id, directionType = "", directionName = "", tripStartTimeM = -1,
        timeDeviationS = delayS, measurementTimestampS = Math.floorMod(nowSecondsOfDay() - ageS, 86_400),
        K = false, W = false, N = false, Z = false, D = false,
    )

    @BeforeTest
    fun loadNetwork() {
        startS = nowSecondsOfDay() + 300
        val today = todayVilnius()
        calendar = listOf(Calendar("S", true, true, true, true, true, true, true,
            today.minusDays(30).toKotlinLocalDate(), today.plusDays(30).toKotlinLocalDate()))
        calendarDates = emptyList()
        routes = listOf(
            route("vilnius_expressbus_3G", "3G", RouteType.BUS),
            route("vilnius_trol_1", "1", RouteType.TROLLEYBUS),
            route("vilnius_bus_1", "1", RouteType.BUS),
        )
        stops = listOf(stopA, stopB, stopC, stopD)
        trips = listOf(
            trip("north-1", "vilnius_expressbus_3G", "0", "Fabijoniškės"),
            trip("north-2", "vilnius_expressbus_3G", "0", "Fabijoniškės"),
            trip("south-1", "vilnius_expressbus_3G", "1", "Katedra"),
            trip("trol-1", "vilnius_trol_1", "0", "Stotis"),
            trip("bus-1", "vilnius_bus_1", "0", "Oro uostas"),
        )
        stopTimes = times("north-1", listOf("A", "B", "C", "D"), startS) +
            times("north-2", listOf("A", "B", "C", "D"), startS + 1_200) +
            times("south-1", listOf("D", "C", "B", "A"), startS) +
            times("trol-1", listOf("A", "B"), startS) +
            times("bus-1", listOf("C", "D"), startS)
        currentVehicles = listOf(
            bus("1001", "3G", RouteType.BUS, 54.683, azimuth = 0, tripId = "north-1", delayS = 120),
            bus("1002", "3G", RouteType.BUS, 54.689, azimuth = 180),
            bus("1003", "3G", RouteType.BUS, 54.6801, azimuth = 0, ageS = 3_600),
            bus("2001", "1", RouteType.TROLLEYBUS, 54.6805, azimuth = 0),
            bus("2002", "1", RouteType.BUS, 54.740, azimuth = 0),
        )
        journeyPlanningService.publish(TimetableSnapshot(stops, stopTimes, trips, routes, calendar, calendarDates))
    }

    private fun api(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            configureSerialization()
            configureAppApi()
        }
        block()
    }

    @Test
    fun `nearby vehicles are fresh, sorted and carry direction and next stop`() = api {
        val body = client.get("/v1/vehicles/nearby?lat=54.680&lon=$lon&radius=1500").bodyAsText()
        val snapshot = json.decodeFromString<VehiclesSnapshot>(body)

        assertTrue(snapshot.liveDataAvailable)
        assertEquals(listOf("2001", "1001", "1002"), snapshot.vehicles.map { it.vehicle.vehicleId })

        val onTrip = snapshot.vehicles.first { it.vehicle.vehicleId == "1001" }
        assertEquals("vilnius_expressbus_3G", onTrip.vehicle.lineId)
        assertEquals("north-1", onTrip.vehicle.tripId)
        assertEquals("Fabijoniškės", onTrip.headsign)
        assertEquals(120, onTrip.vehicle.delay)
        assertEquals("B", onTrip.vehicle.nextStopId)
        assertTrue(Duration.between(Instant.parse(onTrip.vehicle.reportedAt), Instant.now()).abs().seconds < 5)

        // No trip id: the direction comes from where the vehicle is and which way it points.
        val guessed = snapshot.vehicles.first { it.vehicle.vehicleId == "1002" }
        assertNull(guessed.vehicle.tripId)
        assertNull(guessed.vehicle.delay)
        assertEquals("Katedra", guessed.headsign)
        assertEquals("B", guessed.vehicle.nextStopId)
    }

    @Test
    fun `vehicles on a line keep buses and trolleybuses apart`() = api {
        val body = client.get("/v1/vehicles?line=1").bodyAsText()
        val vehicles = json.decodeFromString<List<VehicleInfo>>(body).associateBy { it.vehicle.vehicleId }

        assertEquals(setOf("2001", "2002"), vehicles.keys)
        assertEquals("vilnius_trol_1", vehicles.getValue("2001").vehicle.lineId)
        assertEquals("vilnius_bus_1", vehicles.getValue("2002").vehicle.lineId)
    }

    @Test
    fun `one vehicle is found by id, also when stale`() = api {
        val stale = json.decodeFromString<VehicleInfo>(client.get("/v1/vehicles/1003").bodyAsText())
        assertTrue(Duration.between(Instant.parse(stale.vehicle.reportedAt), Instant.now()).seconds > 3_000)

        assertEquals(HttpStatusCode.NotFound, client.get("/v1/vehicles/9999").status)
    }

    @Test
    fun `search finds lines and stops without Lithuanian letters`() = api {
        val stops = json.decodeFromString<List<SearchResult>>(client.get("/v1/search?q=zirmunu&lang=lt").bodyAsText())
        assertEquals("Žirmūnų st.", stops.single().name)
        assertEquals("C", stops.single().place?.stopId)

        val lines = json.decodeFromString<List<SearchResult>>(client.get("/v1/search?q=3g&lang=lt").bodyAsText())
        assertEquals(SearchResultType.LINE, lines.first().type)
        assertEquals("vilnius_expressbus_3G", lines.first().refId)
    }

    @Test
    fun `stop board adds live delays and skips trips that end at the stop`() = api {
        val board = json.decodeFromString<StopBoard>(client.get("/v1/stops/A/departures").bodyAsText())

        // Sorted by expected time: north-1 is scheduled first but runs 2 minutes late.
        assertEquals(listOf("trol-1", "north-1", "north-2"), board.departures.map { it.tripId })
        val late = board.departures[1]
        assertTrue(late.isRealtime)
        assertEquals(120, late.delay)
        assertEquals(120, Duration.between(Instant.parse(late.scheduled), Instant.parse(late.expected!!)).seconds)
        assertFalse(board.departures.last().isRealtime)

        assertEquals(HttpStatusCode.NotFound, client.get("/v1/stops/nope/departures").status)
    }

    @Test
    fun `line details list both directions with ordered stops`() = api {
        val line = json.decodeFromString<LineDetails>(client.get("/v1/lines/vilnius_expressbus_3G").bodyAsText())

        assertEquals("3G", line.line.number)
        assertEquals(listOf("Fabijoniškės", "Katedra"), line.directions.map { it.headsign })
        assertEquals(listOf("A", "B", "C", "D"), line.directions.first().stops.map { it.id })
        assertEquals(2, line.directions.first().departuresFromFirstStop.size)

        assertEquals(HttpStatusCode.NotFound, client.get("/v1/lines/nope").status)
    }

    @Test
    fun `journeys use the planner and report the live delay of the bus`() = api {
        val response = client.post("/v1/journeys") {
            contentType(ContentType.Application.Json)
            setBody("""{"from":{"lat":54.680,"lon":$lon},"to":{"lat":54.698,"lon":$lon}}""")
        }
        val options = json.decodeFromString<List<JourneyOption>>(response.bodyAsText())
        val ride = assertNotNull(options.flatMap { it.legs }.firstOrNull { it.tripId == "north-1" })

        assertEquals(LegMode.BUS, ride.mode)
        assertEquals("3G", ride.lineNumber)
        assertEquals("Fabijoniškės", ride.headsign)
        assertEquals(listOf("A", "B", "C", "D"), ride.stopIds)
        assertTrue(ride.isRealtime)
        assertEquals(120, ride.delay)

        val bad = client.post("/v1/journeys") {
            contentType(ContentType.Application.Json)
            setBody("""{"to":{"lat":54.698,"lon":$lon}}""")
        }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
    }
}
