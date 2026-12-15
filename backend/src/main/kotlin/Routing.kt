package com.example

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Application.configureRouting() {
    routing {
        get("/") {
            call.respondText("Hello, World!")
        }
        route("api/") {
            get("/vehicles") {
                call.respond(currentVehicles)
            }

            get("/calendar") {
                if(calendar.isEmpty()) {
                    call.respond(HttpStatusCode.ServiceUnavailable,"Calendar data has not been loaded yet.")

                    return@get
                }

                call.respond(calendar)
            }

            get("/calendar-dates") {
                if(calendarDates.isEmpty()) {
                    call.respond(HttpStatusCode.ServiceUnavailable,"Calendar dates data has not been loaded yet.")

                    return@get
                }

                call.respond(calendarDates)
            }

            get("/routes") {
                if(routes.isEmpty()) {
                    call.respond(HttpStatusCode.ServiceUnavailable,"Route data has not been loaded yet.")

                    return@get
                }

                call.respond(routes)
            }

            get("/shapes") {
                if(shapes.isEmpty()) {
                    call.respond(HttpStatusCode.ServiceUnavailable,"Shapes data has not been loaded yet.")

                    return@get
                }

                call.respond(shapes)
            }

            get("/stops") {
                if(stops.isEmpty()) {
                    call.respond(HttpStatusCode.ServiceUnavailable,"Stop data has not been loaded yet.")

                    return@get
                }

                call.respond(stops)
            }

            get("/stop-times") {
                if(stopTimes.isEmpty()) {
                    call.respond(HttpStatusCode.ServiceUnavailable,"Stop time data has not been loaded yet.")

                    return@get
                }

                call.respond(stopTimes)
            }

            get("/trips") {
                if(trips.isEmpty()) {
                    call.respond(HttpStatusCode.ServiceUnavailable,"Trip data has not been loaded yet.")

                    return@get
                }

                call.respond(trips)
            }
        }
    }
}