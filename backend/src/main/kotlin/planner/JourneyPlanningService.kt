package com.example.planner

import com.example.raptor.Coordinate
import com.example.raptor.JourneyOption
import com.example.raptor.JourneyRequest as RaptorJourneyRequest
import com.example.raptor.RaptorPlanner
import com.example.raptor.TripRealtimeUpdate
import com.example.raptor.VehicleJourneyStart
import com.example.model.ServiceTime
import kotlinx.datetime.LocalDate

data class PlanningRequest(
    // For an in-ride request, leave origin null and provide vehicleId and tripId.
    val origin: Coordinate? = null,
    val vehicleId: String? = null,
    val tripId: String? = null,
    val destination: Coordinate,
    val serviceDate: LocalDate,
    val departureTime: ServiceTime,
    val maxTransfers: Int = 1,
)

data class PlanningResult(
    val timetableVersion: Long,
    val options: List<JourneyOption>,
)

interface RealtimeJourneyProvider {
    fun tripUpdates(serviceDate: LocalDate): Map<String, TripRealtimeUpdate>

    fun vehicleStart(
        vehicleId: String,
        tripId: String,
        serviceDate: LocalDate,
        departureTime: ServiceTime,
    ): VehicleJourneyStart?
}

object NoRealtimeJourneyProvider : RealtimeJourneyProvider {
    override fun tripUpdates(serviceDate: LocalDate): Map<String, TripRealtimeUpdate> {
        return emptyMap()
    }

    override fun vehicleStart(
        vehicleId: String,
        tripId: String,
        serviceDate: LocalDate,
        departureTime: ServiceTime,
    ): VehicleJourneyStart? {
        return null
    }
}

class TimetableNotReadyException :
    IllegalStateException("Journey planning is unavailable until GTFS has loaded")

class VehicleProgressUnavailableException(message: String) : IllegalStateException(message)

class JourneyPlanningService(
    realtimeProvider: RealtimeJourneyProvider = NoRealtimeJourneyProvider,
) {
    private var nextVersion = 0L

    @Volatile
    private var currentState: PreparedTimetable? = null

    @Volatile
    private var realtimeProvider = realtimeProvider

    @Synchronized
    fun publish(snapshot: TimetableSnapshot): Long {
        val planner = snapshot.createPlanner()
        nextVersion++
        val version = nextVersion
        currentState = PreparedTimetable(version, planner)
        return version
    }

    fun setRealtimeProvider(provider: RealtimeJourneyProvider) {
        realtimeProvider = provider
    }

    fun isReady(): Boolean {
        return currentState != null
    }

    fun plan(request: PlanningRequest): PlanningResult {
        validateRequest(request)
        val prepared = currentState ?: throw TimetableNotReadyException()
        val provider = realtimeProvider
        val updates = provider.tripUpdates(request.serviceDate)
        var vehicleStart: VehicleJourneyStart? = null

        if (request.vehicleId != null) {
            vehicleStart = provider.vehicleStart(
                vehicleId = request.vehicleId,
                tripId = requireNotNull(request.tripId),
                serviceDate = request.serviceDate,
                departureTime = request.departureTime,
            )

            if (vehicleStart == null) {
                throw VehicleProgressUnavailableException(
                    "Realtime data has no matched next-stop progress for vehicle '${request.vehicleId}'"
                )
            }
        }

        val options = prepared.planner.plan(
            RaptorJourneyRequest(
                origin = request.origin,
                destination = request.destination,
                date = request.serviceDate,
                departureTime = request.departureTime,
                maxTransfers = request.maxTransfers,
                realtimeUpdates = updates,
                vehicleStart = vehicleStart,
            )
        )
        return PlanningResult(prepared.version, options)
    }

    private fun validateRequest(request: PlanningRequest) {
        val hasCoordinates = request.origin != null
        val hasVehicle = request.vehicleId != null || request.tripId != null

        if (hasCoordinates == hasVehicle) {
            throw IllegalArgumentException(
                "Provide either an origin coordinate or both vehicleId and tripId"
            )
        }

        if ((request.vehicleId == null) != (request.tripId == null)) {
            throw IllegalArgumentException("vehicleId and tripId must be provided together")
        }

        if (request.maxTransfers !in 0..3) {
            throw IllegalArgumentException("Supported transfer limit is 0 through 3")
        }
    }

    private data class PreparedTimetable(
        val version: Long,
        val planner: RaptorPlanner,
    )
}

val journeyPlanningService = JourneyPlanningService()