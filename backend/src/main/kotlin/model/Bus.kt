package com.example.model

import kotlinx.serialization.Serializable

@Serializable
data class Bus(
    val vehicleTypeCode: Int, // GPS code: 1=trolleybus, 2=bus, 3=tram.
    val route: String, // e.g. 1G, 3G
    val longitude: Double,
    val latitude: Double,
    val speedKmh: Int,
    val azimuthDegrees: Int, // Heading in degrees, from 0 to 359.
    val vehicleId: String,
    val K: Boolean, // Has air conditioning.
    val W: Boolean, // Has Wi-Fi.
    val N: Boolean, // Marked as a new vehicle.
    val Z: Boolean, // Is a low-floor vehicle.
    val D: Boolean, // Suitable for carrying bicycles.
)
