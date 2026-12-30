package com.bechma.devicedeck.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class DevicesCatalog(
    val devices: List<Device> = emptyList(),
)

@Serializable
data class Device(
    val id: String,
    val name: String,
    val requests: List<DeviceRequest>,
) {
    val primaryWakeOnLan: WakeOnLanRequest?
        get() = requests.filterIsInstance<WakeOnLanRequest>().firstOrNull()
}

/**
 * Polymorphic request definition attached to a [Device].
 * Add future request types (HTTP webhook, SSH command, MQTT publish, etc.) as new subtypes here.
 */
@Serializable
sealed interface DeviceRequest {
    val id: String
    val label: String
    val typeLabel: String
}

@Serializable
@SerialName("wake_on_lan")
data class WakeOnLanRequest(
    override val id: String,
    override val label: String = "Wake on LAN",
    val macAddress: String,
    val broadcastAddress: String = DEFAULT_BROADCAST_ADDRESS,
    val port: Int = DEFAULT_PORT,
) : DeviceRequest {
    override val typeLabel: String
        get() = "Wake-on-LAN"

    companion object {
        const val DEFAULT_BROADCAST_ADDRESS = "255.255.255.255"
        const val DEFAULT_PORT = 9
    }
}
