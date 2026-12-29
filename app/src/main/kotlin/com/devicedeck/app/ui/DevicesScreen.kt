package com.devicedeck.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.collectLatest
import com.devicedeck.app.LocalNetworkPermission
import com.devicedeck.app.domain.Device
import com.devicedeck.app.domain.MacAddress
import com.devicedeck.app.domain.WakeOnLanRequest
import com.devicedeck.app.widget.WidgetPinHelper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesScreen(
    viewModel: DevicesViewModel,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val context = LocalContext.current

    var editingDevice by remember { mutableStateOf<Device?>(null) }
    var showEditorSheet by remember { mutableStateOf(false) }
    var showAgentInfoSheet by remember { mutableStateOf(false) }
    var hasLocalNetworkPermission by remember {
        mutableStateOf(LocalNetworkPermission.isGranted(context))
    }
    var pendingWakeAction by remember { mutableStateOf<Pair<Device, String>?>(null) }

    val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasLocalNetworkPermission = granted || LocalNetworkPermission.isGranted(context)
        val pending = pendingWakeAction
        pendingWakeAction = null
        if (hasLocalNetworkPermission && pending != null) {
            viewModel.sendRequest(pending.first, pending.second)
        } else if (!hasLocalNetworkPermission) {
            viewModel.notifyMessage(
                "Local Network permission is required on Android 17+ to send Wake-on-LAN packets.",
            )
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasLocalNetworkPermission = LocalNetworkPermission.isGranted(context)
    }

    val openAppSettings: () -> Unit = {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        )
        context.startActivity(intent)
    }

    val requestLocalNetworkPermission: () -> Unit = {
        if (LocalNetworkPermission.isRequired()) {
            localNetworkPermissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collectLatest { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("DeviceDeck") },
                scrollBehavior = scrollBehavior,
                actions = {
                    IconButton(onClick = { showAgentInfoSheet = true }) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "AI Agent / AppFunctions info",
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    editingDevice = null
                    showEditorSheet = true
                },
                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                text = { Text("Add device") },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        if (uiState.devices.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
            ) {
                if (!hasLocalNetworkPermission) {
                    LocalNetworkPermissionCard(
                        onGrantClick = requestLocalNetworkPermission,
                        onOpenSettingsClick = openAppSettings,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                EmptyDevicesState(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    onAddClick = {
                        editingDevice = null
                        showEditorSheet = true
                    },
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = 96.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!hasLocalNetworkPermission) {
                    item(key = "local_network_permission_banner") {
                        LocalNetworkPermissionCard(
                            onGrantClick = requestLocalNetworkPermission,
                            onOpenSettingsClick = openAppSettings,
                        )
                    }
                }
                items(items = uiState.devices, key = { it.id }) { device ->
                    DeviceCard(
                        device = device,
                        sendingRequestIds = uiState.sendingRequestIds,
                        onSendRequest = { requestId ->
                            if (LocalNetworkPermission.isGranted(context)) {
                                viewModel.sendRequest(device, requestId)
                            } else {
                                pendingWakeAction = device to requestId
                                requestLocalNetworkPermission()
                            }
                        },
                        onPinWidget = { requestId ->
                            val pinned = WidgetPinHelper.requestPinWakeWidget(
                                context = context,
                                deviceId = device.id,
                                requestId = requestId,
                            )
                            if (!pinned) {
                                viewModel.notifyMessage(
                                    "Your launcher doesn't support in-app widget pinning. Add the 1×1 Wake Button from your home screen.",
                                )
                            }
                        },
                        onEdit = {
                            editingDevice = device
                            showEditorSheet = true
                        },
                        onDelete = { viewModel.deleteDevice(device) },
                    )
                }
            }
        }
    }

    if (showEditorSheet) {
        DeviceEditorSheet(
            initialDevice = editingDevice,
            onDismiss = { showEditorSheet = false },
            onSave = { name, mac, broadcast, port, label ->
                viewModel.saveDevice(
                    existingDevice = editingDevice,
                    name = name,
                    macAddress = mac,
                    broadcastAddress = broadcast,
                    port = port,
                    requestLabel = label,
                )
                showEditorSheet = false
            },
        )
    }

    if (showAgentInfoSheet) {
        AgentCapabilitiesSheet(
            onDismiss = { showAgentInfoSheet = false },
        )
    }
}

@Composable
private fun LocalNetworkPermissionCard(
    onGrantClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Wifi,
                    contentDescription = null,
                )
                Text(
                    text = "Local Network permission required",
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            Text(
                text = "Android 17+ requires Local Network access to send Wake-on-LAN packets from the app, widgets, and AI agents.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onOpenSettingsClick) {
                    Text("Settings")
                }
                Spacer(Modifier.width(8.dp))
                Button(onClick = onGrantClick) {
                    Text("Grant access")
                }
            }
        }
    }
}

@Composable
private fun EmptyDevicesState(
    modifier: Modifier = Modifier,
    onAddClick: () -> Unit,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(72.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }
            Text(
                text = "No devices yet",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = "Add a device with a Wake-on-LAN MAC address to wake it from here, via a 1×1 home screen button, or through Gemini AppFunctions.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Button(onClick = onAddClick) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Add first device")
            }
        }
    }
}

@Composable
private fun DeviceCard(
    device: Device,
    sendingRequestIds: Set<String>,
    onSendRequest: (requestId: String) -> Unit,
    onPinWidget: (requestId: String) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Edit ${device.name}")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete ${device.name}")
                }
            }

            device.requests.forEachIndexed { index, request ->
                if (index > 0) {
                    HorizontalDivider()
                }
                val isSending = request.id in sendingRequestIds
                when (request) {
                    is WakeOnLanRequest -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = request.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = request.macAddress,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                    Text(
                                        text = "${request.broadcastAddress}:${request.port}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                FilledTonalButton(
                                    onClick = { onSendRequest(request.id) },
                                    enabled = !isSending,
                                ) {
                                    if (isSending) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.PowerSettingsNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isSending) "Sending" else "Wake")
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AssistChip(
                                    onClick = { onPinWidget(request.id) },
                                    label = { Text("Pin 1×1 widget") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Widgets,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeviceEditorSheet(
    initialDevice: Device?,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        macAddress: String,
        broadcastAddress: String,
        port: Int,
        requestLabel: String,
    ) -> Unit,
) {
    val existingWol = initialDevice?.primaryWakeOnLan
    var name by remember(initialDevice) { mutableStateOf(initialDevice?.name.orEmpty()) }
    var macAddress by remember(initialDevice) { mutableStateOf(existingWol?.macAddress.orEmpty()) }
    var broadcastAddress by remember(initialDevice) {
        mutableStateOf(existingWol?.broadcastAddress ?: WakeOnLanRequest.DEFAULT_BROADCAST_ADDRESS)
    }
    var portText by remember(initialDevice) {
        mutableStateOf((existingWol?.port ?: WakeOnLanRequest.DEFAULT_PORT).toString())
    }
    var requestLabel by remember(initialDevice) {
        mutableStateOf(existingWol?.label ?: "Wake on LAN")
    }

    val parsedMac = remember(macAddress) { MacAddress.parseOrNull(macAddress) }
    val parsedPort = remember(portText) { portText.toIntOrNull()?.takeIf { it in 1..65535 } }
    val canSave = name.isNotBlank() && parsedMac != null && parsedPort != null

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (initialDevice == null) "Add Wake-on-LAN Device" else "Edit Device",
                style = MaterialTheme.typography.titleLarge,
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Device name") },
                placeholder = { Text("Home PC, NAS, Media Server") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = macAddress,
                onValueChange = { macAddress = it },
                label = { Text("MAC address") },
                placeholder = { Text("AA:BB:CC:DD:EE:FF") },
                singleLine = true,
                isError = macAddress.isNotBlank() && parsedMac == null,
                supportingText = {
                    if (macAddress.isNotBlank() && parsedMac == null) {
                        Text("Enter 12 hex digits (e.g. AA:BB:CC:DD:EE:FF)")
                    } else if (parsedMac != null) {
                        Text("Normalized: ${parsedMac.normalized}")
                    }
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = broadcastAddress,
                onValueChange = { broadcastAddress = it },
                label = { Text("Broadcast address or host") },
                placeholder = { Text(WakeOnLanRequest.DEFAULT_BROADCAST_ADDRESS) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                    label = { Text("UDP port") },
                    singleLine = true,
                    isError = portText.isNotBlank() && parsedPort == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = portText == "9",
                    onClick = { portText = "9" },
                    label = { Text("9") },
                )
                FilterChip(
                    selected = portText == "7",
                    onClick = { portText = "7" },
                    label = { Text("7") },
                )
            }

            OutlinedTextField(
                value = requestLabel,
                onValueChange = { requestLabel = it },
                label = { Text("Action label") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        onSave(
                            name,
                            macAddress,
                            broadcastAddress,
                            parsedPort ?: WakeOnLanRequest.DEFAULT_PORT,
                            requestLabel,
                        )
                    },
                    enabled = canSave,
                ) {
                    Text(if (initialDevice == null) "Save" else "Update")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AgentCapabilitiesSheet(
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "On-Device AI Agent Tools",
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = "DeviceDeck exposes its Wake-on-LAN actions via Android AppFunctions (Android's native on-device MCP framework) so assistants like Google Gemini can discover and invoke them securely.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider()
            ToolDocRow("listDevices", "Lists all configured devices and their Wake-on-LAN targets.")
            ToolDocRow("wakeDevice", "Sends a Wake-on-LAN magic packet to a saved device by name or ID.")
            ToolDocRow("sendWakeOnLanPacket", "Sends a Wake-on-LAN magic packet directly to any MAC address.")
            ToolDocRow("addWakeOnLanDevice", "Saves a new Wake-on-LAN device to DeviceDeck.")
        }
    }
}

@Composable
private fun ToolDocRow(name: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
