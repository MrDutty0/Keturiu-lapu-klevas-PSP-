package com.example

import com.example.model.RouteType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FeedFallbackTest {
    @Test
    fun `parse gps txt rows`() {
        val text = "1,4,25313117,54708352,39,24,1674 KZ,-1,45,\n2,3G,25265775,54685071,0,38,4568,-1,45,\n"

        val (trolleybus, bus) = parseGpsTxt(text, measuredAtS = 36_000)

        assertEquals(RouteType.TROLLEYBUS, trolleybus.vehicleType)
        assertEquals("4", trolleybus.route)
        assertEquals("1674", trolleybus.vehicleId)
        assertEquals(25.313117, trolleybus.longitude, 1e-9)
        assertEquals(54.708352, trolleybus.latitude, 1e-9)
        assertEquals(39, trolleybus.speedKmh)
        assertTrue(trolleybus.K && trolleybus.Z && !trolleybus.W)
        assertEquals("", trolleybus.gtfsTripId)
        assertEquals(-1, trolleybus.timeDeviationS)
        assertEquals(36_000, trolleybus.measurementTimestampS)

        assertEquals(RouteType.BUS, bus.vehicleType)
        assertEquals("3G", bus.route)
        assertEquals("4568", bus.vehicleId)
    }

    @Test
    fun `measurement age wraps around midnight`() {
        assertEquals(30, measurementAgeS(measuredAtS = 86_390, nowS = 20))
        assertEquals(-5, measurementAgeS(measuredAtS = 105, nowS = 100))
        // Measured at 18:46 yesterday, now 10:45: the feed has not changed for 16 hours.
        assertTrue(kotlin.math.abs(measurementAgeS(measuredAtS = 67_574, nowS = 38_700)) > MAX_FEED_AGE_S)
    }

    @Test
    fun `a feed is fresh when any vehicle was measured in the last five minutes`() {
        val old = parseGpsTxt("2,3G,25265775,54685071,0,38,4568,-1,45,", measuredAtS = 30_000)
        val new = parseGpsTxt("2,3G,25265775,54685071,0,38,4569,-1,45,", measuredAtS = 36_000)

        assertFalse(isFeedFresh(old, nowS = 36_100))
        assertTrue(isFeedFresh(old + new, nowS = 36_100))
    }
}
