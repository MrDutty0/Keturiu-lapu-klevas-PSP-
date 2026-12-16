package lt.trafik.app.ride.engine

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Clock
import lt.trafik.app.data.ApiResult
import lt.trafik.app.data.DemoData
import lt.trafik.app.data.FakeServerApi
import lt.trafik.app.model.LatLon
import lt.trafik.app.model.VehicleInfo
import lt.trafik.app.ride.RideAlert
import org.junit.Assert.*
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class TransferRiskDemoTest {
    private val api = FakeServerApi()
    private val config = RideConfig(transferCheckInterval = 5.seconds, vehiclePollInterval = 3.seconds)
    private val journey = DemoData.transferJourney(Clock.System.now())
    private fun late5G(): VehicleInfo = DemoData.vehicles(Clock.System.now()).first { it.vehicle.vehicleId == DemoData.LATE_5G_ID }

    private fun watch(): TransferWatch {
        val replan = ReplanAdvisor(api, Clock.System)
        return TransferWatch(api, TransferRiskEvaluator(config.boardingMargin), replan)
    }

    @Test fun `4 min late 5G puts the 35 transfer at risk and offers options from the vehicle`() = runTest {
        val risk = watch().check(journey, legIndex = 0, vehicle = late5G())
        assertNotNull(risk)
        assertEquals("5G", risk!!.lateLineNumber)
        assertEquals(4, risk.delayMinutes)
        assertEquals("35", risk.missLineNumber)
        assertEquals(listOf("replan-16", "replan-35-later"), risk.options.map { it.id })
    }

    @Test fun `on-time 5G keeps the transfer safe (exactly 1 min margin is enough)`() = runTest {
        val onTime = late5G().let { it.copy(vehicle = it.vehicle.copy(delay = 0)) }
        assertNull(watch().check(journey, 0, onTime))
    }

    @Test fun `no real-time delay - no warning`() = runTest {
        val unknown = late5G().let { it.copy(vehicle = it.vehicle.copy(delay = null)) }
        assertNull(watch().check(journey, 0, unknown))
    }

    @Test fun `replan options are safe with the same delay`() = runTest {
        DemoData.replanFromVehicle(Clock.System.now()).forEach { assertNull(it.id, watch().check(it, 0, late5G())) }
    }

    @Test fun `session raises TransferAtRisk, useJourney switches the ride and clears it`() = runTest {
        val stops = (api.lineDetails("5G") as ApiResult.Success).value.directions[0].stops
            .filter { it.id in DemoData.stops5G }.map { RouteStop(it.id, it.name, LatLon(it.lat, it.lon)) }
        val trace = ReplayPositionSource.alongStops(stops, Clock.System.now())
        val factory = InRideSessionFactory(api, ServerRouteLoader(api), ReplayPositionSource(trace), Clock.System, config, fasterAlternativesEnabled = true)
        val session = factory.create(late5G(), journey, backgroundScope)
        session.start()

        advanceTimeBy(8_000)
        val alert = session.snapshot.value.alert
        assertTrue("expected TransferAtRisk, got $alert", alert is RideAlert.TransferAtRisk)
        assertEquals(5, session.snapshot.value.stops.size)             // tracker follows the real 5G stops

        session.replaceJourney((alert as RideAlert.TransferAtRisk).options.first())
        advanceTimeBy(12_000)
        val snap = session.snapshot.value
        assertEquals("replan-16", snap.journey?.id)
        assertEquals("16", snap.journey?.legs?.filter { it.lineNumber != null }?.get(1)?.lineNumber)
        assertFalse("risk must not come back: ${snap.alert}", snap.alert is RideAlert.TransferAtRisk)
        assertEquals(5, snap.stops.size)
        session.stop()
    }
}
