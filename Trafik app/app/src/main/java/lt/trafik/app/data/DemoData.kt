package lt.trafik.app.data

import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import lt.trafik.app.model.*
import kotlin.time.Duration.Companion.minutes

object DemoData {
    val cathedral = LatLon(54.6857, 25.2876)

    private fun mk(id: String, name: String, lat: Double, lon: Double) = Stop(id, name, lat, lon)

    val stops = listOf(
        mk("stotis", "Stotis", 54.6700, 25.2830),
        mk("katedros", "Katedros a.", 54.6857, 25.2876),
        mk("vilniaus", "Vilniaus g.", 54.6836, 25.2780),
        mk("zaliasis", "Žaliasis tiltas", 54.6893, 25.2914),
        mk("seimyniskiu", "Šeimyniškių g.", 54.6935, 25.2975),
        mk("tuskulenu", "Tuskulėnų g.", 54.6980, 25.3010),
        mk("kalvariju", "Kalvarijų turgus", 54.7028, 25.2999),
        mk("zalgirio", "Žalgirio g.", 54.7060, 25.2960),
        mk("apkasu", "Apkasų g.", 54.7110, 25.2925),
        mk("didlaukio", "Didlaukio g.", 54.7160, 25.2890),
        mk("zirmunu", "Žirmūnų žiedas", 54.7230, 25.2900),
        mk("fabijon", "Fabijoniškės", 54.7370, 25.2330),
        // line 7 towards Antakalnis (second demo route)
        mk("mindaugo", "Karaliaus Mindaugo tiltas", 54.6883, 25.2895),
        mk("kalnu", "Kalnų parkas", 54.6879, 25.2990),
        mk("petro", "Šv. Petro ir Povilo bažnyčia", 54.6923, 25.3055),
        mk("sapiegos", "L. Sapiegos g.", 54.6955, 25.3105),
        mk("vileisio", "P. Vileišio g.", 54.6990, 25.3160),
    )

    fun stop(id: String): Stop = stops.first { it.id == id }
    fun place(id: String): Place = stop(id).let { Place(it.name, it.lat, it.lon, it.id) }

    val l3G = Line("3G", "3G", LineType.BUS, "Stotis – Fabijoniškės")
    val l5G = Line("5G", "5G", LineType.BUS, "Stotis – Santariškės")
    val l35 = Line("35", "35", LineType.BUS, "Katedra – Santariškės")
    val l7 = Line("7", "7", LineType.TROLLEYBUS, "Antakalnis – Stotis")
    val l16 = Line("16", "16", LineType.BUS, "Žalgirio g. – Centras")
    val lines = listOf(l3G, l5G, l35, l7, l16)

    private fun veh(id: String, line: Line, lat: Double, lon: Double, head: String, next: String, delaySec: Int, now: Instant) =
        VehicleInfo(
            vehicle = VehicleState(id, line.id, "trip-$id", lat, lon, 25f, 0, delaySec, null, now),
            lineNumber = line.number, lineType = line.type, headsign = head, nextStopName = next,
        )

    fun vehicles(now: Instant): List<VehicleInfo> = listOf(
        veh(LATE_5G_ID, l5G, 54.6860, 25.2880, "Santariškės", "Žaliasis tiltas", 240, now),
        veh("v1", l3G, 54.6862, 25.2890, "Fabijoniškės", "Žaliasis tiltas", 180, now),
        veh("v1b", l3G, 54.6900, 25.2930, "Stotis", "Katedros a.", 0, now),
        veh("v2", l7, 54.6890, 25.2840, "Antakalnis", "Katedros a.", 60, now),
        veh("v3", l35, 54.6800, 25.2900, "Santariškės", "Vilniaus g.", 0, now),
        veh("v4", l5G, 54.6825, 25.2810, "Stotis", "Arsenalo g.", 0, now),
        veh("v5", l16, 54.6930, 25.2770, "Žalgirio g.", "Vilniaus g.", 0, now),
    )

    fun leg(
        mode: LegMode, from: Place, to: Place, dep: Instant, mins: Int, live: Boolean,
        line: Line? = null, headsign: String? = null, stopCount: Int = 0,
    ) = Leg(
        mode = mode, from = from, to = to, departure = dep, arrival = dep + mins.minutes, isRealtime = live,
        lineId = line?.id, lineNumber = line?.number, tripId = line?.let { "trip-${it.id}" }, headsign = headsign,
        stopIds = if (line != null) List(stopCount + 1) { "${from.stopId}+$it" } else emptyList(),
        path = listOf(from.point, to.point),
    )

    fun option(id: String, legs: List<Leg>) = JourneyOption(
        id = id, departure = legs.first().departure, arrival = legs.last().arrival,
        transfers = (legs.count { it.mode != LegMode.WALK } - 1).coerceAtLeast(0),
        walkTime = legs.filter { it.mode == LegMode.WALK }.sumOf { ((it.arrival - it.departure).inWholeSeconds).toInt() },
        legs = legs,
    )

    val here = Place("My location", cathedral.lat - 0.0010, cathedral.lon - 0.0008)
    val destination = Place("Didlaukio g. 47", 54.7165, 25.2885)

    fun journeys(base: Instant): List<JourneyOption> {
        fun t(m: Int) = base + m.minutes
        val a = option("opt-a", listOf(
            leg(LegMode.WALK, here, place("katedros"), t(3), 4, true),
            leg(LegMode.BUS, place("katedros"), place("kalvariju"), t(9), 8, true, l3G, "Fabijoniškės", 4),
            leg(LegMode.WALK, place("kalvariju"), place("kalvariju"), t(17), 1, true),
            leg(LegMode.BUS, place("kalvariju"), place("didlaukio"), t(20), 6, false, l35, "Santariškės", 5),
            leg(LegMode.WALK, place("didlaukio"), destination, t(26), 2, true),
        ))
        val b = option("opt-b", listOf(
            leg(LegMode.WALK, here, place("vilniaus"), t(6), 5, false),
            leg(LegMode.BUS, place("vilniaus"), place("didlaukio"), t(12), 14, false, l5G, "Santariškės", 9),
            leg(LegMode.WALK, place("didlaukio"), destination, t(26), 6, false),
        ))
        val c = option("opt-c", listOf(
            leg(LegMode.WALK, here, place("katedros"), t(2), 3, true),
            leg(LegMode.BUS, place("katedros"), place("zalgirio"), t(6), 9, true, l7, "Antakalnis", 5),
            leg(LegMode.WALK, place("zalgirio"), place("zalgirio"), t(15), 1, true),
            leg(LegMode.BUS, place("zalgirio"), place("didlaukio"), t(18), 12, true, l16, "Žalgirio g.", 6),
            leg(LegMode.WALK, place("didlaukio"), destination, t(30), 2, true),
        ))
        return listOf(a, b, c)
    }

    const val LATE_5G_ID = "v5g-late"

    val stops5G = listOf("katedros", "zaliasis", "seimyniskiu", "tuskulenu", "kalvariju")

    val stopsSecondLeg = listOf("kalvariju", "zalgirio", "apkasu", "didlaukio")

    fun transferJourney(base: Instant): JourneyOption {
        fun t(m: Int) = base + m.minutes
        return option("opt-transfer", listOf(
            leg(LegMode.WALK, here, place("katedros"), t(1), 3, true),
            leg(LegMode.BUS, place("katedros"), place("kalvariju"), t(5), 8, true, l5G, "Santariškės").copy(stopIds = stops5G),
            leg(LegMode.WALK, place("kalvariju"), place("kalvariju"), t(13), 1, true),
            leg(LegMode.BUS, place("kalvariju"), place("didlaukio"), t(15), 6, true, l35, "Santariškės").copy(stopIds = stopsSecondLeg),
            leg(LegMode.WALK, place("didlaukio"), destination, t(21), 2, true),
        ))
    }

    /** Planned from the late 5G with real-time data: its 12 min already include the 4 min delay (Leg.delay). */
    fun replanFromVehicle(base: Instant): List<JourneyOption> {
        fun t(m: Int) = base + m.minutes
        val r1 = option("replan-16", listOf(
            leg(LegMode.BUS, place("katedros"), place("kalvariju"), t(0), 12, true, l5G, "Santariškės").copy(stopIds = stops5G, delay = 240),
            leg(LegMode.WALK, place("kalvariju"), place("kalvariju"), t(12), 1, true),
            leg(LegMode.BUS, place("kalvariju"), place("didlaukio"), t(19), 7, true, l16, "Žalgirio g.").copy(stopIds = stopsSecondLeg),
            leg(LegMode.WALK, place("didlaukio"), destination, t(26), 2, true),
        ))
        val r2 = option("replan-35-later", listOf(
            leg(LegMode.BUS, place("katedros"), place("kalvariju"), t(0), 12, true, l5G, "Santariškės").copy(stopIds = stops5G, delay = 240),
            leg(LegMode.WALK, place("kalvariju"), place("kalvariju"), t(12), 1, true),
            leg(LegMode.BUS, place("kalvariju"), place("didlaukio"), t(22), 6, false, l35, "Santariškės").copy(stopIds = stopsSecondLeg),
            leg(LegMode.WALK, place("didlaukio"), destination, t(28), 2, true),
        ))
        return listOf(r1, r2)
    }

    // ---------------- second demo route: My location -> Antakalnis, trolleybus 7, no transfer ----------------

    val antakalnis = Place("Antakalnis", 54.7000, 25.3200)

    /** Line 7 stops in the "Antakalnis" direction (FakeServerApi.lineDetails("7")). */
    val line7Stops = listOf("stotis", "katedros", "mindaugo", "kalnu", "petro", "sapiegos", "vileisio")

    /** Board at Katedros a., ride 5 stops, get off at P. Vileišio g. */
    val stops7 = listOf("katedros", "mindaugo", "kalnu", "petro", "sapiegos", "vileisio")

    fun antakalnisJourney(base: Instant): JourneyOption {
        fun t(m: Int) = base + m.minutes
        return option("opt-antakalnis", listOf(
            leg(LegMode.WALK, here, place("katedros"), t(1), 3, true),
            leg(LegMode.TROLLEYBUS, place("katedros"), place("vileisio"), t(5), 10, true, l7, "Antakalnis").copy(stopIds = stops7),
            leg(LegMode.WALK, place("vileisio"), antakalnis, t(15), 4, true),
        ))
    }

    /** Already on trolleybus 7 ("I'm travelling on bus No. X"): one ride to P. Vileišio g., then walk. No transfer. */
    fun antakalnisFromVehicle(base: Instant): JourneyOption {
        fun t(m: Int) = base + m.minutes
        return option("replan-antakalnis", listOf(
            leg(LegMode.TROLLEYBUS, place("katedros"), place("vileisio"), t(0), 10, true, l7, "Antakalnis").copy(stopIds = stops7, delay = 60),
            leg(LegMode.WALK, place("vileisio"), antakalnis, t(10), 4, true),
        ))
    }

    const val TRANSFER_BUS_A_AT_SEC = 35.0
    const val TRANSFER_BUS_B_AT_SEC = 75.0

    fun transferBuses(sinceSec: Double, now: Instant): List<VehicleInfo> = listOf(
        transferBus("v16-a", l16, "Žalgirio g.", TRANSFER_BUS_A_AT_SEC, sinceSec, now),
        transferBus("v16-b", l16, "Žalgirio g.", TRANSFER_BUS_B_AT_SEC, sinceSec, now),
        transferBus("v35-a", l35, "Santariškės", TRANSFER_BUS_A_AT_SEC, sinceSec, now),
        transferBus("v35-b", l35, "Santariškės", TRANSFER_BUS_B_AT_SEC, sinceSec, now),
    )

    private fun transferBus(id: String, line: Line, head: String, atStopSec: Double, sinceSec: Double, now: Instant): VehicleInfo {
        val from = stop("tuskulenu"); val at = stop("kalvariju"); val to = stop("zalgirio")
        val approach = 60.0; val dwell = 30.0; val leave = 60.0
        val t = sinceSec - atStopSec
        fun between(a: Stop, b: Stop, f: Double) = (a.lat + (b.lat - a.lat) * f) to (a.lon + (b.lon - a.lon) * f)
        val (pos, next) = when {
            t < -approach -> (from.lat to from.lon) to at.name
            t < 0 -> between(from, at, 1 + t / approach) to at.name
            t < dwell -> (at.lat to at.lon) to to.name
            t < dwell + leave -> between(at, to, (t - dwell) / leave) to to.name
            else -> (to.lat to to.lon) to to.name
        }
        return veh(id, line, pos.first, pos.second, head, next, 0, now)
    }

    fun riskOptions(base: Instant): List<JourneyOption> {
        fun t(m: Int) = base + m.minutes
        val o1 = option("risk-1", listOf(
            leg(LegMode.BUS, place("tuskulenu"), place("zalgirio"), t(1), 8, true, l3G, "Fabijoniškės", 3),
            leg(LegMode.WALK, place("zalgirio"), place("zalgirio"), t(9), 2, true),
            leg(LegMode.BUS, place("zalgirio"), place("didlaukio"), t(12), 11, true, l16, "Žalgirio g.", 5),
        ))
        val o2 = option("risk-2", listOf(
            leg(LegMode.BUS, place("tuskulenu"), place("kalvariju"), t(1), 6, true, l3G, "Fabijoniškės", 1),
            leg(LegMode.BUS, place("kalvariju"), place("didlaukio"), t(15), 6, false, l35, "Santariškės", 5),
        ))
        return listOf(o1, o2)
    }

    val lateNowRef: Instant get() = Clock.System.now()
}