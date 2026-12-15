package com.example.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

object ServiceTimeSerializer: KSerializer<ServiceTime> {
    override val descriptor: SerialDescriptor =  PrimitiveSerialDescriptor("com.example.model.ServiceTime", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ServiceTime): Unit {
        encoder.encodeString(value.toString())
    }

    override fun deserialize(decoder: Decoder): ServiceTime {
        return ServiceTime.parse(decoder.decodeString())
    }
}