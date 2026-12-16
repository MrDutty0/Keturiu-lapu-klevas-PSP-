package lt.trafik.app.ride.engine

import lt.trafik.app.model.LatLon
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sqrt

private const val EARTH_M = 6_371_000.0

data class StopProgress(val lastPassedIndex: Int, val ambiguous: Boolean)

class RideTracker(
    private val stops: List<RouteStop>,
    private val config: RideConfig,
    initialPassedIndex: Int = -1,
) {
    init { require(stops.size >= 2) { "A leg needs at least two stops" } }

    private var lastPassed = initialPassedIndex

    fun onFix(fix: GpsFix): StopProgress {
        if (fix.accuracyM > config.maxAccuracyM) return ambiguous()
        val from = max(lastPassed, 0)
        val to = minOf(stops.lastIndex - 1, lastPassed + config.maxStopJump + 1)
        if (from > to) return StopProgress(lastPassed, ambiguous = false)   // already past the last stop

        val segment = (from..to).minBy { distanceToSegmentM(fix.point, stops[it].point, stops[it + 1].point) }
        val offRoute = distanceToSegmentM(fix.point, stops[segment].point, stops[segment + 1].point)
        if (offRoute > config.maxOffRouteM) return ambiguous()

        val nearSegmentStart = distanceM(fix.point, stops[segment].point) <= config.stopRadiusM
        val candidate = if (nearSegmentStart) segment - 1 else segment
        val nearLast = distanceM(fix.point, stops.last().point) <= config.stopRadiusM
        val passedLast = segment == stops.lastIndex - 1 && !nearLast && projectsBeyondEnd(fix.point)
        lastPassed = max(lastPassed, if (passedLast) stops.lastIndex else candidate)
        return StopProgress(lastPassed, ambiguous = false)
    }

    fun isAt(index: Int, fix: GpsFix): Boolean = distanceM(fix.point, stops[index].point) <= config.stopRadiusM

    private fun ambiguous() = StopProgress(lastPassed, ambiguous = true)

    private fun projectsBeyondEnd(p: LatLon): Boolean {
        val a = stops[stops.lastIndex - 1].point
        val b = stops.last().point
        val (ax, ay) = local(a, p); val (bx, by) = local(b, p)
        val dx = bx - ax; val dy = by - ay
        val t = ((0 - ax) * dx + (0 - ay) * dy) / (dx * dx + dy * dy)
        return t > 1.0
    }
}
private fun local(p: LatLon, origin: LatLon): Pair<Double, Double> {
    val x = Math.toRadians(p.lon - origin.lon) * cos(Math.toRadians(origin.lat)) * EARTH_M
    val y = Math.toRadians(p.lat - origin.lat) * EARTH_M
    return x to y
}

fun distanceM(a: LatLon, b: LatLon): Double {
    val (x, y) = local(a, b)
    return sqrt(x * x + y * y)
}

fun distanceToSegmentM(p: LatLon, a: LatLon, b: LatLon): Double {
    val (ax, ay) = local(a, p); val (bx, by) = local(b, p)
    val dx = bx - ax; val dy = by - ay
    val len2 = dx * dx + dy * dy
    val t = if (len2 == 0.0) 0.0 else (((0 - ax) * dx + (0 - ay) * dy) / len2).coerceIn(0.0, 1.0)
    val cx = ax + t * dx; val cy = ay + t * dy
    return sqrt(cx * cx + cy * cy)
}