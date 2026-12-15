package com.example.model

import kotlinx.serialization.Serializable

@Serializable
class Shape(
    val id: String,

    val longitude: Double,
    val latitude: Double,
    val sequence: Int,
) {
}