package com.example.model

import kotlinx.serialization.Serializable

@Serializable
enum class BoardingType(val id: Int) {
    ACTIVE(0),
    INACTIVE(1),
    ON_ARRANGE(2),
    ON_REQUEST(3);

    companion object{
        val boardingTypeIds = entries.associateBy { it.id }

        fun getById(id: Int?): BoardingType{
            return (boardingTypeIds[id ?: 0] ?: throw IllegalArgumentException("Unknown BoardingType id: $id"))
        }

    }
}