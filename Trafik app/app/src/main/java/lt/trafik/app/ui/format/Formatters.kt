package lt.trafik.app.ui.format

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import lt.trafik.app.R
import lt.trafik.app.model.LineType
import lt.trafik.app.model.VehicleInfo
import java.util.Locale
import kotlin.math.abs

object Fmt {
    val zone: TimeZone = TimeZone.of("Europe/Vilnius")

    /** 24-hour "09:36" as in the wireframes. */
    fun hhmm(i: Instant): String {
        val t = i.toLocalDateTime(zone)
        return String.format(Locale.ROOT, "%02d:%02d", t.hour, t.minute)
    }

    /** Rounded-up minutes for a duration in seconds. */
    fun mins(sec: Int): Int = (abs(sec) + 59) / 60

    fun minutesUntil(i: Instant, now: Instant = Clock.System.now()): Int =
        ((i - now).inWholeSeconds / 60).toInt().coerceAtLeast(0)
}

@Composable
fun plural(id: Int, count: Int): String = LocalContext.current.resources.getQuantityString(id, count, count)

fun Context.plural(id: Int, count: Int): String = resources.getQuantityString(id, count, count)

/** "Bus 3G towards Fabijoniškės" / "Trolleybus 7 towards Antakalnis" (follows phone language). */
@Composable
fun vehicleTitle(lineNumber: String, type: LineType, headsign: String): String =
    stringResource(if (type == LineType.BUS) R.string.vehicle_title_bus else R.string.vehicle_title_trolleybus, lineNumber, headsign)

@Composable
fun VehicleInfo.title(): String = vehicleTitle(lineNumber, lineType, headsign)

/** "3 min late" / "on time" / "2 min early" (UI decision 2), or null when there is no delay data. */
@Composable
fun delayText(delaySec: Int?): String? {
    if (delaySec == null) return null
    val m = Fmt.mins(delaySec)
    return when {
        delaySec >= 60 -> stringResource(R.string.delay_late, m)
        delaySec <= -60 -> stringResource(R.string.delay_early, m)
        else -> stringResource(R.string.delay_on_time)
    }
}
