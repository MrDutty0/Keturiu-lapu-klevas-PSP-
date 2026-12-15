package com.example.model

import kotlinx.serialization.Serializable

@Serializable(ServiceTimeSerializer::class)
@JvmInline
value class ServiceTime(
    val secondsOfDay: Int
): Comparable<ServiceTime> {
    val hours: Int get() = secondsOfDay / 3600
    val minutes: Int get() = secondsOfDay / 60 % 60
    val seconds: Int get() = secondsOfDay % 60



    override fun compareTo(other: ServiceTime): Int {
        return this.secondsOfDay - other.secondsOfDay
    }

    override fun toString(): String {
        return "%02d:%02d:%02d".format(hours, minutes, seconds)
    }

    companion object {
        fun parse(string: String): ServiceTime {
            val (hours, minutes, seconds ) = string.trim().split(":").map { it.toInt() }

            require(seconds in 0..59 && minutes in 0..59) { "Invalid GTFS time" }

            return ServiceTime(hours*3600 + minutes*60 + seconds)
        }
    }
}