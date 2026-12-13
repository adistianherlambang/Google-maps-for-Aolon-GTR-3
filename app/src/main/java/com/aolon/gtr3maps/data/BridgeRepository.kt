package com.aolon.gtr3maps.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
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
import kotlinx.coroutines.SupervisorJob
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
    private var activeNavSnapshotProvider: (() -> ParsedNavigation?)? = null

    val gattClient: Gtr3GattClient = Gtr3GattClient(
        context = appContext,
        scope = scope,
        onConnectionStateChanged = { state, _, device ->
            handleGattStateChanged(state, device)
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
            refreshWatchConnectionStatus()

            if (initial.bridgeEnabled && PermissionHelper.hasBluetoothConnect(appContext)) {
                BleBridgeService.startBridge(appContext)
            }
        }
    }

    fun registerActiveNavProvider(provider: (() -> ParsedNavigation?)?) {
        activeNavSnapshotProvider = provider
    }

    fun refreshWatchConnectionStatus() {
        val perms = PermissionHelper.checkStatus(appContext)
        val discovered = discovery.loadPairedAndConnectedDevices(savedConfig.savedMac)
        val watch = discovered.firstOrNull { it.isSaved || it.isPreferredWatch }
        val isConnected = gattClient.isConnectedAndReady() || (watch?.isGattConnected == true)

        if (watch != null && watch.address != savedConfig.savedMac) {
            savedConfig = savedConfig.copy(savedMac = watch.address, savedName = watch.name)
            scope.launch { preferences.saveDevice(watch.address, watch.name) }
        }

        // Silently bind GATT in the background if a paired GTR 3 exists and Bluetooth is on.
        if (watch != null &&
            perms.bluetoothConnectGranted &&
            discovery.isBluetoothEnabled() &&
            !gattClient.isConnectedAndReady()
        ) {
            discovery.findBluetoothDevice(watch.address)?.let { bt ->
                gattClient.connect(bt)
            }
        }

        _uiState.update { current ->
            val resolvedState = if (isConnected) {
                BleConnectionState.CONNECTED
            } else {
                BleConnectionState.DISCONNECTED
            }
            val updatedBanner = if (perms.coreBridgeReady && current.errorBanner?.contains("permission", true) == true) {
                null
            } else {
                current.errorBanner
            }
            current.copy(
                permissions = perms,
                devices = if (watch != null) listOf(watch) else emptyList(),
                selectedDevice = watch,
                connectedDevice = if (isConnected) watch else null,
                connectionState = resolvedState,
                connectionDetail = if (isConnected) "Connected" else "Not connected",
                errorBanner = updatedBanner
            )
        }
    }

    fun connectAddressInternal(address: String) {
        val btDevice = discovery.findBluetoothDevice(address) ?: return
        if (!gattClient.isConnectedAndReady()) {
            gattClient.connect(btDevice)
        }
    }

    fun setBridgeEnabled(enabled: Boolean) {
        refreshWatchConnectionStatus()
        val state = _uiState.value
        if (enabled && !state.permissions.bluetoothConnectGranted) {
            _uiState.update { it.copy(errorBanner = "Bluetooth Connect permission required") }
            return
        }
        if (enabled && !state.permissions.notificationListenerGranted) {
            _uiState.update { it.copy(errorBanner = "Notification Access required for Maps") }
            return
        }

        savedConfig = savedConfig.copy(bridgeEnabled = enabled)
        _uiState.update { it.copy(isBridgeEnabled = enabled, errorBanner = null) }
        scope.launch {
            preferences.setBridgeEnabled(enabled)
        }

        if (enabled) {
            val macToConnect = state.selectedDevice?.address ?: savedConfig.savedMac
            if (macToConnect != null && discovery.isBluetoothEnabled()) {
                BleBridgeService.startForConnect(appContext, macToConnect)
            } else {
                BleBridgeService.startBridge(appContext)
            }

            val currentNav = activeNavSnapshotProvider?.invoke()
            if (currentNav != null) {
                onMapsNavigationUpdate(currentNav)
            }
        } else {
            triggerEngine.onNavigationRemoved()
            _uiState.update { it.copy(activeNavPreview = null) }
            BleBridgeService.stop(appContext)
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
        device: BluetoothDevice?
    ) {
        val discovered = discovery.loadPairedAndConnectedDevices(savedConfig.savedMac)
        val systemConnected = discovered.any { (it.isSaved || it.isPreferredWatch) && it.isGattConnected }
        val isConnected = state == BleConnectionState.CONNECTED || systemConnected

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
                isGattConnected = isConnected,
                isSaved = savedConfig.savedMac?.equals(bt.address, ignoreCase = true) == true
            )
        }

        val resolvedState = if (isConnected) BleConnectionState.CONNECTED else BleConnectionState.DISCONNECTED
        _uiState.update { current ->
            current.copy(
                connectionState = resolvedState,
                connectionDetail = if (isConnected) "Connected" else "Not connected",
                connectedDevice = if (isConnected) (deviceItem ?: current.selectedDevice) else null,
                selectedDevice = deviceItem ?: current.selectedDevice
            )
        }
        BleBridgeService.updateNotificationIfRunning(appContext, resolvedState, deviceItem?.name)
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

    companion object {
        private const val MAX_LOG_ENTRIES = 100
    }
}
