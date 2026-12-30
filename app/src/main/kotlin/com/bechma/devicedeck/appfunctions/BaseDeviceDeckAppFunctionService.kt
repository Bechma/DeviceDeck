package com.bechma.devicedeck.appfunctions

import androidx.appfunctions.AppFunctionAppUnknownException
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionElementNotFoundException
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.AppFunctionPermissionRequiredException
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint
import com.bechma.devicedeck.LocalNetworkPermission
import com.bechma.devicedeck.appContainer
import com.bechma.devicedeck.domain.Device
import com.bechma.devicedeck.domain.MacAddress
import com.bechma.devicedeck.domain.RequestExecutionResult
import com.bechma.devicedeck.domain.WakeOnLanRequest

/**
 * Android AppFunctions entry point exposing DeviceDeck's device management and Wake-on-LAN
 * capabilities as on-device AI agent tools (Android's native MCP equivalent for Gemini and
 * system-authorized agents).
 */
@AppFunctionServiceEntryPoint(
    serviceName = "DeviceDeckAppFunctionService",
    appFunctionXmlFileName = "devicedeck_app_functions",
)
abstract class BaseDeviceDeckAppFunctionService : AppFunctionService() {

    /**
     * Lists all devices configured in DeviceDeck along with their Wake-on-LAN request details.
     *
     * @return All saved devices and their Wake-on-LAN targets.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun listDevices(): List<DeviceSummary> {
        return applicationContext.appContainer.deviceRepository
            .getDevices()
            .map(Device::toSummary)
    }

    /**
     * Sends a Wake-on-LAN magic packet to a configured device matched by its device ID or name.
     *
     * @param deviceQuery Exact device ID or case-insensitive device name (for example, "Home PC").
     * @return Details and confirmation of the Wake-on-LAN packet that was sent.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun wakeDevice(deviceQuery: String): WakeDeviceResult {
        if (deviceQuery.isBlank()) {
            throw AppFunctionInvalidArgumentException("deviceQuery must not be blank.")
        }

        val repository = applicationContext.appContainer.deviceRepository
        val device = repository.findDeviceByIdOrName(deviceQuery)
            ?: throw AppFunctionElementNotFoundException(
                "No configured device matched '$deviceQuery'. Call listDevices to see available devices.",
            )

        val wolRequest = device.primaryWakeOnLan
            ?: throw AppFunctionElementNotFoundException(
                "Device '${device.name}' does not have a Wake-on-LAN request configured.",
            )

        if (!LocalNetworkPermission.isGranted(applicationContext)) {
            throw AppFunctionPermissionRequiredException(LocalNetworkPermission.MISSING_MESSAGE)
        }

        return when (val result = repository.sendRequest(device.id, wolRequest.id)) {
            is RequestExecutionResult.Success -> WakeDeviceResult(
                deviceName = device.name,
                macAddress = wolRequest.macAddress,
                broadcastAddress = wolRequest.broadcastAddress,
                port = wolRequest.port,
                message = result.message,
            )
            is RequestExecutionResult.Failure -> throw AppFunctionAppUnknownException(result.message)
        }
    }

    /**
     * Sends a Wake-on-LAN magic packet directly to a MAC address without requiring a saved device.
     *
     * @param macAddress Target network adapter MAC address (for example, "AA:BB:CC:DD:EE:FF").
     * @param broadcastAddress Optional broadcast IP or hostname for the UDP magic packet. Defaults to 255.255.255.255 when omitted.
     * @param port Optional UDP destination port (1 to 65535). Defaults to 9 when omitted.
     * @return Details and confirmation of the Wake-on-LAN packet that was sent.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun sendWakeOnLanPacket(
        macAddress: String,
        broadcastAddress: String? = null,
        port: Int? = null,
    ): WakeDeviceResult {
        val parsedMac = MacAddress.parseOrNull(macAddress)
            ?: throw AppFunctionInvalidArgumentException(
                "Invalid MAC address '$macAddress'. Expected format like AA:BB:CC:DD:EE:FF.",
            )
        val resolvedPort = port ?: WakeOnLanRequest.DEFAULT_PORT
        if (resolvedPort !in 1..65535) {
            throw AppFunctionInvalidArgumentException("Port must be between 1 and 65535.")
        }

        val resolvedBroadcast = broadcastAddress?.trim()
            ?.ifEmpty { null }
            ?: WakeOnLanRequest.DEFAULT_BROADCAST_ADDRESS

        if (!LocalNetworkPermission.isGranted(applicationContext)) {
            throw AppFunctionPermissionRequiredException(LocalNetworkPermission.MISSING_MESSAGE)
        }

        val repository = applicationContext.appContainer.deviceRepository

        return when (
            val result = repository.sendRawWakeOnLan(
                macAddress = parsedMac.normalized,
                broadcastAddress = resolvedBroadcast,
                port = resolvedPort,
            )
        ) {
            is RequestExecutionResult.Success -> WakeDeviceResult(
                deviceName = parsedMac.normalized,
                macAddress = parsedMac.normalized,
                broadcastAddress = resolvedBroadcast,
                port = resolvedPort,
                message = result.message,
            )
            is RequestExecutionResult.Failure -> throw AppFunctionAppUnknownException(result.message)
        }
    }

    /**
     * Adds and saves a new Wake-on-LAN device in DeviceDeck so it can be woken later by name or widget.
     *
     * @param name Friendly name for the new device (for example, "Office Desktop").
     * @param macAddress Network adapter MAC address (for example, "AA:BB:CC:DD:EE:FF").
     * @param broadcastAddress Optional broadcast IP or hostname for UDP magic packets. Defaults to 255.255.255.255 when omitted.
     * @param port Optional UDP destination port (1 to 65535). Defaults to 9 when omitted.
     * @return The saved device summary.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun addWakeOnLanDevice(
        name: String,
        macAddress: String,
        broadcastAddress: String? = null,
        port: Int? = null,
    ): DeviceSummary {
        if (name.isBlank()) {
            throw AppFunctionInvalidArgumentException("Device name must not be blank.")
        }
        val parsedMac = MacAddress.parseOrNull(macAddress)
            ?: throw AppFunctionInvalidArgumentException(
                "Invalid MAC address '$macAddress'. Expected format like AA:BB:CC:DD:EE:FF.",
            )
        val resolvedPort = port ?: WakeOnLanRequest.DEFAULT_PORT
        if (resolvedPort !in 1..65535) {
            throw AppFunctionInvalidArgumentException("Port must be between 1 and 65535.")
        }
        val resolvedBroadcast = broadcastAddress?.trim()
            ?.ifEmpty { null }
            ?: WakeOnLanRequest.DEFAULT_BROADCAST_ADDRESS

        val device = applicationContext.appContainer.deviceRepository.addWakeOnLanDevice(
            name = name,
            macAddress = parsedMac.normalized,
            broadcastAddress = resolvedBroadcast,
            port = resolvedPort,
        )
        return device.toSummary()
    }
}

private fun Device.toSummary(): DeviceSummary = DeviceSummary(
    deviceId = id,
    name = name,
    wakeOnLanRequests = requests
        .filterIsInstance<WakeOnLanRequest>()
        .map { req ->
            WakeOnLanRequestSummary(
                requestId = req.id,
                label = req.label,
                requestType = req.typeLabel,
                macAddress = req.macAddress,
                broadcastAddress = req.broadcastAddress,
                port = req.port,
            )
        },
)
