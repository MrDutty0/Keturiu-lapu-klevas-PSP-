package com.example.model

import kotlinx.serialization.Serializable

@Serializable
class Stop (
    val id: String,

    val name: String,
    val description: String,
    val longitude: Double,
    val latitude: Double,
    val url: String,
){
}