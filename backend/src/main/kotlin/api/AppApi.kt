package com.example.api

import com.example.currentVehicles
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing

// The endpoints the Android app calls (its data/ServerApi.kt). Answers use the classes in AppModels.kt.
fun Application.configureAppApi() {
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
        }
    }
}
