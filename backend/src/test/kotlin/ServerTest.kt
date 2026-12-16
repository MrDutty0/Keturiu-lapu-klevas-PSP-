package com.example

import com.example.model.RouteType
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import org.apache.commons.csv.CSVFormat
import kotlin.test.*

class ServerTest {

    @Test
    fun `parse GPS row into typed vehicle fields`() {
        val csvFormat = CSVFormat.DEFAULT.builder().setHeader().setAllowMissingColumnNames(true).build()
        val busCSV = "Transportas,Marsrutas,ReisoID,MasinosNumeris,Ilguma,Platuma,Greitis,Azimutas,ReisoPradziaMinutemis,NuokrypisSekundemis,MatavimoLaikas,MasinosTipas,KryptiesTipas,KryptiesPavadinimas,ReisoIdGTFS,IntervalasPries,IntervalasPaskui,\n" +
                "Autobusai,2,27499431858,4101,25293330,54721345,0,262,1138,0,39062,KWZ,A>D,Autobusų parkas (Verkių g.),,,,\n"

        val bus = parseBusCSV(busCSV, csvFormat).single()

        assertEquals(RouteType.BUS, bus.vehicleType)
        assertEquals("", bus.gtfsTripId)
        assertEquals("2", bus.route)
        assertEquals(25.293330, bus.longitude, 1e-9)
        assertEquals(54.721345, bus.latitude, 1e-9)
        assertEquals(0, bus.speedKmh)
        assertEquals(262, bus.azimuthDegrees)
        assertEquals("4101", bus.vehicleId)
        assertEquals("a-d", bus.directionType)
        assertEquals("Autobusų parkas (Verkių g.)", bus.directionName)
        assertEquals(1138, bus.tripStartTimeM)
        assertEquals(0, bus.timeDeviationS)
        assertEquals(39062, bus.measurementTimestampS)
        assertTrue(bus.K)
        assertTrue(bus.W)
        assertFalse(bus.N)
        assertTrue(bus.Z)
        assertFalse(bus.D)
    }

    @Test
    fun `test root endpoint`() = testApplication {
        // loads default configuration
        configure()
        // verify server root returns 200
        assertEquals(HttpStatusCode.OK, client.get("/").status)
    }

}
