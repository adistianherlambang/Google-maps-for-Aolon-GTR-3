package com.aolon.gtr3maps.data

enum class BleConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class BleDeviceItem(
    val name: String,
    val address: String,
    val isBonded: Boolean,
    val isGattConnected: Boolean = false,
    val isSaved: Boolean = false
) {
    val isPreferredWatch: Boolean
        get() = name.contains("Aolon GTR3", ignoreCase = true) ||
            name.contains("Aolon", ignoreCase = true) ||
            name.contains("GTR3", ignoreCase = true)
}

enum class TriggerReason(val label: String) {
    TURN("TURN"),
    NEAR_200M("<=200m"),
    NEAR_50M("<=50m"),
    ROUTINE_2M("2M_SILENT"),
    RECONNECT_SYNC("SYNC"),
    TEST("TEST")
}

data class BridgeLogEntry(
    val id: Long,
    val timestampText: String,
    val reason: String,
    val appIdHex: String,
    val payloadText: String,
    val result: String,
    val isError: Boolean = false
)

data class PermissionStatus(
    val notificationListenerGranted: Boolean = false,
    val bluetoothConnectGranted: Boolean = false,
    val bluetoothScanGranted: Boolean = false,
    val postNotificationsGranted: Boolean = true,
    val fineLocationGrantedForLegacyScan: Boolean = true
) {
    val coreBridgeReady: Boolean
        get() = notificationListenerGranted && bluetoothConnectGranted
}

data class BridgeUiState(
    val connectionState: BleConnectionState = BleConnectionState.DISCONNECTED,
    val connectionDetail: String = "Idle",
    val devices: List<BleDeviceItem> = emptyList(),
    val selectedDevice: BleDeviceItem? = null,
    val connectedDevice: BleDeviceItem? = null,
    val isScanning: Boolean = false,
    val isBridgeEnabled: Boolean = false,
    val activeNavPreview: String? = null,
    val permissions: PermissionStatus = PermissionStatus(),
    val logs: List<BridgeLogEntry> = emptyList(),
    val errorBanner: String? = null
)
