package lt.trafik.app.ride.engine

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Clock
import lt.trafik.app.data.ApiResult
import lt.trafik.app.data.DemoData
import lt.trafik.app.data.FakeServerApi
import lt.trafik.app.model.JourneyOption
import lt.trafik.app.model.LatLon
import lt.trafik.app.model.LegMode
import lt.trafik.app.model.VehicleInfo
import org.junit.Assert.*
import org.junit.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Guided 5G ride (Katedros a. -> Kalvarijų turgus) replayed along the real demo stops. */
@OptIn(ExperimentalCoroutinesApi::class)
class GuidedRideReplayTest {
    private val api = FakeServerApi()
    private val config = RideConfig(transferCheckInterval = 5.seconds, vehiclePollInterval = 3.seconds)
    private val now = Clock.System.now()
    private val journey = DemoData.transferJourney(now)
    private val mapper = RideUiStateMapper(Clock.System, config)

    private fun late5G(delaySec: Int = 240): VehicleInfo = DemoData.vehicles(now)
        .first { it.vehicle.vehicleId == DemoData.LATE_5G_ID }
        .let { it.copy(vehicle = it.vehicle.copy(delay = delaySec)) }

    private suspend fun stops5G(): List<RouteStop> =
        (api.lineDetails("5G") as ApiResult.Success).value.directions[0].stops
            .filter { it.id in DemoData.stops5G }.map { RouteStop(it.id, it.name, LatLon(it.lat, it.lon)) }

    // ------------------------------------------------------------ stop count

    @Test fun `guided ride standing at the boarding stop - next stop is the following one`() = runTest {
        val stops = stops5G()
        val trace = ReplayPositionSource.alongStops(stops, now)          // starts with 15 s dwell at Katedros a.
        val session = InRideSessionFactory(api, ServerRouteLoader(api), ReplayPositionSource(trace), Clock.System, config, false)
            .create(late5G(), journey, backgroundScope)
        session.start()

        advanceTimeBy(5_000)                                               // still standing at the boarding stop
        val ui = mapper.map(session.snapshot.value)
        assertEquals("Žaliasis tiltas", ui.nextStopName)
        assertEquals(4, ui.stopsLeft)                                      // Žaliasis, Šeimyniškių, Tuskulėnų, Kalvarijų
        assertEquals("Kalvarijų turgus", ui.exitStopName)
        session.stop()
    }

    @Test fun `guided ride - stops left counts down to zero at the exit`() = runTest {
        val stops = stops5G()
        val trace = ReplayPositionSource.alongStops(stops, now)
        val session = InRideSessionFactory(api, ServerRouteLoader(api), ReplayPositionSource(trace), Clock.System, config, false)
            .create(late5G(), journey, backgroundScope)
        session.start()

        val seen = mutableListOf<Int?>()
        repeat(trace.size) {
            advanceTimeBy(1_000)
            seen += mapper.map(session.snapshot.value).stopsLeft
        }
        val counts = seen.filterNotNull().distinct()
        assertEquals(listOf(4, 3, 2, 1), counts)                           // last passed = Tuskulėnų -> 1 left (the exit)
        session.stop()
    }

    // ------------------------------------------------------------ delay counted once

    /** The journey the planner returns when it already knows the 5G is 4 min late (real-time leg). */
    private fun plannedWithDelay(): JourneyOption {
        val shifted = journey.legs.map { leg ->
            when {
                leg.lineNumber == "5G" -> leg.copy(arrival = leg.arrival + 4.minutes, delay = 240)
                leg.mode == LegMode.WALK && leg.from.stopId == "kalvariju" && leg.to.stopId == "kalvariju" ->
                    leg.copy(departure = leg.departure + 4.minutes, arrival = leg.arrival + 4.minutes)
                leg.lineNumber == "35" -> leg.copy(departure = leg.departure + 4.minutes, arrival = leg.arrival + 4.minutes)
                else -> leg
            }
        }
        return journey.copy(legs = shifted, arrival = shifted.last().arrival)
    }

    private fun watch() = TransferWatch(api, TransferRiskEvaluator(config.boardingMargin), ReplanAdvisor(api, Clock.System))

    @Test fun `delay already in a real-time plan is not added again`() = runTest {
        // 5G arrives 13+4 = 17, walk 1, margin 1 -> ready at 19; the 35 leaves at 19 -> exactly enough
        assertNull(watch().check(plannedWithDelay(), 0, late5G(240)))
    }

    @Test fun `only the extra delay since planning counts`() = runTest {
        // planned with 4 min, now 6 min late -> 2 min extra -> ready at 21 > 19 -> at risk
        val risk = watch().check(plannedWithDelay(), 0, late5G(360))
        assertNotNull(risk)
        assertEquals(6, risk!!.delayMinutes)                               // the message still shows the real delay
    }

    @Test fun `scheduled plan (no delay inside) still adds the full delay`() = runTest {
        assertNotNull(watch().check(journey, 0, late5G(240)))
    }

    @Test fun `ETA at exit is not shifted twice for a real-time plan`() {
        val snap = SessionSnapshot(late5G(240), plannedWithDelay(), stops = listOf(
            RouteStop("katedros", "Katedros a.", LatLon(54.6857, 25.2876)),
            RouteStop("kalvariju", "Kalvarijų turgus", LatLon(54.7028, 25.2999)),
        ), lastPassed = 0)
        val ui = mapper.map(snap)
        assertEquals(now + 17.minutes, ui.etaAtExit)
        assertEquals(2, ui.nextTransfer!!.minutesToChange)                 // arrive 17, 35 leaves 19
    }
}
