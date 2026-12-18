package lt.trafik.app.data

import kotlinx.coroutines.delay
import kotlinx.datetime.*
import lt.trafik.app.model.*
import lt.trafik.app.util.normalized
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class FakeServerApi(private val clock: Clock = Clock.System) : ServerApi {
    private val zone = TimeZone.of("Europe/Vilnius")

    private var transferStartedAt: Instant? = null
    private var lastTransferQueryAt: Instant? = null

    private fun transferBuses(ask: Boolean): List<VehicleInfo> {
        val now = clock.now()
        if (ask) {
            val last = lastTransferQueryAt
            if (transferStartedAt == null || last == null || now - last > 60.seconds) transferStartedAt = now
            lastTransferQueryAt = now
        }
        val started = transferStartedAt ?: return emptyList()
        return DemoData.transferBuses((now - started).inWholeMilliseconds / 1000.0, now)
    }

    private val searchable: List<SearchResult> = buildList {
        DemoData.stops.forEach { add(SearchResult(SearchResultType.STOP, it.name, null, it.id, DemoData.place(it.id))) }
        DemoData.lines.forEach { add(SearchResult(SearchResultType.LINE, it.number, it.name, it.id)) }
        add(SearchResult(SearchResultType.PLACE, "Žirmūnai", "Vilnius district", null, Place("Žirmūnai", 54.7230, 25.2990)))
        add(SearchResult(SearchResultType.ADDRESS, "Žirmūnų g.", "Street", null, Place("Žirmūnų g.", 54.7200, 25.2960)))
        add(SearchResult(SearchResultType.ADDRESS, "Žirmūnų g. 70", null, null, Place("Žirmūnų g. 70", 54.7215, 25.2975)))
        add(SearchResult(SearchResultType.ADDRESS, "Didlaukio g. 47", null, null, DemoData.destination))
        add(SearchResult(SearchResultType.PLACE, "Vilnius Cathedral", "Katedros a.", null, Place("Vilnius Cathedral", 54.6857, 25.2876)))
        add(SearchResult(SearchResultType.PLACE, "Antakalnis", "Vilnius district", null, DemoData.antakalnis))
    }

    override suspend fun search(text: String, lang: String): ApiResult<List<SearchResult>> {
        delay(150)
        val q = text.normalized().trim()
        return ApiResult.Success(searchable.filter { it.name.normalized().contains(q) }.take(8))
    }

    private fun dep(i: Int, line: Line, head: String, inMin: Int, delaySec: Int?, now: Instant): Departure {
        val expected = now + inMin.minutes
        val live = delaySec != null
        return Departure(
            tripId = "t$i", lineId = line.id, lineNumber = line.number, lineType = line.type, headsign = head,
            scheduled = if (live) expected - delaySec!!.seconds else expected,
            expected = if (live) expected else null, delay = delaySec, isRealtime = live,
        )
    }

    override suspend fun nearestStops(point: LatLon): ApiResult<List<NearbyStop>> {
        delay(250)
        val now = Clock.System.now()
        return ApiResult.Success(listOf(
            NearbyStop(DemoData.stop("katedros"), 120, listOf(
                dep(1, DemoData.l3G, "Fabijoniškės", 2, 180, now),
                dep(2, DemoData.l5G, "Stotis", 6, 0, now),
                dep(3, DemoData.l35, "Santariškės", 9, 0, now),
            )),
            NearbyStop(DemoData.stop("vilniaus"), 260, listOf(
                dep(4, DemoData.l7, "Antakalnis", 6, null, now),
                dep(5, DemoData.l16, "Žalgirio g.", 14, null, now),
            )),
        ))
    }

    override suspend fun stopBoard(stopId: String): ApiResult<StopBoard> {
        delay(250)
        val now = Clock.System.now()
        return ApiResult.Success(StopBoard(
            stop = DemoData.stops.firstOrNull { it.id == stopId } ?: DemoData.stop("katedros"),
            departures = listOf(
                dep(1, DemoData.l3G, "Fabijoniškės", 9, 180, now),
                dep(2, DemoData.l5G, "Stotis", 8, 0, now),
                dep(3, DemoData.l35, "Santariškės", 12, null, now),
                dep(4, DemoData.l7, "Antakalnis", 14, 60, now),
                dep(5, DemoData.l3G, "Fabijoniškės", 21, null, now),
            ),
            liveDataAvailable = true,
        ))
    }

    override suspend fun lineDetails(lineId: String): ApiResult<LineDetails> {
        delay(250)
        val line = DemoData.lines.firstOrNull { it.id == lineId } ?: DemoData.l3G
        // line 7 goes to Antakalnis; every other demo line uses the Stotis - Fabijoniškės corridor
        val (head, forwardIds) = if (line.id == DemoData.l7.id) "Antakalnis" to DemoData.line7Stops
        else "Fabijoniškės" to listOf(
            "stotis", "katedros", "zaliasis", "seimyniskiu", "tuskulenu", "kalvariju",
            "zalgirio", "apkasu", "didlaukio", "zirmunu", "fabijon",
        )
        val forward = forwardIds.map { DemoData.stop(it) }
        val today = Clock.System.todayIn(zone)
        val times = buildList {
            for (h in 5..22) for (m in listOf(6, 18, 30, 42, 54)) add(LocalDateTime(today, LocalTime(h, m)).toInstant(zone))
        }
        return ApiResult.Success(LineDetails(line, listOf(
            LineDirection(0, head, forward, times),
            LineDirection(1, "Stotis", forward.reversed(), times),
        )))
    }

    override suspend fun nearbyVehicles(point: LatLon, radiusM: Int): ApiResult<VehiclesSnapshot> {
        delay(150)
        val list = DemoData.vehicles(Clock.System.now()).mapIndexed { i, v -> v.copy(distanceM = 80 + i * 90) }
        return ApiResult.Success(VehiclesSnapshot(list, true))
    }

    override suspend fun vehiclesOnLine(lineNumber: String): ApiResult<List<VehicleInfo>> {
        delay(200)
        val number = lineNumber.trim()
        val transfer = if (number == "16" || number == "35") transferBuses(ask = true) else emptyList()
        return ApiResult.Success((DemoData.vehicles(Clock.System.now()) + transfer).filter { it.lineNumber.equals(number, true) })
    }

    override suspend fun vehicle(vehicleId: String): ApiResult<VehicleInfo> {
        val v = (DemoData.vehicles(Clock.System.now()) + transferBuses(ask = false)).firstOrNull { it.vehicle.vehicleId == vehicleId }
        return if (v != null) ApiResult.Success(v) else ApiResult.Failure(ApiError.NOT_FOUND)
    }

    override suspend fun plan(request: JourneyRequest): ApiResult<List<JourneyOption>> {
        delay(700)
        val base = request.departAt ?: Clock.System.now()
        // second demo route: Antakalnis / trolleybus 7 -> one ride, no transfer
        val toAntakalnis = near(request.to, DemoData.antakalnis.point, 1500.0)
        val vehicleId = request.fromVehicleId
        if (vehicleId != null) {
            val onLine7 = DemoData.vehicles(base).any { it.vehicle.vehicleId == vehicleId && it.lineNumber == DemoData.l7.number }
            return ApiResult.Success(
                if (onLine7 || toAntakalnis) listOf(DemoData.antakalnisFromVehicle(base)) else DemoData.replanFromVehicle(base),
            )
        }
        if (toAntakalnis) return ApiResult.Success(listOf(DemoData.antakalnisJourney(base)))
        return ApiResult.Success(listOf(DemoData.transferJourney(base)) + DemoData.journeys(base))
    }

    /** Rough flat distance check, enough for picking a demo route. */
    private fun near(a: LatLon, b: LatLon, meters: Double): Boolean {
        val dy = (a.lat - b.lat) * 111_000.0
        val dx = (a.lon - b.lon) * 111_000.0 * kotlin.math.cos(Math.toRadians(a.lat))
        return dx * dx + dy * dy <= meters * meters
    }

    override suspend fun changes(sinceVersion: Int): ApiResult<ChangeList> {
        val from = Clock.System.todayIn(zone).plus(7, DateTimeUnit.DAY)
        return ApiResult.Success(ChangeList(2, listOf(
            Change(2, ChangeType.STOP, "3G", "katedros", from, "Line 3G will not stop here from $from."),
        )))
    }
}
