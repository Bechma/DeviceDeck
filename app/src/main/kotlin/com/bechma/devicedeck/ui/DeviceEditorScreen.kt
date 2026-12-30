package com.bechma.devicedeck.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bechma.devicedeck.domain.MacAddress
import com.bechma.devicedeck.domain.WakeOnLanRequest

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceEditorScreen(
    draft: DeviceEditorDraft,
    snackbarHostState: SnackbarHostState,
    onDraftChange: ((DeviceEditorDraft) -> DeviceEditorDraft) -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    BackHandler(onBack = onCancel)

    val parsedMac = remember(draft.macAddress) { MacAddress.parseOrNull(draft.macAddress) }
    val parsedPort = remember(draft.portText) {
        draft.portText.toIntOrNull()?.takeIf { it in 1..65535 }
    }
    val canSave = draft.name.isNotBlank() && parsedMac != null && parsedPort != null

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (!draft.isEditing) "Add Wake-on-LAN Device" else "Edit Device",
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close editor",
                        )
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 2.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .imePadding()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(onClick = onCancel) {
                            Text("Cancel")
                        }
                        Spacer(Modifier.width(12.dp))
                        Button(
                            onClick = onSave,
                            enabled = canSave,
                        ) {
                            Text(if (!draft.isEditing) "Save" else "Update")
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = draft.name,
                onValueChange = { value -> onDraftChange { it.copy(name = value) } },
                label = { Text("Device name") },
                placeholder = { Text("Home PC, NAS, Media Server") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = draft.macAddress,
                onValueChange = { value -> onDraftChange { it.copy(macAddress = value) } },
                label = { Text("MAC address") },
                placeholder = { Text("AA:BB:CC:DD:EE:FF") },
                singleLine = true,
                isError = draft.macAddress.isNotBlank() && parsedMac == null,
                supportingText = {
                    if (draft.macAddress.isNotBlank() && parsedMac == null) {
                        Text("Enter 12 hex digits (e.g. AA:BB:CC:DD:EE:FF)")
                    } else if (parsedMac != null) {
                        Text("Normalized: ${parsedMac.normalized}")
                    }
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = draft.broadcastAddress,
                onValueChange = { value -> onDraftChange { it.copy(broadcastAddress = value) } },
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
                    value = draft.portText,
                    onValueChange = { value ->
                        val digits = value.filter(Char::isDigit).take(5)
                        onDraftChange { it.copy(portText = digits) }
                    },
                    label = { Text("UDP port") },
                    singleLine = true,
                    isError = draft.portText.isNotBlank() && parsedPort == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = draft.portText == "9",
                    onClick = { onDraftChange { it.copy(portText = "9") } },
                    label = { Text("9") },
                )
                FilterChip(
                    selected = draft.portText == "7",
                    onClick = { onDraftChange { it.copy(portText = "7") } },
                    label = { Text("7") },
                )
            }

            OutlinedTextField(
                value = draft.requestLabel,
                onValueChange = { value -> onDraftChange { it.copy(requestLabel = value) } },
                label = { Text("Action label") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
