package com.example

import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.*

class ServerTest {

    @Test
    fun `parse GPS row into typed vehicle fields`() {
        val bus = parseBusCSV("2,1G,25305101,54694070,11,218,1701 KWNZD,-1,45,\n").single()

        assertEquals(2, bus.vehicleTypeCode)
        assertEquals("1G", bus.route)
        assertEquals(25.305101, bus.longitude, 1e-9)
        assertEquals(54.694070, bus.latitude, 1e-9)
        assertEquals(11, bus.speedKmh)
        assertEquals(218, bus.azimuthDegrees)
        assertEquals("1701", bus.vehicleId)
        assertTrue(bus.K)
        assertTrue(bus.W)
        assertTrue(bus.N)
        assertTrue(bus.Z)
        assertTrue(bus.D)
    }

    @Test
    fun `test root endpoint`() = testApplication {
        // loads default configuration
        configure()
        // verify server root returns 200
        assertEquals(HttpStatusCode.OK, client.get("/").status)
    }

}
