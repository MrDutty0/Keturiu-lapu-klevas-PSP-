package lt.trafik.app.ride.engine

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.datetime.Clock
import lt.trafik.app.model.LatLon
import kotlin.time.Duration.Companion.seconds

/**
 * Fake GPS for rides against the REAL backend on an emulator: for each leg it drives along the leg's
 * real stops (from the server), waits at the exit stop and then walks away, so the engine sees
 * "arrived -> got off" and moves on to the transfer / final walk. No recorded trace needed.
 * [speedUp] 3.0 = three times faster than real time.
 */
class SimulatedRidePositionSource(
    private val speedUp: Double = 1.0,
    private val clock: Clock = Clock.System,
    private val log: (String) -> Unit = {},
) : PositionSource {

    override fun fixes(): Flow<GpsFix> = emptyFlow()

    override fun fixesAlong(legIndex: Int, stops: List<RouteStop>): Flow<GpsFix> {
        log("simulated leg $legIndex along ${stops.size} stops")
        if (stops.size < 2) return emptyFlow()
        val ride = ReplayPositionSource.alongStops(stops, clock.now())
        val trace = ride + walkAway(stops, ride.last().time)
        return flow {
            var previous = trace.first().time
            for (fix in trace) {
                delay((fix.time - previous) / speedUp)
                emit(fix)
                previous = fix.time
            }
        }
    }

    /** 50 s of walking (1.3 m/s) on from the exit stop, in the direction the bus came. */
    private fun walkAway(stops: List<RouteStop>, start: kotlinx.datetime.Instant): List<GpsFix> {
        val a = stops[stops.lastIndex - 1].point
        val b = stops.last().point
        val length = distanceM(a, b).coerceAtLeast(1.0)
        return (1..50).map { s ->
            val f = 1.3 * s / length
            GpsFix(LatLon(b.lat + (b.lat - a.lat) * f, b.lon + (b.lon - a.lon) * f), 10f, 1.3f, start + s.seconds)
        }
    }
}
