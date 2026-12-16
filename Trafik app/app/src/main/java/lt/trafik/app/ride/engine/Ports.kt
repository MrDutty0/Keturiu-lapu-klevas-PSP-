package lt.trafik.app.ride.engine

import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.Instant
import lt.trafik.app.model.LatLon
import lt.trafik.app.model.Leg
import lt.trafik.app.model.VehicleInfo
import lt.trafik.app.ride.RideAlert
import lt.trafik.app.ride.RideUiState
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

data class GpsFix(
    val point: LatLon,
    val accuracyM: Float,
    val speedMps: Float?,
    val time: Instant,
)

interface PositionSource {
    fun fixes(): Flow<GpsFix>

    fun fixesForLeg(legIndex: Int): Flow<GpsFix> = fixes()
}

data class RouteStop(val id: String, val name: String, val point: LatLon)

interface RouteLoader {
    suspend fun stopsFor(vehicle: VehicleInfo, leg: Leg?): List<RouteStop>?
}

/** Live vehicle data the ride needs. Only the 2 calls InRideSession uses, not the whole ServerApi (ISP). */
interface VehicleFeed {
    /** Latest position/delay of one vehicle; null if the server could not answer. */
    suspend fun vehicle(vehicleId: String): VehicleInfo?

    /** All vehicles currently running on [lineNumber]; empty if none or on error. */
    suspend fun vehiclesOnLine(lineNumber: String): List<VehicleInfo>
}

interface RideNotifier {
    fun showOngoing(state: RideUiState)
    fun alert(alert: RideAlert)
    fun clear()
}

data class RideConfig(
    val transferCheckInterval: Duration = 30.seconds,
    val boardingMargin: Duration = 1.minutes,
    val vehiclePollInterval: Duration = 15.seconds,
    val fasterAltInterval: Duration = 2.minutes,
    val fasterAltMinSaving: Duration = 3.minutes,
    val stopRadiusM: Double = 40.0,
    val maxOffRouteM: Double = 120.0,
    val maxAccuracyM: Float = 60f,
    val maxStopJump: Int = 3,
    val busSpeedMps: Double = 6.0,
    val walkingMaxMps: Float = 2.5f,
    val proposeVehicleWithinM: Double = 150.0,
    val replaySpeedUp: Double = 1.0,
)