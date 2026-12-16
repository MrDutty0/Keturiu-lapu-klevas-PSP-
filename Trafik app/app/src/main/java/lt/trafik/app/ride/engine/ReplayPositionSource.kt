package lt.trafik.app.ride.engine

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.datetime.Instant
import lt.trafik.app.model.LatLon
import kotlin.time.Duration.Companion.seconds

class ReplayPositionSource(
    vararg legs: List<GpsFix>,
    private val speedUp: Double = 1.0,
    private val log: (String) -> Unit = {},
) : PositionSource {
    private val legs: List<List<GpsFix>> = legs.toList()

    override fun fixes(): Flow<GpsFix> = fixesForLeg(0)

    override fun fixesForLeg(legIndex: Int): Flow<GpsFix> {
        val trace = legs.getOrNull(legIndex)
        log("replay leg $legIndex: ${trace?.size ?: 0} fixes (trace file has ${legs.size} legs)")
        if (trace == null) return emptyFlow()
        return flow {
            var previous: Instant? = null
            for (fix in trace) {
                previous?.let { delay((fix.time - it) / speedUp) }
                emit(fix)
                previous = fix.time
            }
        }
    }

    companion object {

        fun parseCsv(text: String): List<GpsFix> = parseLegs(text).flatten()

        fun parseLegs(text: String): List<List<GpsFix>> {
            val legs = mutableListOf(mutableListOf<GpsFix>())
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                when {
                    line.startsWith("#leg") -> legs += mutableListOf<GpsFix>()
                    line.isEmpty() || line.startsWith("#") -> {}
                    else -> legs.last() += parseLine(line)
                }
            }
            return legs.filter { it.isNotEmpty() }
        }

        private fun parseLine(line: String): GpsFix {
            val c = line.split(',')
            return GpsFix(
                point = LatLon(c[1].toDouble(), c[2].toDouble()),
                accuracyM = c[3].toFloat(),
                speedMps = c.getOrNull(4)?.toFloatOrNull(),
                time = Instant.fromEpochMilliseconds(c[0].toLong()),
            )
        }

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