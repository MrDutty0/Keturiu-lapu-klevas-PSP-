package com.example.model

import kotlinx.serialization.Serializable

@Serializable
class Trip(
    val id: String,

    val blockId: String,
    val routeId: String,
    val serviceId: String,
    val shapeId: String,
    val directionId: String,

    val tripHeadsign: String,
    val directionName: String,
    val bikesAllowed: AllowStatus,
    val wheelchairAccessible: AllowStatus
) {
}