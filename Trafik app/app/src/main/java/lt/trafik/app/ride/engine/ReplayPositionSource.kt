package lt.trafik.app.ride.engine

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.datetime.Instant
import lt.trafik.app.model.LatLon
import kotlin.time.Duration.Companion.seconds

class ReplayPositionSource(private val trace: List<GpsFix>, private val speedUp: Double = 1.0) : PositionSource {

    override fun fixes(): Flow<GpsFix> = flow {
        var previous: Instant? = null
        for (fix in trace) {
            previous?.let { delay((fix.time - it) / speedUp) }
            emit(fix)
            previous = fix.time
        }
    }

    companion object {
        fun parseCsv(text: String): List<GpsFix> = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { line ->
                val c = line.split(',')
                GpsFix(
                    point = LatLon(c[1].toDouble(), c[2].toDouble()),
                    accuracyM = c[3].toFloat(),
                    speedMps = c.getOrNull(4)?.toFloatOrNull(),
                    time = Instant.fromEpochMilliseconds(c[0].toLong()),
                )
            }.toList()

        fun alongStops(stops: List<RouteStop>, start: Instant, speedMps: Double = 8.0, dwellSec: Int = 15): List<GpsFix> {
            val out = mutableListOf<GpsFix>()
            var t = start
            fun add(p: LatLon, v: Float) { out += GpsFix(p, 10f, v, t); t += 1.seconds }
            for (i in 0 until stops.lastIndex) {
                val a = stops[i].point; val b = stops[i + 1].point
                repeat(dwellSec) { add(a, 0f) }
                val steps = (distanceM(a, b) / speedMps).toInt().coerceAtLeast(1)
                for (k in 1..steps) {
                    val f = k.toDouble() / steps
                    add(LatLon(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f), speedMps.toFloat())
                }
            }
            repeat(dwellSec) { add(stops.last().point, 0f) }
            return out
        }
    }
}