package lt.trafik.app.ride.engine

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import lt.trafik.app.model.LatLon
import lt.trafik.app.ride.RideAlert
import org.junit.Assert.*
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

class RideTrackerReplayTest {

    private val config = RideConfig()
    private val t0 = Instant.parse("2026-12-14T08:00:00Z")

    private val stops = listOf(
        RouteStop("katedros", "Katedros a.", LatLon(54.6857, 25.2876)),
        RouteStop("zaliasis", "Žaliasis tiltas", LatLon(54.6900, 25.2790)),
        RouteStop("seimyniskiu", "Šeimyniškių g.", LatLon(54.6960, 25.2830)),
        RouteStop("tuskulenu", "Tuskulėnų g.", LatLon(54.7010, 25.2870)),
        RouteStop("kalvariju", "Kalvarijų turgus", LatLon(54.7060, 25.2880)),
    )

    private fun replay(trace: List<GpsFix>): List<StopProgress> {
        val tracker = RideTracker(stops, config)
        return trace.map(tracker::onFix)
    }

    @Test fun `passes every stop in order and ends at the exit stop`() {
        val trace = ReplayPositionSource.alongStops(stops, t0)
        val tracker = RideTracker(stops, config)
        val passed = trace.map(tracker::onFix).filterNot { it.ambiguous }.map { it.lastPassedIndex }
        assertEquals(stops.lastIndex - 1, passed.last())
        assertTrue(tracker.isAt(stops.lastIndex, trace.last()))
        assertEquals(passed.sorted(), passed)
    }

    @Test fun `staying on the bus past the exit gives StayedPastExit`() {
        val beyond = RouteStop("x", "beyond", LatLon(54.7078, 25.2884))
        val trace = ReplayPositionSource.alongStops(stops + beyond, t0)
        val tracker = RideTracker(stops, config)
        val rule = GetOffRule(config.walkingMaxMps)
        val alerts = trace.mapNotNull { fix ->
            val p = tracker.onFix(fix)
            if (p.ambiguous) null else rule.check(0, p.lastPassedIndex, stops.lastIndex, stops.last().name, fix.speedMps)
        }
        assertTrue(alerts.any { it is RideAlert.StayedPastExit })
    }

    @Test fun `get-off alert fires once the stop before the exit is passed, not earlier`() {
        val tracker = RideTracker(stops, config)
        val rule = GetOffRule(config.walkingMaxMps)
        val exit = stops.lastIndex
        val alerts = ReplayPositionSource.alongStops(stops, t0).mapNotNull { fix ->
            val p = tracker.onFix(fix)
            if (p.ambiguous) null else rule.check(0, p.lastPassedIndex, exit, stops[exit].name, fix.speedMps)
        }
        assertTrue(alerts.first() is RideAlert.GetOff)
        assertEquals("Kalvarijų turgus", (alerts.first() as RideAlert.GetOff).stopName)
    }

    @Test fun `bad accuracy fixes are ambiguous and do not move progress`() {
        val noisy = ReplayPositionSource.alongStops(stops, t0).map { it.copy(accuracyM = 200f) }
        val progress = replay(noisy)
        assertTrue(progress.all { it.ambiguous && it.lastPassedIndex == -1 })
    }

    @Test fun `a fix far off the route is ignored`() {
        val tracker = RideTracker(stops, config)
        val farAway = GpsFix(LatLon(54.65, 25.20), 5f, 8f, t0)
        assertTrue(tracker.onFix(farAway).ambiguous)
    }

    @Test fun `transfer risk uses the one minute boarding margin`() {
        val eval = TransferRiskEvaluator(config.boardingMargin)
        val arrive = t0
        assertFalse(eval.evaluate(arrive, 2.minutes, t0 + 3.minutes).atRisk)
        assertTrue(eval.evaluate(arrive, 2.minutes, t0 + 2.minutes).atRisk)
    }

    @Test fun `replay source emits the whole trace`() = runTest {
        val trace = ReplayPositionSource.alongStops(stops, t0)
        assertEquals(trace.size, ReplayPositionSource(trace).fixes().toList().size)
    }
}