package com.example.model

import kotlinx.serialization.Serializable

@Serializable
class Route(
    val id: String,

    val shortName: String,
    val longName: String,
    val routeType: RouteType,
    val url: String,
    val color: String,
    val foregroundColor: String,
    val sortOrder: Int,
) {
}