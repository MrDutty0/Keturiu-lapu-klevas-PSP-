package lt.trafik.app.ride.engine

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.datetime.Clock

/**
 * Demo GPS for the offline app (fake API + fake location), so more than one demo route can be ridden:
 *  - if the recorded trace for this leg runs along the leg's stops (the 5G -> 35 demo), it is replayed;
 *  - otherwise (any other demo route, e.g. Katedra -> Antakalnis) GPS is simulated along the leg's stops.
 * [recordedLegs] = ReplayPositionSource.parseLegs(...) of the trace file.
 */
class DemoRidePositionSource(
    private val recordedLegs: List<List<GpsFix>>,
    private val speedUp: Double = 1.0,
    clock: Clock = Clock.System,
    private val log: (String) -> Unit = {},
) : PositionSource {

    private val recorded = ReplayPositionSource(*recordedLegs.toTypedArray(), speedUp = speedUp, log = log)
    private val simulated = SimulatedRidePositionSource(speedUp, clock, log)

    override fun fixes(): Flow<GpsFix> = emptyFlow()

    override fun fixesForLeg(legIndex: Int): Flow<GpsFix> = recorded.fixesForLeg(legIndex)

    override fun fixesAlong(legIndex: Int, stops: List<RouteStop>): Flow<GpsFix> {
        val trace = recordedLegs.getOrNull(legIndex)
        return if (trace != null && matches(trace, stops)) {
            log("leg $legIndex: recorded trace matches the route")
            recorded.fixesForLeg(legIndex)
        } else {
            simulated.fixesAlong(legIndex, stops)
        }
    }

    /** The recorded trace belongs to this route if it starts at the first stop and passes the last one. */
    private fun matches(trace: List<GpsFix>, stops: List<RouteStop>): Boolean {
        if (stops.size < 2 || trace.isEmpty()) return false
        val startsAtFirst = distanceM(trace.first().point, stops.first().point) <= MATCH_RADIUS_M
        val reachesLast = trace.any { distanceM(it.point, stops.last().point) <= MATCH_RADIUS_M }
        return startsAtFirst && reachesLast
    }

    private companion object { const val MATCH_RADIUS_M = 150.0 }
}
