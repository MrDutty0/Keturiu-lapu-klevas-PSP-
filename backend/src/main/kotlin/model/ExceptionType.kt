package com.example.model
import kotlinx.serialization.Serializable

@Serializable
enum class ExceptionType(val id: Int) {
    UNKNOWN(0),
    ADDED(1),
    CANCELED(2);

    companion object{
        val exceptionTypeIds = entries.associateBy { it.id }

        fun getById(id: Int?): ExceptionType{
            return (exceptionTypeIds[id ?: 0] ?: throw IllegalArgumentException("Unknown ExceptionType id: $id"))
        }

    }

}