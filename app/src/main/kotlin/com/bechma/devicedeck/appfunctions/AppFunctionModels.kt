package com.bechma.devicedeck.appfunctions

import androidx.appfunctions.AppFunctionSerializable

/**
 * A Wake-on-LAN request configured on a saved device.
 *
 * @property requestId Unique identifier of the request.
 * @property label Human-readable label for the request (for example, "Wake on LAN").
 * @property requestType The kind of network request (for example, "Wake-on-LAN").
 * @property macAddress Normalized MAC address (AA:BB:CC:DD:EE:FF) targeted by the magic packet.
 * @property broadcastAddress Broadcast IP or hostname the UDP magic packet is sent to.
 * @property port UDP destination port (typically 9 or 7).
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class WakeOnLanRequestSummary(
    val requestId: String,
    val label: String,
    val requestType: String,
    val macAddress: String,
    val broadcastAddress: String,
    val port: Int,
)

/**
 * A saved device in DeviceDeck together with its configured Wake-on-LAN requests.
 *
 * @property deviceId Unique identifier of the device.
 * @property name User-friendly name of the device (for example, "Workstation" or "NAS").
 * @property wakeOnLanRequests Wake-on-LAN requests configured for this device.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class DeviceSummary(
    val deviceId: String,
    val name: String,
    val wakeOnLanRequests: List<WakeOnLanRequestSummary>,
)

/**
 * Result of sending a Wake-on-LAN magic packet.
 *
 * @property deviceName Name of the targeted device, or the MAC address if sent directly.
 * @property macAddress Normalized MAC address encoded in the magic packet.
 * @property broadcastAddress Broadcast IP or hostname the UDP packet was sent to.
 * @property port UDP destination port used.
 * @property message Human-readable confirmation message.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class WakeDeviceResult(
    val deviceName: String,
    val macAddress: String,
    val broadcastAddress: String,
    val port: Int,
    val message: String,
)
