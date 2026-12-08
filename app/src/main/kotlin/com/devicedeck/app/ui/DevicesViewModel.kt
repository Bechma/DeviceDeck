package com.devicedeck.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.devicedeck.app.data.DeviceRepository
import com.devicedeck.app.domain.Device
import com.devicedeck.app.domain.MacAddress
import com.devicedeck.app.domain.RequestExecutionResult
import com.devicedeck.app.domain.WakeOnLanRequest
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DevicesUiState(
    val devices: List<Device> = emptyList(),
    val sendingRequestIds: Set<String> = emptySet(),
)

class DevicesViewModel(
    private val repository: DeviceRepository,
) : ViewModel() {

    private val sendingRequestIds = MutableStateFlow<Set<String>>(emptySet())

    val uiState: StateFlow<DevicesUiState> = combine(
        repository.devices,
        sendingRequestIds,
    ) { devices, sending ->
        DevicesUiState(
            devices = devices,
            sendingRequestIds = sending,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DevicesUiState(),
    )

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events.asSharedFlow()

    @OptIn(ExperimentalUuidApi::class)
    fun saveDevice(
        existingDevice: Device?,
        name: String,
        macAddress: String,
        broadcastAddress: String,
        port: Int,
        requestLabel: String,
    ) {
        viewModelScope.launch {
            val normalizedMac = MacAddress.parseOrNull(macAddress)?.normalized
            if (normalizedMac == null) {
                _events.emit("Invalid MAC address format.")
                return@launch
            }
            val cleanName = name.trim()
            if (cleanName.isEmpty()) {
                _events.emit("Device name cannot be empty.")
                return@launch
            }
            val cleanBroadcast = broadcastAddress.trim().ifEmpty {
                WakeOnLanRequest.DEFAULT_BROADCAST_ADDRESS
            }
            val cleanLabel = requestLabel.trim().ifEmpty { "Wake on LAN" }

            val existingWol = existingDevice?.primaryWakeOnLan
            val wolRequest = WakeOnLanRequest(
                id = existingWol?.id ?: Uuid.random().toString(),
                label = cleanLabel,
                macAddress = normalizedMac,
                broadcastAddress = cleanBroadcast,
                port = port,
            )

            val otherRequests = existingDevice?.requests
                ?.filterNot { it.id == existingWol?.id }
                .orEmpty()

            val device = Device(
                id = existingDevice?.id ?: Uuid.random().toString(),
                name = cleanName,
                requests = listOf(wolRequest) + otherRequests,
            )
            repository.upsertDevice(device)
            _events.emit(
                if (existingDevice == null) "Added ${device.name}" else "Updated ${device.name}",
            )
        }
    }

    fun deleteDevice(device: Device) {
        viewModelScope.launch {
            repository.deleteDevice(device.id)
            _events.emit("Removed ${device.name}")
        }
    }

    fun sendRequest(device: Device, requestId: String) {
        if (requestId in sendingRequestIds.value) return
        viewModelScope.launch {
            sendingRequestIds.value = sendingRequestIds.value + requestId
            try {
                when (val result = repository.sendRequest(device.id, requestId)) {
                    is RequestExecutionResult.Success -> _events.emit(result.message)
                    is RequestExecutionResult.Failure -> _events.emit(result.message)
                }
            } finally {
                sendingRequestIds.value = sendingRequestIds.value - requestId
            }
        }
    }

    fun notifyMessage(message: String) {
        _events.tryEmit(message)
    }

    class Factory(private val repository: DeviceRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            DevicesViewModel(repository) as T
    }
}
