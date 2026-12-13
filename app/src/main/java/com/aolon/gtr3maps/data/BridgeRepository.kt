package com.aolon.gtr3maps.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanCallback
import android.content.Context
import android.os.SystemClock
import com.aolon.gtr3maps.ble.BleDeviceDiscovery
import com.aolon.gtr3maps.ble.GattPushOutcome
import com.aolon.gtr3maps.ble.GattPushRequest
import com.aolon.gtr3maps.ble.Gtr3GattClient
import com.aolon.gtr3maps.ble.PermissionHelper
import com.aolon.gtr3maps.maps.BridgeTriggerEngine
import com.aolon.gtr3maps.maps.ParsedNavigation
import com.aolon.gtr3maps.maps.TriggerDecision
import com.aolon.gtr3maps.protocol.Gtr3Protocol
import com.aolon.gtr3maps.protocol.PacketEncoder
import com.aolon.gtr3maps.service.BleBridgeService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

class BridgeRepository(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val preferences = BridgePreferences(appContext)
    private val discovery = BleDeviceDiscovery(appContext)
    private val triggerEngine = BridgeTriggerEngine(clockMs = { SystemClock.elapsedRealtime() })
    private val logSeq = AtomicLong(0L)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _uiState = MutableStateFlow(BridgeUiState())
    val uiState: StateFlow<BridgeUiState> = _uiState.asStateFlow()

    private var savedConfig = SavedBridgeConfig()
    private var scanCallback: ScanCallback? = null
    private var scanTimeoutJob: Job? = null
    private var activeNavSnapshotProvider: (() -> ParsedNavigation?)? = null

    val gattClient: Gtr3GattClient = Gtr3GattClient(
        context = appContext,
        scope = scope,
        onConnectionStateChanged = { state, detail, device ->
            handleGattStateChanged(state, detail, device)
        },
        onReadyForSync = {
            handleGattReadyForSync()
        },
        onPushCompleted = { outcome ->
            recordPushOutcome(outcome)
        },
        onTelemetryEvent = { message, isError ->
            appendSystemLog(reason = "BLE", text = message, isError = isError)
        }
    )

    init {
        scope.launch {
            val initial = preferences.configFlow.first()
            savedConfig = initial
            _uiState.update { it.copy(isBridgeEnabled = initial.bridgeEnabled) }
            refreshPermissionsAndDevices()

            if (initial.bridgeEnabled && PermissionHelper.hasBluetoothConnect(appContext)) {
                BleBridgeService.startBridge(appContext)
            }
        }
    }

    fun registerActiveNavProvider(provider: (() -> ParsedNavigation?)?) {
        activeNavSnapshotProvider = provider
    }

    fun refreshPermissionsAndDevices() {
        val perms = PermissionHelper.checkStatus(appContext)
        val discovered = discovery.loadPairedAndConnectedDevices(savedConfig.savedMac)

        _uiState.update { current ->
            val currentSelected = current.selectedDevice
            val mergedDevices = mergeDevices(current.devices, discovered)
            val resolvedSelected = when {
                currentSelected != null -> mergedDevices.firstOrNull { it.address == currentSelected.address }
                    ?: currentSelected
                savedConfig.savedMac != null -> mergedDevices.firstOrNull {
                    it.address.equals(savedConfig.savedMac, ignoreCase = true)
                } ?: mergedDevices.firstOrNull()
                else -> mergedDevices.firstOrNull()
            }
            val updatedBanner = if (perms.coreBridgeReady && current.errorBanner?.contains("permission", true) == true) {
                null
            } else {
                current.errorBanner
            }
            current.copy(
                permissions = perms,
                devices = mergedDevices,
                selectedDevice = resolvedSelected,
                errorBanner = updatedBanner
            )
        }
    }

    fun selectDevice(device: BleDeviceItem) {
        _uiState.update { it.copy(selectedDevice = device, errorBanner = null) }
        savedConfig = savedConfig.copy(savedMac = device.address, savedName = device.name)
        scope.launch {
            preferences.saveDevice(device.address, device.name)
        }
    }

    fun connectSelectedDevice() {
        refreshPermissionsAndDevices()
        val state = _uiState.value
        if (!state.permissions.bluetoothConnectGranted) {
            _uiState.update { it.copy(errorBanner = "Grant Bluetooth Connect permission first") }
            return
        }
        if (!discovery.isBluetoothEnabled()) {
            _uiState.update { it.copy(errorBanner = "Enable Bluetooth on the phone") }
            return
        }
        val target = state.selectedDevice ?: state.devices.firstOrNull()
        if (target == null) {
            _uiState.update { it.copy(errorBanner = "No paired watch found. Pair Aolon GTR3 or tap Scan.") }
            return
        }
        selectDevice(target)
        _uiState.update { it.copy(errorBanner = null) }
        BleBridgeService.startForConnect(appContext, target.address)
    }

    fun disconnectDevice() {
        gattClient.disconnect()
        if (!_uiState.value.isBridgeEnabled) {
            BleBridgeService.stop(appContext)
        }
    }

    fun connectAddressInternal(address: String) {
        val btDevice = discovery.findBluetoothDevice(address)
        if (btDevice == null) {
            _uiState.update {
                it.copy(
                    connectionState = BleConnectionState.ERROR,
                    connectionDetail = "Device $address unavailable"
                )
            }
            return
        }
        gattClient.connect(btDevice)
    }

    fun startOrStopScan() {
        if (_uiState.value.isScanning) {
            stopScan()
            return
        }
        if (!discovery.isBluetoothEnabled()) {
            _uiState.update { it.copy(errorBanner = "Enable Bluetooth before scanning") }
            return
        }
        _uiState.update { it.copy(isScanning = true, errorBanner = null) }
        val cb = discovery.startLeScan(
            savedMac = savedConfig.savedMac,
            onDeviceFound = { found ->
                _uiState.update { current ->
                    val merged = mergeDevices(current.devices, listOf(found))
                    val selected = current.selectedDevice ?: merged.firstOrNull()
                    current.copy(devices = merged, selectedDevice = selected)
                }
            },
            onScanError = { err ->
                _uiState.update { it.copy(isScanning = false, errorBanner = err) }
                appendSystemLog(reason = "SCAN", text = err, isError = true)
            }
        )
        if (cb == null) {
            _uiState.update { it.copy(isScanning = false) }
            return
        }
        scanCallback = cb
        scanTimeoutJob?.cancel()
        scanTimeoutJob = scope.launch {
            delay(10_000L)
            stopScan()
        }
    }

    fun stopScan() {
        scanTimeoutJob?.cancel()
        scanTimeoutJob = null
        discovery.stopLeScan(scanCallback)
        scanCallback = null
        _uiState.update { it.copy(isScanning = false) }
    }

    fun setBridgeEnabled(enabled: Boolean) {
        refreshPermissionsAndDevices()
        val state = _uiState.value
        if (enabled && !state.permissions.bluetoothConnectGranted) {
            _uiState.update { it.copy(errorBanner = "Grant Bluetooth Connect before enabling Bridge") }
            return
        }
        if (enabled && !state.permissions.notificationListenerGranted) {
            _uiState.update { it.copy(errorBanner = "Grant Notification Access for Google Maps") }
            return
        }

        savedConfig = savedConfig.copy(bridgeEnabled = enabled)
        _uiState.update { it.copy(isBridgeEnabled = enabled, errorBanner = null) }
        scope.launch {
            preferences.setBridgeEnabled(enabled)
        }

        if (enabled) {
            val macToConnect = state.selectedDevice?.address ?: savedConfig.savedMac
            if (state.connectionState == BleConnectionState.DISCONNECTED ||
                state.connectionState == BleConnectionState.ERROR
            ) {
                if (macToConnect != null && discovery.isBluetoothEnabled()) {
                    BleBridgeService.startForConnect(appContext, macToConnect)
                } else {
                    BleBridgeService.startBridge(appContext)
                }
            } else {
                BleBridgeService.startBridge(appContext)
            }

            // If Google Maps is already navigating when Bridge flips ON, sync it immediately.
            val currentNav = activeNavSnapshotProvider?.invoke()
            if (currentNav != null) {
                onMapsNavigationUpdate(currentNav)
            }
        } else {
            triggerEngine.onNavigationRemoved()
            _uiState.update { it.copy(activeNavPreview = null) }
            if (state.connectionState == BleConnectionState.DISCONNECTED) {
                BleBridgeService.stop(appContext)
            }
        }
    }

    fun sendTestVibrate() {
        enqueueWatchPush(
            reasonLabel = TriggerReason.TEST.label,
            appId = Gtr3Protocol.APP_ID_OTHERS_VIBRATE,
            text = "→ 50m Belok Kanan",
            isMapsUpdate = false
        )
    }

    fun sendTestSilent() {
        enqueueWatchPush(
            reasonLabel = TriggerReason.TEST.label,
            appId = Gtr3Protocol.APP_ID_GOOGLE_MAPS_SILENT,
            text = "↑ Lurus 1.2 km",
            isMapsUpdate = false
        )
    }

    fun clearLogs() {
        _uiState.update { it.copy(logs = emptyList()) }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorBanner = null) }
    }

    fun onMapsNavigationUpdate(parsed: ParsedNavigation) {
        if (!_uiState.value.isBridgeEnabled) return
        _uiState.update { it.copy(activeNavPreview = parsed.watchText) }

        val decision = triggerEngine.onNavigationUpdate(parsed) ?: return
        dispatchDecision(decision)
    }

    fun onMapsNavigationRemoved() {
        triggerEngine.onNavigationRemoved()
        _uiState.update { it.copy(activeNavPreview = null) }
    }

    fun checkRoutineTimerTick() {
        if (!_uiState.value.isBridgeEnabled) return
        val decision = triggerEngine.onRoutineTimerTick() ?: return
        dispatchDecision(decision)
    }

    fun shouldRunRoutineLoop(): Boolean {
        return _uiState.value.isBridgeEnabled && triggerEngine.hasActiveNavigation()
    }

    private fun dispatchDecision(decision: TriggerDecision) {
        enqueueWatchPush(
            reasonLabel = decision.reason.label,
            appId = decision.appId,
            text = decision.text,
            isMapsUpdate = true
        )
    }

    private fun enqueueWatchPush(
        reasonLabel: String,
        appId: Int,
        text: String,
        isMapsUpdate: Boolean
    ) {
        val encoded = PacketEncoder.encode(text, appId)
        gattClient.enqueuePush(
            GattPushRequest(
                reasonLabel = reasonLabel,
                encoded = encoded,
                isMapsUpdate = isMapsUpdate
            )
        )
    }

    @SuppressLint("MissingPermission")
    private fun handleGattStateChanged(
        state: BleConnectionState,
        detail: String,
        device: BluetoothDevice?
    ) {
        val deviceItem = device?.let { bt ->
            val name = if (PermissionHelper.hasBluetoothConnect(appContext)) {
                runCatching { bt.name }.getOrNull()?.takeIf { it.isNotBlank() }
            } else {
                null
            } ?: _uiState.value.selectedDevice?.name ?: bt.address
            BleDeviceItem(
                name = name,
                address = bt.address,
                isBonded = true,
                isGattConnected = state == BleConnectionState.CONNECTED,
                isSaved = savedConfig.savedMac?.equals(bt.address, ignoreCase = true) == true
            )
        }

        _uiState.update { current ->
            current.copy(
                connectionState = state,
                connectionDetail = detail,
                connectedDevice = if (state == BleConnectionState.CONNECTED) deviceItem else null,
                errorBanner = if (state == BleConnectionState.ERROR) detail else current.errorBanner
            )
        }
        BleBridgeService.updateNotificationIfRunning(appContext, state, deviceItem?.name)
    }

    private fun handleGattReadyForSync() {
        if (!_uiState.value.isBridgeEnabled) return
        val decision = triggerEngine.onBleReconnected() ?: return
        dispatchDecision(decision)
    }

    private fun recordPushOutcome(outcome: GattPushOutcome) {
        val appIdHex = "0x%02X".format(outcome.request.encoded.appId and 0xFF)
        val entry = BridgeLogEntry(
            id = logSeq.incrementAndGet(),
            timestampText = timeFormat.format(Date()),
            reason = outcome.request.reasonLabel,
            appIdHex = appIdHex,
            payloadText = outcome.request.encoded.text,
            result = outcome.detail,
            isError = !outcome.success
        )
        _uiState.update { current ->
            current.copy(logs = (listOf(entry) + current.logs).take(MAX_LOG_ENTRIES))
        }
    }

    private fun appendSystemLog(reason: String, text: String, isError: Boolean) {
        val entry = BridgeLogEntry(
            id = logSeq.incrementAndGet(),
            timestampText = timeFormat.format(Date()),
            reason = reason,
            appIdHex = "--",
            payloadText = text,
            result = if (isError) "error" else "ok",
            isError = isError
        )
        _uiState.update { current ->
            current.copy(logs = (listOf(entry) + current.logs).take(MAX_LOG_ENTRIES))
        }
    }

    private fun mergeDevices(
        existing: List<BleDeviceItem>,
        incoming: List<BleDeviceItem>
    ): List<BleDeviceItem> {
        val map = LinkedHashMap<String, BleDeviceItem>()
        existing.forEach { map[it.address] = it }
        incoming.forEach { item ->
            val prev = map[item.address]
            map[item.address] = if (prev == null) {
                item
            } else {
                item.copy(
                    name = if (item.name != item.address) item.name else prev.name,
                    isBonded = item.isBonded || prev.isBonded,
                    isGattConnected = item.isGattConnected,
                    isSaved = savedConfig.savedMac?.equals(item.address, ignoreCase = true) == true
                )
            }
        }
        return BleDeviceDiscovery.sortDevices(map.values.toList())
    }

    companion object {
        private const val MAX_LOG_ENTRIES = 100
    }
}
