package com.example.model

import kotlinx.serialization.Serializable

@Serializable
enum class AllowStatus(val id: Int) {
    NO_INFO(0),
    ALLOWED(1),
    NOT_ALLOWED(2);

    companion object {
        val allowStatusIds = entries.associateBy { it.id }

        fun getById(id: Int?): AllowStatus{
            return (allowStatusIds[id ?: 0] ?: throw IllegalArgumentException("Unknown AllowStatus id: $id"))
        }
    }
}