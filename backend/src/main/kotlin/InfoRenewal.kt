package com.example

import io.ktor.server.application.Application
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.server.application.ApplicationStopped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.apache.commons.csv.CSVFormat
import java.io.StringReader

private const val POLL_INTERVAL_MS = 6_000L

@Volatile
var currentVehicles: List<Bus> = emptyList()


suspend fun getBusLocations(client: HttpClient): String {
    val response: HttpResponse = client.get("https://m.stops.lt/vilnius/gps.txt")
    val body: String = response.bodyAsText()

    return body
}


fun parseBusCSV(busCSV: String): List<Bus> {
    val format = CSVFormat.DEFAULT.builder()
        .setHeader(
            "vehicle_type_code",
            "route",
            "longitude",
            "latitude",
            "speed_kmh",
            "azimuth_degrees",
            "vehicle_id_and_flags",
            "passenger_count",
            "capacity",
        )
        .build()

    val records = format.parse(StringReader(busCSV)).use { it.records }

    val buses: List<Bus> = records.map { r ->
        val idAndFlags = r["vehicle_id_and_flags"].split(" ")
        val flags = idAndFlags.getOrElse(1, { "" })

        Bus(
            vehicleTypeCode = r["vehicle_type_code"].toInt(),
            route = r["route"],
            longitude = r["longitude"].toDouble() / 1_000_000,
            latitude = r["latitude"].toDouble() / 1_000_000,
            speedKmh = r["speed_kmh"].toInt(),
            azimuthDegrees = r["azimuth_degrees"].toInt(),
            vehicleId = idAndFlags.first(),
            K = flags.contains("K"),
            W = flags.contains("W"),
            N = flags.contains("N"),
            Z = flags.contains("Z"),
            D = flags.contains("D"),
        )
    }

    return buses
}


fun Application.startPolling() {
    val client = HttpClient(CIO)
    monitor.subscribe(ApplicationStopped) { client.close() }

    launch {
        while (isActive) {
            try {
                val busCSV: String = getBusLocations(client)
                currentVehicles = parseBusCSV(busCSV)
            } catch (e: CancellationException) {
                throw(e)
            }
            catch (e: Exception) {
                environment.log.warn("Polling failed; keeping the last successful vehicle data", e)
            }
            delay(POLL_INTERVAL_MS)
        }
    }
}