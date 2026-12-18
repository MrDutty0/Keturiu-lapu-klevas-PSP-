package lt.trafik.app.data

import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Clock
import lt.trafik.app.model.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * Contract test: answers recorded from the real backend (src/test/resources/api) must decode into the
 * app's models through HttpServerApi. A tiny HTTP server on localhost plays the backend.
 */
class HttpServerApiTest {
    private class Reply(val status: Int, val body: String)

    private lateinit var server: ServerSocket
    private val replies = mutableMapOf<String, Reply>()
    private val requests = CopyOnWriteArrayList<String>()
    private lateinit var api: HttpServerApi

    private fun fixture(name: String): String = javaClass.getResource("/api/$name")!!.readText()

    private fun answer(path: String, fixtureName: String) {
        replies[path] = Reply(200, fixture(fixtureName))
    }

    @Before
    fun start() {
        server = ServerSocket(0)
        thread(isDaemon = true) {
            while (true) {
                val socket = try { server.accept() } catch (e: IOException) { break }
                socket.use {
                    val input = it.getInputStream().bufferedReader()
                    val requestLine = input.readLine() ?: return@use
                    var length = 0
                    while (true) {
                        val header = input.readLine()
                        if (header.isNullOrEmpty()) break
                        if (header.startsWith("content-length:", ignoreCase = true)) length = header.substringAfter(':').trim().toInt()
                    }
                    val body = CharArray(length)
                    var read = 0
                    while (read < length) read += input.read(body, read, length - read)
                    requests += requestLine + "\n" + String(body)

                    val path = requestLine.split(' ')[1].substringBefore('?')
                    val reply = replies[path] ?: Reply(404, "")
                    val bytes = reply.body.toByteArray(Charsets.UTF_8)
                    val head = "HTTP/1.1 ${reply.status} X\r\nContent-Type: application/json; charset=utf-8\r\n" +
                        "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                    it.getOutputStream().apply { write(head.toByteArray()); write(bytes); flush() }
                }
            }
        }
        api = HttpServerApi("http://127.0.0.1:${server.localPort}/v1", log = {})
    }

    @After
    fun stop() = server.close()

    private fun <T> ApiResult<T>.value(): T {
        assertTrue("Expected success, got $this", this is ApiResult.Success)
        return (this as ApiResult.Success).value
    }

    @Test
    fun `vehicle endpoints decode real backend answers`() = runBlocking {
        answer("/v1/vehicles/nearby", "vehicles_nearby.json")
        answer("/v1/vehicles", "vehicles_line.json")
        answer("/v1/vehicles/3218", "vehicle.json")

        val nearby = api.nearbyVehicles(LatLon(54.6857, 25.2876), 400).value()
        assertTrue(nearby.vehicles.isNotEmpty())
        assertTrue(nearby.vehicles.all { it.distanceM != null && it.headsign.isNotEmpty() })
        assertTrue(requests.last().startsWith("GET /v1/vehicles/nearby?lat=54.6857&lon=25.2876&radius=400 "))

        val onLine = api.vehiclesOnLine("3G").value()
        assertTrue(onLine.isNotEmpty() && onLine.all { it.lineNumber == "3G" && it.vehicle.lineId == "vilnius_expressbus_3G" })

        assertEquals("3218", api.vehicle("3218").value().vehicle.vehicleId)
    }

    @Test
    fun `timetable endpoints decode real backend answers`() = runBlocking {
        answer("/v1/search", "search.json")
        answer("/v1/stops/nearest", "stops_nearest.json")
        answer("/v1/stops/848/departures", "stop_board.json")
        answer("/v1/lines/vilnius_expressbus_3G", "line.json")

        val found = api.search("žirm", "lt").value()
        assertTrue(found.isNotEmpty() && found.all { it.type == SearchResultType.STOP && it.place?.stopId == it.refId })
        assertTrue(requests.last().startsWith("GET /v1/search?q=%C5%BEirm&lang=lt "))

        val nearest = api.nearestStops(LatLon(54.6857, 25.2876)).value()
        assertTrue(nearest.isNotEmpty() && nearest.zipWithNext().all { (a, b) -> a.distanceM <= b.distanceM })

        val board = api.stopBoard("848").value()
        assertEquals("848", board.stop.id)
        assertTrue(board.departures.isNotEmpty() && board.departures.zipWithNext().all { (a, b) -> a.time <= b.time })

        val line = api.lineDetails("vilnius_expressbus_3G").value()
        assertEquals("3G", line.line.number)
        assertEquals(2, line.directions.size)
        assertTrue(line.directions.all { it.stops.size >= 2 && it.departuresFromFirstStop.isNotEmpty() })
    }

    @Test
    fun `journey planning sends the request and decodes the options`() = runBlocking {
        answer("/v1/journeys", "journeys.json")

        val options = api.plan(JourneyRequest(from = LatLon(54.6857, 25.2876), to = LatLon(54.733, 25.258), departAt = Clock.System.now())).value()

        assertTrue(options.isNotEmpty())
        val ride = options.flatMap { it.vehicleLegs }.first()
        assertTrue(ride.stopIds.size >= 2 && ride.lineNumber != null && ride.headsign != null && ride.path.size == ride.stopIds.size)
        assertTrue(options.all { it.arrival > it.departure })
        val sent = requests.last()
        assertTrue(sent.startsWith("POST /v1/journeys "))
        assertTrue(sent.contains("\"to\":{\"lat\":54.733,\"lon\":25.258}") && sent.contains("\"departAt\":"))
    }

    @Test
    fun `errors become ApiError values`() = runBlocking {
        replies["/v1/vehicles/broken"] = Reply(500, "")
        replies["/v1/vehicles/garbage"] = Reply(200, "{")

        assertEquals(ApiResult.Failure(ApiError.NOT_FOUND), api.vehicle("missing"))
        assertEquals(ApiResult.Failure(ApiError.SERVER), api.vehicle("broken"))
        assertEquals(ApiResult.Failure(ApiError.SERVER), api.vehicle("garbage"))

        val closedPort = ServerSocket(0).use { it.localPort }
        val offline = HttpServerApi("http://127.0.0.1:$closedPort/v1", log = {})
        assertEquals(ApiResult.Failure(ApiError.OFFLINE), offline.vehicle("1"))
    }
}
