package com.example.raptor

import com.example.model.BoardingType
import com.example.model.Calendar as ServiceCalendar
import com.example.model.CalendarDate
import com.example.model.ExceptionType
import com.example.model.Route
import com.example.model.ServiceTime
import com.example.model.Stop
import com.example.model.StopTime
import com.example.model.Trip
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

data class Coordinate(
    val latitude: Double,
    val longitude: Double,
) {
    init {
        if (!latitude.isFinite() || latitude !in -90.0..90.0) {
            throw IllegalArgumentException("Latitude must be between -90 and 90 degrees")
        }
        if (!longitude.isFinite() || longitude !in -180.0..180.0) {
            throw IllegalArgumentException("Longitude must be between -180 and 180 degrees")
        }
    }
}

data class JourneyRequest(
    val origin: Coordinate?,
    val destination: Coordinate,
    val date: LocalDate,
    val departureTime: ServiceTime,
    val maxTransfers: Int = 1,
    val maxOptions: Int = 5,
    val realtimeUpdates: Map<String, TripRealtimeUpdate> = emptyMap(),
    val vehicleStart: VehicleJourneyStart? = null,
) {
    init {
        if ((origin == null) == (vehicleStart == null)) {
            throw IllegalArgumentException(
                "Provide either a coordinate origin or a known-vehicle start"
            )
        }
        if (departureTime.secondsOfDay < 0) {
            throw IllegalArgumentException("Departure time cannot be negative")
        }
        if (maxTransfers !in 0..3) {
            throw IllegalArgumentException("Supported transfer limit is 0 through 3")
        }
        if (maxOptions !in 1..5) {
            throw IllegalArgumentException("Supported option limit is 1 through 5")
        }
    }
}

data class TripRealtimeUpdate(val delaySeconds: Int)

data class VehicleJourneyStart(
    val vehicleId: String,
    val tripId: String,
    val nextStopId: String,
    val position: Coordinate,
    val delaySeconds: Int?,
)

@Serializable
enum class JourneyLegMode {
    WALK,
    TRANSIT,
}

@Serializable
enum class JourneyTimeStatus {
    SCHEDULED,
    REAL_TIME,
}

@Serializable
data class JourneyPoint(
    val stopId: String?,
    val name: String?,
    val latitude: Double,
    val longitude: Double,
)

@Serializable
data class JourneyLeg(
    val mode: JourneyLegMode,
    val from: JourneyPoint,
    val to: JourneyPoint,
    val departureTime: ServiceTime,
    val arrivalTime: ServiceTime,
    val routeId: String? = null,
    val routeShortName: String? = null,
    val routeLongName: String? = null,
    val direction: String? = null,
    val tripId: String? = null,
    val timeStatus: JourneyTimeStatus? = null,
    val walkingDistanceMeters: Int? = null,
)

@Serializable
data class JourneyOption(
    val legs: List<JourneyLeg>,
    val departureTime: ServiceTime,
    val arrivalTime: ServiceTime,
    val transfers: Int,
    val totalWalkingDistanceMeters: Int,
)

/** Round-based journey search using the backend's GTFS models. */
class RaptorPlanner(
    stops: List<Stop>,
    stopTimes: List<StopTime>,
    trips: List<Trip>,
    routes: List<Route>,
    calendars: List<ServiceCalendar>,
    calendarDates: List<CalendarDate>,
    private val walkingSpeedKmh: Double = 4.5,
    private val maxWalkingDistanceMeters: Int = 1_000,
    private val searchWindowSeconds: Int = 2 * 60 * 60,
    private val transferBoardingMarginSeconds: Int = 60,
) {
    private val stopsById = mutableMapOf<String, Stop>()
    private val tripsById = mutableMapOf<String, Trip>()
    private val routesById = mutableMapOf<String, Route>()
    private val calendarsByServiceId = mutableMapOf<String, ServiceCalendar>()
    private val calendarDates = calendarDates.toList()
    private val stopTimesByTripId = mutableMapOf<String, List<StopTime>>()
    private val spatialIndex = StopSpatialIndex(stops)
    private val transferFootpaths: Map<String, List<Footpath>>

    init {
        for (stop in stops) {
            stopsById[stop.id] = stop
        }
        for (trip in trips) {
            tripsById[trip.id] = trip
        }
        for (route in routes) {
            routesById[route.id] = route
        }
        for (calendar in calendars) {
            calendarsByServiceId[calendar.serviceId] = calendar
        }
        for ((tripId, times) in stopTimes.groupBy { it.tripId }) {
            stopTimesByTripId[tripId] = times.sortedBy { it.stopSequence }
        }

        if (stopsById.size != stops.size) {
            throw IllegalArgumentException("Stop IDs must be unique")
        }
        if (tripsById.size != trips.size) {
            throw IllegalArgumentException("Trip IDs must be unique")
        }
        if (routesById.size != routes.size) {
            throw IllegalArgumentException("Route IDs must be unique")
        }
        if (calendarsByServiceId.size != calendars.size) {
            throw IllegalArgumentException("Service IDs in calendar.txt must be unique")
        }
        if (!walkingSpeedKmh.isFinite() || walkingSpeedKmh <= 0.0) {
            throw IllegalArgumentException("Walking speed must be positive")
        }
        if (maxWalkingDistanceMeters <= 0) {
            throw IllegalArgumentException("Maximum walking distance must be positive")
        }
        if (searchWindowSeconds <= 0) {
            throw IllegalArgumentException("Search window must be positive")
        }
        if (transferBoardingMarginSeconds < 0) {
            throw IllegalArgumentException("Boarding margin cannot be negative")
        }

        for (stopTime in stopTimes) {
            if (stopTime.tripId !in tripsById) {
                throw IllegalArgumentException(
                    "Stop time refers to unknown trip '${stopTime.tripId}'"
                )
            }
            if (stopTime.stopId !in stopsById) {
                throw IllegalArgumentException(
                    "Stop time refers to unknown stop '${stopTime.stopId}'"
                )
            }
        }
        for ((tripId, times) in stopTimesByTripId) {
            for (index in 0 until times.lastIndex) {
                val current = times[index]
                val next = times[index + 1]
                if (current.stopSequence >= next.stopSequence ||
                    current.departureTime.secondsOfDay > next.arrivalTime.secondsOfDay
                ) {
                    throw IllegalArgumentException(
                        "Stop times for trip '$tripId' must have increasing sequence and time"
                    )
                }
            }
        }

        val footpathsByStop = mutableMapOf<String, List<Footpath>>()
        for (fromStop in stops) {
            val nearbyStops = spatialIndex.within(
                Coordinate(fromStop.latitude, fromStop.longitude),
                maxWalkingDistanceMeters,
            )
            val footpaths = mutableListOf<Footpath>()

            for ((toStop, distanceMeters) in nearbyStops) {
                if (toStop.id == fromStop.id) {
                    continue
                }

                footpaths.add(
                    Footpath(
                        stopId = toStop.id,
                        distanceMeters = distanceMeters,
                        durationSeconds = walkingDurationSeconds(distanceMeters),
                    )
                )
            }
            footpathsByStop[fromStop.id] = footpaths
        }
        transferFootpaths = footpathsByStop
    }

    fun plan(request: JourneyRequest): List<JourneyOption> {
        val activeServiceIds = activeServicesOn(request.date)
        val activeTrips = mutableListOf<TripPattern>()
        for ((tripId, times) in stopTimesByTripId) {
            val trip = tripsById.getValue(tripId)
            if (trip.serviceId !in activeServiceIds || times.size < 2) {
                continue
            }

            activeTrips.add(TripPattern(trip, times))
        }

        val nearbyDestinationStops = spatialIndex.within(
            request.destination,
            maxWalkingDistanceMeters,
        )
        val destinationWalks = mutableMapOf<String, Double>()
        for ((stop, distance) in nearbyDestinationStops) {
            destinationWalks[stop.id] = distance
        }

        val candidates = mutableListOf<OptionCandidate>()
        if (request.origin != null) {
            val walkingOption = addDirectWalkingOption(request)
            if (walkingOption != null) {
                candidates.add(walkingOption)
            }
        }

        val maxRides = request.maxTransfers + 1
        var labels: Map<String, SearchLabel>
        if (request.vehicleStart != null) {
            labels = vehicleStartLabels(request.vehicleStart, request)
        } else {
            labels = accessLabels(request)
        }
        val firstRound = if (request.vehicleStart == null) 1 else 2

        if (request.vehicleStart != null) {
            appendDestinationOptions(labels.values, destinationWalks, request, candidates)
        }

        for (round in firstRound..maxRides) {
            if (labels.isEmpty()) break

            val boardLabels = if (round == 1) labels else addTransferWalks(labels)
            labels = scanTrips(activeTrips, boardLabels, round, request.realtimeUpdates)
            appendDestinationOptions(labels.values, destinationWalks, request, candidates)
        }

        return paretoOptions(candidates, request)
    }

    private fun appendDestinationOptions(
        labels: Collection<SearchLabel>,
        destinationWalks: Map<String, Double>,
        request: JourneyRequest,
        candidates: MutableList<OptionCandidate>,
    ) {
        for (label in labels) {
            val egressDistance = destinationWalks[label.stopId] ?: continue
            val egressSeconds = walkingDurationSeconds(egressDistance)
            val arrivalSeconds = label.timeSeconds + egressSeconds
            if (arrivalSeconds > request.departureTime.secondsOfDay + searchWindowSeconds) {
                continue
            }

            val legs = pathTo(label).toMutableList()
            if (egressDistance > 0.0) {
                legs += walkingLeg(
                    from = point(stopsById.getValue(label.stopId)),
                    to = point(request.destination),
                    startSeconds = label.timeSeconds,
                    durationSeconds = egressSeconds,
                    distanceMeters = egressDistance,
                )
            }
            candidates += OptionCandidate(
                legs = legs,
                arrivalSeconds = arrivalSeconds,
                transfers = label.rides - 1,
                walkingDistanceMeters = label.walkingDistanceMeters + egressDistance,
            )
        }
    }

    private fun activeServicesOn(date: LocalDate): Set<String> {
        val active = mutableSetOf<String>()
        for (service in calendarsByServiceId.values) {
            if (date < service.startDate || date > service.endDate) {
                continue
            }
            if (serviceRunsOn(service, date.dayOfWeek)) {
                active.add(service.serviceId)
            }
        }

        for (exception in calendarDates) {
            if (exception.date != date) {
                continue
            }

            when (exception.exception) {
                ExceptionType.ADDED -> active.add(exception.serviceId)
                ExceptionType.CANCELED -> active.remove(exception.serviceId)
                ExceptionType.UNKNOWN -> Unit
            }
        }
        return active
    }

    private fun serviceRunsOn(service: ServiceCalendar, day: DayOfWeek): Boolean {
        when (day) {
            DayOfWeek.MONDAY -> return service.runsOnMondays
            DayOfWeek.TUESDAY -> return service.runsOnTuesdays
            DayOfWeek.WEDNESDAY -> return service.runsOnWednesdays
            DayOfWeek.THURSDAY -> return service.runsOnThursdays
            DayOfWeek.FRIDAY -> return service.runsOnFridays
            DayOfWeek.SATURDAY -> return service.runsOnSaturdays
            DayOfWeek.SUNDAY -> return service.runsOnSundays
        }
    }

    private fun accessLabels(request: JourneyRequest): Map<String, SearchLabel> {
        val origin = requireNotNull(request.origin)
        val startSeconds = request.departureTime.secondsOfDay
        val labels = mutableMapOf<String, SearchLabel>()
        val nearbyStops = spatialIndex.within(origin, maxWalkingDistanceMeters)

        for ((stop, distance) in nearbyStops) {
            val duration = walkingDurationSeconds(distance)
            var leg: JourneyLeg? = null
            if (distance > 0.0) {
                leg = walkingLeg(
                    from = point(origin),
                    to = point(stop),
                    startSeconds = startSeconds,
                    durationSeconds = duration,
                    distanceMeters = distance,
                )
            }

            labels[stop.id] = SearchLabel(
                stopId = stop.id,
                timeSeconds = startSeconds + duration,
                rides = 0,
                walkingDistanceMeters = distance,
                usedTripIds = emptySet(),
                previous = null,
                leg = leg,
            )
        }
        return labels
    }

    private fun vehicleStartLabels(
        vehicleStart: VehicleJourneyStart,
        request: JourneyRequest,
    ): Map<String, SearchLabel> {
        require(vehicleStart.vehicleId.isNotBlank()) { "Vehicle ID cannot be blank" }
        val trip = tripsById[vehicleStart.tripId]
            ?: throw IllegalArgumentException("Unknown vehicle trip '${vehicleStart.tripId}'")
        val times = stopTimesByTripId[trip.id].orEmpty()
        val nextStopIndex = times.indexOfFirst { it.stopId == vehicleStart.nextStopId }
        require(nextStopIndex >= 0) {
            "Next stop '${vehicleStart.nextStopId}' is not on trip '${trip.id}'"
        }
        val activeServices = activeServicesOn(request.date)
        require(trip.serviceId in activeServices) {
            "Vehicle trip '${trip.id}' is not active on ${request.date}"
        }
        var delay = vehicleStart.delaySeconds
        if (delay == null) {
            delay = request.realtimeUpdates[trip.id]?.delaySeconds
        }
        val startSeconds = request.departureTime.secondsOfDay
        val from = point(vehicleStart.position)
        val labels = mutableMapOf<String, SearchLabel>()

        for (index in nextStopIndex until times.size) {
            val alight = times[index]
            if (alight.dropOffType != BoardingType.ACTIVE) {
                continue
            }

            val arrivalSeconds = adjustedTime(alight.arrivalTime.secondsOfDay, delay)
            if (arrivalSeconds < startSeconds) {
                continue
            }

            var routeShortName: String? = null
            var routeLongName: String? = null
            val route = routesById[trip.routeId]
            if (route != null) {
                if (route.shortName.isNotBlank()) {
                    routeShortName = route.shortName
                }
                if (route.longName.isNotBlank()) {
                    routeLongName = route.longName
                }
            }

            var direction = trip.directionName
            if (direction.isBlank()) {
                direction = trip.tripHeadsign
            }
            val directionName: String? = if (direction.isBlank()) null else direction

            val leg = JourneyLeg(
                mode = JourneyLegMode.TRANSIT,
                from = from,
                to = point(stopsById.getValue(alight.stopId)),
                departureTime = ServiceTime(startSeconds),
                arrivalTime = ServiceTime(arrivalSeconds),
                routeId = trip.routeId,
                routeShortName = routeShortName,
                routeLongName = routeLongName,
                direction = directionName,
                tripId = trip.id,
                timeStatus = if (delay != null) JourneyTimeStatus.REAL_TIME
                else JourneyTimeStatus.SCHEDULED,
            )
            labels[alight.stopId] = SearchLabel(
                stopId = alight.stopId,
                timeSeconds = arrivalSeconds,
                rides = 1,
                walkingDistanceMeters = 0.0,
                usedTripIds = setOf(trip.id),
                previous = null,
                leg = leg,
            )
        }
        return labels
    }

    private fun addTransferWalks(
        previousRoundLabels: Map<String, SearchLabel>,
    ): Map<String, SearchLabel> {
        val labels = previousRoundLabels.toMutableMap()
        for (previous in previousRoundLabels.values) {
            val footpaths = transferFootpaths[previous.stopId].orEmpty()
            for (footpath in footpaths) {
                val candidate = SearchLabel(
                    stopId = footpath.stopId,
                    timeSeconds = previous.timeSeconds + footpath.durationSeconds,
                    rides = previous.rides,
                    walkingDistanceMeters = previous.walkingDistanceMeters + footpath.distanceMeters,
                    usedTripIds = previous.usedTripIds,
                    previous = previous,
                    leg = walkingLeg(
                        from = point(stopsById.getValue(previous.stopId)),
                        to = point(stopsById.getValue(footpath.stopId)),
                        startSeconds = previous.timeSeconds,
                        durationSeconds = footpath.durationSeconds,
                        distanceMeters = footpath.distanceMeters,
                    ),
                )
                labels.keepBest(candidate)
            }
        }
        return labels
    }

    private fun scanTrips(
        patterns: List<TripPattern>,
        boardLabels: Map<String, SearchLabel>,
        round: Int,
        realtimeUpdates: Map<String, TripRealtimeUpdate>,
    ): Map<String, SearchLabel> {
        val bestAtStops = mutableMapOf<String, SearchLabel>()
        val boardingMargin = if (round == 1) 0 else transferBoardingMarginSeconds

        for (pattern in patterns) {
            val tripId = pattern.trip.id
            for (boardIndex in pattern.stopTimes.indices) {
                val boardStopTime = pattern.stopTimes[boardIndex]
                if (boardStopTime.pickupType != BoardingType.ACTIVE) {
                    continue
                }

                val boardLabel = boardLabels[boardStopTime.stopId] ?: continue
                if (tripId in boardLabel.usedTripIds) {
                    continue
                }
                val delay = realtimeUpdates[pattern.trip.id]?.delaySeconds
                if (adjustedTime(boardStopTime.departureTime.secondsOfDay, delay) <
                    boardLabel.timeSeconds + boardingMargin
                ) {
                    continue
                }

                for (alightIndex in boardIndex + 1 until pattern.stopTimes.size) {
                    val alightStopTime = pattern.stopTimes[alightIndex]
                    if (alightStopTime.dropOffType != BoardingType.ACTIVE) continue

                    val transitLeg = transitLeg(
                        pattern,
                        boardStopTime,
                        alightStopTime,
                        delay,
                    )
                    bestAtStops.keepBest(
                        SearchLabel(
                            stopId = alightStopTime.stopId,
                            timeSeconds = adjustedTime(
                                alightStopTime.arrivalTime.secondsOfDay,
                                delay,
                            ),
                            rides = round,
                            walkingDistanceMeters = boardLabel.walkingDistanceMeters,
                            usedTripIds = boardLabel.usedTripIds + tripId,
                            previous = boardLabel,
                            leg = transitLeg,
                        )
                    )
                }
            }
        }
        return bestAtStops
    }

    private fun transitLeg(
        pattern: TripPattern,
        board: StopTime,
        alight: StopTime,
        delaySeconds: Int?,
    ): JourneyLeg {
        val route = routesById[pattern.trip.routeId]
        var routeShortName: String? = null
        var routeLongName: String? = null
        if (route != null) {
            if (route.shortName.isNotBlank()) {
                routeShortName = route.shortName
            }
            if (route.longName.isNotBlank()) {
                routeLongName = route.longName
            }
        }

        var direction = pattern.trip.directionName
        if (direction.isBlank()) {
            direction = pattern.trip.tripHeadsign
        }
        val directionName: String? = if (direction.isBlank()) null else direction

        return JourneyLeg(
            mode = JourneyLegMode.TRANSIT,
            from = point(stopsById.getValue(board.stopId)),
            to = point(stopsById.getValue(alight.stopId)),
            departureTime = ServiceTime(
                adjustedTime(board.departureTime.secondsOfDay, delaySeconds)
            ),
            arrivalTime = ServiceTime(
                adjustedTime(alight.arrivalTime.secondsOfDay, delaySeconds)
            ),
            routeId = pattern.trip.routeId,
            routeShortName = routeShortName,
            routeLongName = routeLongName,
            direction = directionName,
            tripId = pattern.trip.id,
            timeStatus = if (delaySeconds == null) JourneyTimeStatus.SCHEDULED
            else JourneyTimeStatus.REAL_TIME,
        )
    }

    private fun addDirectWalkingOption(request: JourneyRequest): OptionCandidate? {
        val origin = requireNotNull(request.origin)
        val distance = walkingDistanceMeters(origin, request.destination)
        if (distance > maxWalkingDistanceMeters) return null

        val duration = walkingDurationSeconds(distance)
        return OptionCandidate(
            legs = if (distance > 0.0) {
                listOf(
                    walkingLeg(
                        from = point(origin),
                        to = point(request.destination),
                        startSeconds = request.departureTime.secondsOfDay,
                        durationSeconds = duration,
                        distanceMeters = distance,
                    )
                )
            } else {
                emptyList()
            },
            arrivalSeconds = request.departureTime.secondsOfDay + duration,
            transfers = 0,
            walkingDistanceMeters = distance,
        )
    }

    private fun walkingLeg(
        from: JourneyPoint,
        to: JourneyPoint,
        startSeconds: Int,
        durationSeconds: Int,
        distanceMeters: Double,
    ) = JourneyLeg(
        mode = JourneyLegMode.WALK,
        from = from,
        to = to,
        departureTime = ServiceTime(startSeconds),
        arrivalTime = ServiceTime(startSeconds + durationSeconds),
        walkingDistanceMeters = ceil(distanceMeters).toInt(),
    )

    private fun pathTo(label: SearchLabel): List<JourneyLeg> {
        val reversed = mutableListOf<JourneyLeg>()
        var current: SearchLabel? = label
        while (current != null) {
            if (current.leg != null) {
                reversed.add(current.leg)
            }
            current = current.previous
        }
        return reversed.asReversed()
    }

    private fun paretoOptions(
        candidates: List<OptionCandidate>,
        request: JourneyRequest,
    ): List<JourneyOption> {
        val unique = mutableListOf<OptionCandidate>()
        val seen = mutableSetOf<String>()
        for (candidate in candidates) {
            val key = buildString {
                for (leg in candidate.legs) {
                    append(leg.mode)
                    append(':')
                    append(leg.tripId)
                    append(':')
                    append(leg.from.stopId)
                    append(':')
                    append(leg.to.stopId)
                    append('|')
                }
            }
            if (seen.add(key)) {
                unique.add(candidate)
            }
        }

        val pareto = mutableListOf<OptionCandidate>()
        for (candidate in unique) {
            var dominated = false
            for (other in unique) {
                if (other === candidate) {
                    continue
                }
                if (other.arrivalSeconds <= candidate.arrivalSeconds &&
                    other.transfers <= candidate.transfers &&
                    (other.arrivalSeconds < candidate.arrivalSeconds ||
                        other.transfers < candidate.transfers)
                ) {
                    dominated = true
                    break
                }
            }
            if (!dominated) {
                pareto.add(candidate)
            }
        }

        pareto.sortWith(
            compareBy<OptionCandidate> { it.arrivalSeconds }
                .thenBy { it.walkingDistanceMeters }
                .thenBy { it.transfers }
        )

        val options = mutableListOf<JourneyOption>()
        val optionCount = minOf(request.maxOptions, pareto.size)
        for (index in 0 until optionCount) {
            val candidate = pareto[index]
            options.add(
                JourneyOption(
                    legs = candidate.legs,
                    departureTime = request.departureTime,
                    arrivalTime = ServiceTime(candidate.arrivalSeconds),
                    transfers = candidate.transfers,
                    totalWalkingDistanceMeters = ceil(candidate.walkingDistanceMeters).toInt(),
                )
            )
        }
        return options
    }

    private fun walkingDurationSeconds(distanceMeters: Double): Int {
        val walkingSpeedMetersPerSecond = walkingSpeedKmh * 1_000.0 / 3_600.0
        return ceil(distanceMeters / walkingSpeedMetersPerSecond).toInt()
    }

    private fun point(stop: Stop): JourneyPoint {
        return JourneyPoint(
            stopId = stop.id,
            name = stop.name,
            latitude = stop.latitude,
            longitude = stop.longitude,
        )
    }

    private fun point(coordinate: Coordinate): JourneyPoint {
        return JourneyPoint(
            stopId = null,
            name = null,
            latitude = coordinate.latitude,
            longitude = coordinate.longitude,
        )
    }

    private fun adjustedTime(scheduledSeconds: Int, delaySeconds: Int?): Int {
        return scheduledSeconds + (delaySeconds ?: 0)
    }

    private fun walkingDistanceMeters(from: Coordinate, to: Coordinate): Double {
        val distance = haversineMeters(
            from.latitude,
            from.longitude,
            to.latitude,
            to.longitude,
        )
        return distance * WALKING_DISTANCE_MULTIPLIER
    }

    private fun walkingDistanceMeters(from: Stop, to: Coordinate): Double {
        val stopCoordinate = Coordinate(from.latitude, from.longitude)
        return walkingDistanceMeters(stopCoordinate, to)
    }

    private fun haversineMeters(
        fromLatitude: Double,
        fromLongitude: Double,
        toLatitude: Double,
        toLongitude: Double,
    ): Double {
        val latitudeDelta = Math.toRadians(toLatitude - fromLatitude)
        val longitudeDelta = Math.toRadians(toLongitude - fromLongitude)
        val a = sin(latitudeDelta / 2) * sin(latitudeDelta / 2) +
            cos(Math.toRadians(fromLatitude)) *
            cos(Math.toRadians(toLatitude)) *
            sin(longitudeDelta / 2) * sin(longitudeDelta / 2)
        return EARTH_RADIUS_METERS * 2 * kotlin.math.asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    private fun MutableMap<String, SearchLabel>.keepBest(candidate: SearchLabel) {
        val existing = this[candidate.stopId]
        if (existing == null ||
            candidate.timeSeconds < existing.timeSeconds ||
            (candidate.timeSeconds == existing.timeSeconds &&
                candidate.walkingDistanceMeters < existing.walkingDistanceMeters)
        ) {
            this[candidate.stopId] = candidate
        }
    }

    private data class TripPattern(
        val trip: Trip,
        val stopTimes: List<StopTime>,
    )

    private data class Footpath(
        val stopId: String,
        val distanceMeters: Double,
        val durationSeconds: Int,
    )

    private data class SearchLabel(
        val stopId: String,
        val timeSeconds: Int,
        val rides: Int,
        val walkingDistanceMeters: Double,
        val usedTripIds: Set<String>,
        val previous: SearchLabel?,
        val leg: JourneyLeg?,
    )

    private data class OptionCandidate(
        val legs: List<JourneyLeg>,
        val arrivalSeconds: Int,
        val transfers: Int,
        val walkingDistanceMeters: Double,
    )

    private inner class StopSpatialIndex(stops: List<Stop>) {
        private val stopsByCell = mutableMapOf<GridCell, MutableList<Stop>>()

        init {
            for (stop in stops) {
                val stopCell = cell(stop.latitude, stop.longitude)
                val stopsInCell = stopsByCell.getOrPut(stopCell) { mutableListOf() }
                stopsInCell.add(stop)
            }
        }

        fun within(
            coordinate: Coordinate,
            maximumWalkingDistanceMeters: Int,
        ): List<Pair<Stop, Double>> {
            val rawRadiusMeters = maximumWalkingDistanceMeters / WALKING_DISTANCE_MULTIPLIER
            val latitudeDelta = rawRadiusMeters / METERS_PER_DEGREE
            val longitudeMetersPerDegree =
                METERS_PER_DEGREE * cos(Math.toRadians(coordinate.latitude)).coerceAtLeast(0.01)
            val longitudeDelta = rawRadiusMeters / longitudeMetersPerDegree
            val minLatitudeCell = cell(coordinate.latitude - latitudeDelta, 0.0).latitude
            val maxLatitudeCell = cell(coordinate.latitude + latitudeDelta, 0.0).latitude
            val minLongitudeCell = cell(0.0, coordinate.longitude - longitudeDelta).longitude
            val maxLongitudeCell = cell(0.0, coordinate.longitude + longitudeDelta).longitude
            val nearbyStops = mutableListOf<Pair<Stop, Double>>()

            for (latitudeCell in minLatitudeCell..maxLatitudeCell) {
                for (longitudeCell in minLongitudeCell..maxLongitudeCell) {
                    val cell = GridCell(latitudeCell, longitudeCell)
                    val stopsInCell = stopsByCell[cell] ?: continue

                    for (stop in stopsInCell) {
                        val distance = walkingDistanceMeters(stop, coordinate)
                        if (distance > maximumWalkingDistanceMeters) {
                            continue
                        }

                        nearbyStops.add(stop to distance)
                    }
                }
            }
            return nearbyStops
        }

        private fun cell(latitude: Double, longitude: Double): GridCell {
            return GridCell(
                latitude = floor(latitude / GRID_CELL_DEGREES).toInt(),
                longitude = floor(longitude / GRID_CELL_DEGREES).toInt(),
            )
        }
    }

    private data class GridCell(val latitude: Int, val longitude: Int)

    private companion object {
        const val WALKING_DISTANCE_MULTIPLIER = 1.3
        const val EARTH_RADIUS_METERS = 6_371_000.0
        const val METERS_PER_DEGREE = 111_320.0
        const val GRID_CELL_DEGREES = 0.01
    }
}
