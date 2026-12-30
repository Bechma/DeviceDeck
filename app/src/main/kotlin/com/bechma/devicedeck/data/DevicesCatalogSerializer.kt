package com.bechma.devicedeck.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import com.bechma.devicedeck.domain.DevicesCatalog
import java.io.InputStream
import java.io.OutputStream
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object DevicesCatalogSerializer : Serializer<DevicesCatalog> {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    override val defaultValue: DevicesCatalog = DevicesCatalog()

    override suspend fun readFrom(input: InputStream): DevicesCatalog {
        val raw = input.readBytes().decodeToString()
        if (raw.isBlank()) return defaultValue
        return try {
            json.decodeFromString<DevicesCatalog>(raw)
        } catch (e: SerializationException) {
            throw CorruptionException("Unable to deserialize devices catalog.", e)
        }
    }

    override suspend fun writeTo(t: DevicesCatalog, output: OutputStream) {
        val encoded = json.encodeToString(t)
        output.write(encoded.encodeToByteArray())
    }
}
