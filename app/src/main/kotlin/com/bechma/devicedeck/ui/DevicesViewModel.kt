package com.bechma.devicedeck.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.bechma.devicedeck.data.DeviceRepository
import com.bechma.devicedeck.domain.Device
import com.bechma.devicedeck.domain.MacAddress
import com.bechma.devicedeck.domain.RequestExecutionResult
import com.bechma.devicedeck.domain.WakeOnLanRequest
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class DeviceEditorDraft(
    val editingDeviceId: String? = null,
    val name: String = "",
    val macAddress: String = "",
    val broadcastAddress: String = WakeOnLanRequest.DEFAULT_BROADCAST_ADDRESS,
    val portText: String = WakeOnLanRequest.DEFAULT_PORT.toString(),
    val requestLabel: String = "Wake on LAN",
) {
    val isEditing: Boolean
        get() = editingDeviceId != null
}

data class DevicesUiState(
    val devices: List<Device> = emptyList(),
    val sendingRequestIds: Set<String> = emptySet(),
)

class DevicesViewModel(
    private val repository: DeviceRepository,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {

    private val sendingRequestIds = MutableStateFlow<Set<String>>(emptySet())

    private val _editorDraft = MutableStateFlow(restoreDraft(savedStateHandle))
    val editorDraft: StateFlow<DeviceEditorDraft?> = _editorDraft.asStateFlow()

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

    fun openAddDeviceEditor() {
        setEditorDraft(DeviceEditorDraft())
    }

    fun openEditDeviceEditor(device: Device) {
        val existingWol = device.primaryWakeOnLan
        setEditorDraft(
            DeviceEditorDraft(
                editingDeviceId = device.id,
                name = device.name,
                macAddress = existingWol?.macAddress.orEmpty(),
                broadcastAddress = existingWol?.broadcastAddress
                    ?: WakeOnLanRequest.DEFAULT_BROADCAST_ADDRESS,
                portText = (existingWol?.port ?: WakeOnLanRequest.DEFAULT_PORT).toString(),
                requestLabel = existingWol?.label ?: "Wake on LAN",
            ),
        )
    }

    fun updateEditorDraft(transform: (DeviceEditorDraft) -> DeviceEditorDraft) {
        val current = _editorDraft.value ?: return
        setEditorDraft(transform(current))
    }

    fun dismissEditor() {
        setEditorDraft(null)
    }

    fun saveEditorDraft() {
        val draft = _editorDraft.value ?: return
        val port = draft.portText.toIntOrNull()?.takeIf { it in 1..65535 }
        if (port == null) {
            _events.tryEmit("Port must be between 1 and 65535.")
            return
        }
        viewModelScope.launch {
            val existingDevice = draft.editingDeviceId?.let { repository.findDeviceById(it) }
            val saved = saveDeviceInternal(
                existingDevice = existingDevice,
                name = draft.name,
                macAddress = draft.macAddress,
                broadcastAddress = draft.broadcastAddress,
                port = port,
                requestLabel = draft.requestLabel,
            )
            if (saved) {
                setEditorDraft(null)
            }
        }
    }

    fun saveDevice(
        existingDevice: Device?,
        name: String,
        macAddress: String,
        broadcastAddress: String,
        port: Int,
        requestLabel: String,
    ) {
        viewModelScope.launch {
            saveDeviceInternal(
                existingDevice = existingDevice,
                name = name,
                macAddress = macAddress,
                broadcastAddress = broadcastAddress,
                port = port,
                requestLabel = requestLabel,
            )
        }
    }

    @OptIn(ExperimentalUuidApi::class)
    private suspend fun saveDeviceInternal(
        existingDevice: Device?,
        name: String,
        macAddress: String,
        broadcastAddress: String,
        port: Int,
        requestLabel: String,
    ): Boolean {
        val normalizedMac = MacAddress.parseOrNull(macAddress)?.normalized
        if (normalizedMac == null) {
            _events.emit("Invalid MAC address format.")
            return false
        }
        val cleanName = name.trim()
        if (cleanName.isEmpty()) {
            _events.emit("Device name cannot be empty.")
            return false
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
        return true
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

    private fun setEditorDraft(draft: DeviceEditorDraft?) {
        _editorDraft.value = draft
        if (draft == null) {
            savedStateHandle.remove<String>(KEY_EDITOR_DRAFT)
        } else {
            savedStateHandle[KEY_EDITOR_DRAFT] = draftJson.encodeToString(draft)
        }
    }

    companion object {
        internal const val KEY_EDITOR_DRAFT = "device_editor_draft"

        private val draftJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private fun restoreDraft(savedStateHandle: SavedStateHandle): DeviceEditorDraft? {
            val encoded = savedStateHandle.get<String>(KEY_EDITOR_DRAFT) ?: return null
            return runCatching { draftJson.decodeFromString<DeviceEditorDraft>(encoded) }.getOrNull()
        }

        fun factory(repository: DeviceRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                DevicesViewModel(
                    repository = repository,
                    savedStateHandle = createSavedStateHandle(),
                )
            }
        }
    }
}
