package com.example.api

import com.example.currentVehicles
import com.example.planner.TimetableNotReadyException
import com.example.planner.VehicleProgressUnavailableException
import com.example.planner.journeyPlanningService
import com.example.routes
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.log
import io.ktor.server.application.Application
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.format.DateTimeParseException

// The endpoints the Android app calls (its data/ServerApi.kt). Answers use the classes in AppModels.kt.
fun Application.configureAppApi() {
    journeyPlanningService.setRealtimeProvider(LiveRealtimeProvider)
    warmUpPlanner()

    routing {
        route("/v1") {
            get("/vehicles/nearby") {
                val lat = call.request.queryParameters["lat"]?.toDoubleOrNull()
                val lon = call.request.queryParameters["lon"]?.toDoubleOrNull()
                val radius = call.request.queryParameters["radius"]?.toIntOrNull()?.coerceIn(50, 5_000) ?: 1_000
                if (lat == null || lon == null) {
                    call.respond(HttpStatusCode.BadRequest, "lat and lon are required")
                    return@get
                }
                val fresh = freshBuses()
                val nearby = fresh
                    .filter { distanceM(lat, lon, it.latitude, it.longitude) <= radius }
                    .map { toVehicleInfo(it, lat, lon) }
                    .sortedBy { it.distanceM }
                call.respond(VehiclesSnapshot(nearby, liveDataAvailable = fresh.isNotEmpty()))
            }

            get("/vehicles") {
                val line = call.request.queryParameters["line"]?.trim()
                if (line.isNullOrEmpty()) {
                    call.respond(HttpStatusCode.BadRequest, "line is required")
                    return@get
                }
                val onLine = freshBuses()
                    .filter { it.route.equals(line, ignoreCase = true) }
                    .map { toVehicleInfo(it) }
                    .sortedWith(compareBy({ it.lineType }, { it.headsign }))
                call.respond(onLine)
            }

            get("/vehicles/{id}") {
                // Stale vehicles are returned too: the app decides from reportedAt that the position is not live.
                val bus = currentVehicles.firstOrNull { it.vehicleId == call.parameters["id"] }
                if (bus == null) {
                    call.respond(HttpStatusCode.NotFound)
                    return@get
                }
                call.respond(toVehicleInfo(bus))
            }

            get("/search") {
                if (!timetableLoaded(call)) return@get
                val text = call.request.queryParameters["q"].orEmpty()
                val lang = call.request.queryParameters["lang"] ?: "lt"
                call.respond(search(text, lang))
            }

            get("/stops/nearest") {
                if (!timetableLoaded(call)) return@get
                val lat = call.request.queryParameters["lat"]?.toDoubleOrNull()
                val lon = call.request.queryParameters["lon"]?.toDoubleOrNull()
                if (lat == null || lon == null) {
                    call.respond(HttpStatusCode.BadRequest, "lat and lon are required")
                    return@get
                }
                call.respond(nearestStops(lat, lon))
            }

            get("/stops/{id}/departures") {
                if (!timetableLoaded(call)) return@get
                val board = stopBoard(call.parameters["id"].orEmpty())
                if (board == null) {
                    call.respond(HttpStatusCode.NotFound)
                    return@get
                }
                call.respond(board)
            }

            get("/lines/{id}") {
                if (!timetableLoaded(call)) return@get
                val details = lineDetails(call.parameters["id"].orEmpty())
                if (details == null) {
                    call.respond(HttpStatusCode.NotFound)
                    return@get
                }
                call.respond(details)
            }

            post("/journeys") {
                val request = call.receive<JourneyRequest>()
                try {
                    call.respond(planJourneys(request))
                } catch (e: TimetableNotReadyException) {
                    call.respond(HttpStatusCode.ServiceUnavailable, e.message.orEmpty())
                } catch (e: VehicleProgressUnavailableException) {
                    call.respond(HttpStatusCode.ServiceUnavailable, e.message.orEmpty())
                } catch (e: DateTimeParseException) {
                    call.respond(HttpStatusCode.BadRequest, "departAt and arriveBy must be ISO-8601 times")
                } catch (e: IllegalArgumentException) {
                    call.respond(HttpStatusCode.BadRequest, e.message.orEmpty())
                }
            }
        }
    }
}

// The first plan after startup is several times slower (the JVM has not optimised the planner yet),
// so one plan runs in the background as soon as the timetable is ready.
private fun Application.warmUpPlanner() {
    launch {
        while (!journeyPlanningService.isReady()) delay(1_000)
        try {
            planJourneys(JourneyRequest(from = LatLon(54.6857, 25.2876), to = LatLon(54.7316, 25.2420)))
            log.info("Journey planner warmed up")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Journey planner warm-up failed", e)
        }
    }
}

private suspend fun timetableLoaded(call: RoutingCall): Boolean {
    if (routes.isNotEmpty()) return true
    call.respond(HttpStatusCode.ServiceUnavailable, "Timetable data has not been loaded yet.")
    return false
}
