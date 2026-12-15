package com.example.model

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

@Serializable
class Calendar(
    val serviceId: String,

    val runsOnMondays: Boolean,
    val runsOnTuesdays: Boolean,
    val runsOnWednesdays: Boolean,
    val runsOnThursdays: Boolean,
    val runsOnFridays: Boolean,
    val runsOnSaturdays: Boolean,
    val runsOnSundays: Boolean,
    val startDate: LocalDate,
    val endDate: LocalDate,
) {
}