package com.aolon.gtr3maps.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aolon.gtr3maps.data.BleConnectionState
import com.aolon.gtr3maps.data.BleDeviceItem
import com.aolon.gtr3maps.data.BridgeLogEntry
import com.aolon.gtr3maps.data.BridgeUiState
import com.aolon.gtr3maps.ui.theme.LocalSemanticColors

@Composable
fun MainScreen(
    state: BridgeUiState,
    showPostNotificationsRow: Boolean,
    onSelectDevice: (BleDeviceItem) -> Unit,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    onScanClick: () -> Unit,
    onRequestNotificationAccess: () -> Unit,
    onRequestBluetoothConnect: () -> Unit,
    onRequestPostNotifications: () -> Unit,
    onBridgeToggle: (Boolean) -> Unit,
    onTestVibrate: () -> Unit,
    onTestSilent: () -> Unit,
    onClearLogs: () -> Unit,
    onDismissError: () -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "header") {
                HeaderBar(connectionState = state.connectionState)
            }

            if (state.errorBanner != null) {
                item(key = "error_banner") {
                    ErrorBanner(
                        message = state.errorBanner,
                        onDismiss = onDismissError
                    )
                }
            }

            item(key = "connection_card") {
                ConnectionCard(
                    state = state,
                    onSelectDevice = onSelectDevice,
                    onConnectClick = onConnectClick,
                    onDisconnectClick = onDisconnectClick,
                    onScanClick = onScanClick
                )
            }

            item(key = "permissions_card") {
                PermissionsCard(
                    state = state,
                    showPostNotificationsRow = showPostNotificationsRow,
                    onRequestNotificationAccess = onRequestNotificationAccess,
                    onRequestBluetoothConnect = onRequestBluetoothConnect,
                    onRequestPostNotifications = onRequestPostNotifications
                )
            }

            item(key = "bridge_card") {
                BridgeControlCard(
                    state = state,
                    onBridgeToggle = onBridgeToggle,
                    onTestVibrate = onTestVibrate,
                    onTestSilent = onTestSilent
                )
            }

            item(key = "log_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Log",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (state.logs.isNotEmpty()) {
                        TextButton(
                            onClick = onClearLogs,
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) {
                            Text("Clear")
                        }
                    }
                }
            }

            if (state.logs.isEmpty()) {
                item(key = "log_empty") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, LocalSemanticColors.current.cardBorder)
                    ) {
                        Text(
                            text = "No packets",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            } else {
                itemsIndexed(items = state.logs, key = { _, item -> item.id }) { index, entry ->
                    LogEntryRow(entry = entry)
                    if (index < state.logs.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderBar(connectionState: BleConnectionState) {
    val semantic = LocalSemanticColors.current
    val (bgColor, fgColor, label) = when (connectionState) {
        BleConnectionState.CONNECTED -> Triple(semantic.okBg, semantic.okText, "Connected")
        BleConnectionState.CONNECTING -> Triple(semantic.warnBg, semantic.warnText, "Connecting")
        BleConnectionState.ERROR -> Triple(semantic.errorBg, semantic.errorText, "Error")
        BleConnectionState.DISCONNECTED -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "Disconnected"
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "GTR3 Bridge",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = bgColor
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(fgColor)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = fgColor,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    onDismiss: () -> Unit
) {
    val semantic = LocalSemanticColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = semantic.errorBg
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = semantic.errorText,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Dismiss",
                    tint = semantic.errorText,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectionCard(
    state: BridgeUiState,
    onSelectDevice: (BleDeviceItem) -> Unit,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    onScanClick: () -> Unit
) {
    val semantic = LocalSemanticColors.current
    var dropdownExpanded by remember { mutableStateOf(false) }

    val selectedLabel = when {
        state.selectedDevice != null -> state.selectedDevice.name
        !state.permissions.bluetoothConnectGranted -> "Bluetooth permission needed"
        state.devices.isEmpty() -> "No paired watch"
        else -> "Select watch"
    }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, semantic.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ExposedDropdownMenuBox(
                expanded = dropdownExpanded,
                onExpandedChange = {
                    if (state.devices.isNotEmpty()) {
                        dropdownExpanded = !dropdownExpanded
                    }
                }
            ) {
                OutlinedTextField(
                    value = selectedLabel,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                )
                ExposedDropdownMenu(
                    expanded = dropdownExpanded,
                    onDismissRequest = { dropdownExpanded = false }
                ) {
                    state.devices.forEach { device ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "${device.name} (${device.address.takeLast(5)})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (device.isPreferredWatch) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            onClick = {
                                onSelectDevice(device)
                                dropdownExpanded = false
                            }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val isActiveLink = state.connectionState == BleConnectionState.CONNECTED ||
                    state.connectionState == BleConnectionState.CONNECTING
                Button(
                    onClick = if (isActiveLink) onDisconnectClick else onConnectClick,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(if (isActiveLink) "Disconnect" else "Connect")
                }

                OutlinedButton(
                    onClick = onScanClick,
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    if (state.isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Stop")
                    } else {
                        Text("Scan")
                    }
                }
            }

            if (state.connectionState == BleConnectionState.ERROR) {
                Text(
                    text = "Disconnect com.yc.aolon and retry.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PermissionsCard(
    state: BridgeUiState,
    showPostNotificationsRow: Boolean,
    onRequestNotificationAccess: () -> Unit,
    onRequestBluetoothConnect: () -> Unit,
    onRequestPostNotifications: () -> Unit
) {
    val semantic = LocalSemanticColors.current
    val allGranted = state.permissions.notificationListenerGranted &&
        state.permissions.bluetoothConnectGranted &&
        (!showPostNotificationsRow || state.permissions.postNotificationsGranted)

    var expanded by remember(allGranted) { mutableStateOf(!allGranted) }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, semantic.cardBorder)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Permissions",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (allGranted) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = semantic.okBg
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = semantic.okText,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "Ready",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = semantic.okText
                                )
                            }
                        }
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (expanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PermissionRow(
                    label = "Notification Access",
                    granted = state.permissions.notificationListenerGranted,
                    onGrant = onRequestNotificationAccess
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PermissionRow(
                    label = "Bluetooth Connect",
                    granted = state.permissions.bluetoothConnectGranted,
                    onGrant = onRequestBluetoothConnect
                )
                if (showPostNotificationsRow) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PermissionRow(
                        label = "Notifications",
                        granted = state.permissions.postNotificationsGranted,
                        onGrant = onRequestPostNotifications
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    label: String,
    granted: Boolean,
    onGrant: () -> Unit
) {
    val semantic = LocalSemanticColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (granted) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = "Granted",
                tint = semantic.okText,
                modifier = Modifier.size(18.dp)
            )
        } else {
            TextButton(
                onClick = onGrant,
                modifier = Modifier.heightIn(min = 44.dp)
            ) {
                Text("Allow")
            }
        }
    }
}

@Composable
private fun BridgeControlCard(
    state: BridgeUiState,
    onBridgeToggle: (Boolean) -> Unit,
    onTestVibrate: () -> Unit,
    onTestSilent: () -> Unit
) {
    val semantic = LocalSemanticColors.current
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, semantic.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Bridge",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (state.isBridgeEnabled && state.activeNavPreview != null) {
                        Text(
                            text = state.activeNavPreview,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Switch(
                    checked = state.isBridgeEnabled,
                    onCheckedChange = onBridgeToggle
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onTestVibrate,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "Test Vibrate",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
                OutlinedButton(
                    onClick = onTestSilent,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "Test Silent",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun LogEntryRow(entry: BridgeLogEntry) {
    val semantic = LocalSemanticColors.current
    val resultColor = if (entry.isError) semantic.errorText else MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${entry.timestampText} ${entry.reason} ${entry.appIdHex}",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = entry.result,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = resultColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = entry.payloadText,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
