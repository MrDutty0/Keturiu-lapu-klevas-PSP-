package com.example.model

import kotlinx.serialization.Serializable

@Serializable
class StopTime(
    val tripId: String,
    val stopId: String,

    val stopSequence: Int,
    val arrivalTime: ServiceTime,
    val departureTime: ServiceTime,
    val pickupType: BoardingType,
    val dropOffType: BoardingType
) {
}