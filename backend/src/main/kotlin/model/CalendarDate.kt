package com.example.model
import com.example.model.ExceptionType
import kotlinx.datetime.LocalDate

import kotlinx.serialization.Serializable

@Serializable
class CalendarDate(
    val serviceId: String,

    val date: LocalDate,
    val exception: ExceptionType,
)
