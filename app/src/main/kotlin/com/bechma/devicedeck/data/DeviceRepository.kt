package com.bechma.devicedeck.data

import androidx.datastore.core.DataStore
import com.bechma.devicedeck.domain.Device
import com.bechma.devicedeck.domain.DeviceRequest
import com.bechma.devicedeck.domain.DeviceRequestDispatcher
import com.bechma.devicedeck.domain.DevicesCatalog
import com.bechma.devicedeck.domain.MacAddress
import com.bechma.devicedeck.domain.RequestExecutionResult
import com.bechma.devicedeck.domain.WakeOnLanHandler
import com.bechma.devicedeck.domain.WakeOnLanRequest
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class DeviceRepository(
    private val dataStore: DataStore<DevicesCatalog>,
    private val wakeOnLanHandler: WakeOnLanHandler,
    private val dispatcher: DeviceRequestDispatcher,
) {
    val devices: Flow<List<Device>> = dataStore.data.map { it.devices }

    suspend fun getDevices(): List<Device> = dataStore.data.first().devices

    suspend fun findDeviceById(deviceId: String): Device? =
        getDevices().firstOrNull { it.id == deviceId }

    suspend fun findDeviceByIdOrName(query: String): Device? {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return null
        val list = getDevices()
        return list.firstOrNull { it.id == trimmed }
            ?: list.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
            ?: list.filter { it.name.contains(trimmed, ignoreCase = true) }.singleOrNull()
    }

    @OptIn(ExperimentalUuidApi::class)
    suspend fun addWakeOnLanDevice(
        name: String,
        macAddress: String,
        broadcastAddress: String = WakeOnLanRequest.DEFAULT_BROADCAST_ADDRESS,
        port: Int = WakeOnLanRequest.DEFAULT_PORT,
        requestLabel: String = "Wake on LAN",
    ): Device {
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty()) { "Device name cannot be blank." }
        val normalizedMac = MacAddress.parse(macAddress).normalized
        val normalizedHost = broadcastAddress.trim().ifEmpty { WakeOnLanRequest.DEFAULT_BROADCAST_ADDRESS }
        require(port in 1..65535) { "Port must be between 1 and 65535." }

        val device = Device(
            id = Uuid.random().toString(),
            name = trimmedName,
            requests = listOf(
                WakeOnLanRequest(
                    id = Uuid.random().toString(),
                    label = requestLabel.trim().ifEmpty { "Wake on LAN" },
                    macAddress = normalizedMac,
                    broadcastAddress = normalizedHost,
                    port = port,
                ),
            ),
        )
        upsertDevice(device)
        return device
    }

    suspend fun upsertDevice(device: Device): Device {
        dataStore.updateData { catalog ->
            val updated = catalog.devices.toMutableList()
            val index = updated.indexOfFirst { it.id == device.id }
            if (index >= 0) {
                updated[index] = device
            } else {
                updated.add(device)
            }
            catalog.copy(devices = updated)
        }
        return device
    }

    suspend fun deleteDevice(deviceId: String) {
        dataStore.updateData { catalog ->
            catalog.copy(devices = catalog.devices.filterNot { it.id == deviceId })
        }
    }

    suspend fun sendRequest(deviceId: String, requestId: String? = null): RequestExecutionResult {
        val device = findDeviceById(deviceId)
            ?: return RequestExecutionResult.Failure("Device not found.")
        val request: DeviceRequest = if (requestId != null) {
            device.requests.firstOrNull { it.id == requestId }
        } else {
            device.requests.firstOrNull()
        } ?: return RequestExecutionResult.Failure("No configured request found for ${device.name}.")

        return dispatcher.dispatch(device, request)
    }

    suspend fun sendRawWakeOnLan(
        macAddress: String,
        broadcastAddress: String = WakeOnLanRequest.DEFAULT_BROADCAST_ADDRESS,
        port: Int = WakeOnLanRequest.DEFAULT_PORT,
    ): RequestExecutionResult = wakeOnLanHandler.sendPacket(
        macAddress = macAddress,
        broadcastAddress = broadcastAddress,
        port = port,
    )
}
