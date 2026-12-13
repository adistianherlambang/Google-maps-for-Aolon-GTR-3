package com.aolon.gtr3maps.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import com.aolon.gtr3maps.data.BleConnectionState
import com.aolon.gtr3maps.protocol.AckFrame
import com.aolon.gtr3maps.protocol.AckParser
import com.aolon.gtr3maps.protocol.EncodedNotification
import com.aolon.gtr3maps.protocol.Gtr3Protocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

data class GattPushRequest(
    val reasonLabel: String,
    val encoded: EncodedNotification,
    val isMapsUpdate: Boolean
)

data class GattPushOutcome(
    val request: GattPushRequest,
    val success: Boolean,
    val detail: String
)

class Gtr3GattClient(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onConnectionStateChanged: (BleConnectionState, String, BluetoothDevice?) -> Unit,
    private val onReadyForSync: () -> Unit,
    private val onPushCompleted: (GattPushOutcome) -> Unit,
    private val onTelemetryEvent: (String, Boolean) -> Unit
) {
    private data class QueuedEntry(
        val epoch: Int,
        val request: GattPushRequest
    )

    private val queueMutex = Mutex()
    private val testQueue = ArrayDeque<QueuedEntry>()
    private var pendingMapsEntry: QueuedEntry? = null
    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)
    private val connectionEpoch = AtomicInteger(0)

    @Volatile
    private var gatt: BluetoothGatt? = null

    @Volatile
    private var targetDevice: BluetoothDevice? = null

    @Volatile
    private var writeChar: BluetoothGattCharacteristic? = null

    @Volatile
    private var notifyChar: BluetoothGattCharacteristic? = null

    @Volatile
    private var userRequestedDisconnect: Boolean = false

    @Volatile
    private var reconnectJob: Job? = null

    @Volatile
    private var activeWriteDeferred: CompletableDeferred<Int>? = null

    @Volatile
    private var activeDescriptorDeferred: CompletableDeferred<Int>? = null

    @Volatile
    private var activeCommitAckDeferred: CompletableDeferred<AckFrame>? = null

    @Volatile
    private var expectedAckAppId: Int? = null

    @Volatile
    private var expectedAckTotalLen: Int? = null

    private val writerJob: Job = scope.launch {
        drainQueueLoop()
    }

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice) {
        if (!PermissionHelper.hasBluetoothConnect(context)) {
            onConnectionStateChanged(BleConnectionState.ERROR, "Missing BLUETOOTH_CONNECT", null)
            return
        }
        reconnectJob?.cancel()
        connectionEpoch.incrementAndGet()
        userRequestedDisconnect = false
        targetDevice = device
        closeGattInternal()

        onConnectionStateChanged(BleConnectionState.CONNECTING, "Connecting...", device)
        // Spec mandates direct connectGatt with autoConnect=true and TRANSPORT_LE without prior scan.
        val created = runCatching {
            device.connectGatt(context, true, gattCallback, BluetoothDevice.TRANSPORT_LE)
        }.getOrElse { err ->
            onConnectionStateChanged(
                BleConnectionState.ERROR,
                "connectGatt failed: ${err.message ?: "error"}",
                device
            )
            null
        }
        gatt = created
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        userRequestedDisconnect = true
        reconnectJob?.cancel()
        connectionEpoch.incrementAndGet()
        targetDevice = null
        failPendingGattOperations()
        closeGattInternal()
        onConnectionStateChanged(BleConnectionState.DISCONNECTED, "Disconnected", null)
    }

    fun isConnectedAndReady(): Boolean {
        return gatt != null && writeChar != null && notifyChar != null
    }

    fun enqueuePush(request: GattPushRequest) {
        val epoch = connectionEpoch.get()
        scope.launch {
            queueMutex.withLock {
                if (epoch != connectionEpoch.get()) return@withLock
                val entry = QueuedEntry(epoch, request)
                if (request.isMapsUpdate) {
                    // Coalesce stale turn updates while preserving any in-flight multi-packet frame.
                    pendingMapsEntry = entry
                } else {
                    testQueue.addLast(entry)
                }
            }
            wakeSignal.trySend(Unit)
        }
    }

    private suspend fun drainQueueLoop() {
        for (signal in wakeSignal) {
            while (true) {
                val activeEpoch = connectionEpoch.get()
                val next = queueMutex.withLock {
                    while (testQueue.isNotEmpty() && testQueue.first().epoch != activeEpoch) {
                        testQueue.removeFirst()
                    }
                    if (pendingMapsEntry?.epoch != activeEpoch) {
                        pendingMapsEntry = null
                    }
                    if (testQueue.isNotEmpty()) {
                        testQueue.removeFirst()
                    } else {
                        val nav = pendingMapsEntry
                        pendingMapsEntry = null
                        nav
                    }
                } ?: break

                val outcome = executeSequentialPush(next.request)
                onPushCompleted(outcome)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun executeSequentialPush(request: GattPushRequest): GattPushOutcome {
        val currentGatt = gatt
        val char = writeChar
        if (currentGatt == null || char == null || !PermissionHelper.hasBluetoothConnect(context)) {
            return GattPushOutcome(request, success = false, detail = "Watch disconnected")
        }

        // Packets are max 20 bytes (4+16 and 2+18), fitting default ATT payload without MTU exchange.
        val ackDeferred = CompletableDeferred<AckFrame>()
        expectedAckAppId = request.encoded.appId and 0xFF
        expectedAckTotalLen = request.encoded.totalLen and 0xFF
        activeCommitAckDeferred = ackDeferred

        for ((index, packet) in request.encoded.packets.withIndex()) {
            val writeDeferred = CompletableDeferred<Int>()
            activeWriteDeferred = writeDeferred

            val initiated = writeCharacteristicPacket(currentGatt, char, packet)
            if (!initiated) {
                clearAckExpectation()
                activeWriteDeferred = null
                return GattPushOutcome(
                    request,
                    success = false,
                    detail = "writeCharacteristic rejected pkt $index"
                )
            }

            val writeStatus = withTimeoutOrNull(WRITE_TIMEOUT_MS) { writeDeferred.await() }
            activeWriteDeferred = null

            if (writeStatus == null) {
                clearAckExpectation()
                return GattPushOutcome(
                    request,
                    success = false,
                    detail = "BLE write timeout at pkt $index"
                )
            }
            if (writeStatus != BluetoothGatt.GATT_SUCCESS) {
                clearAckExpectation()
                return GattPushOutcome(
                    request,
                    success = false,
                    detail = "GATT write err $writeStatus at pkt $index"
                )
            }
        }

        val ack = withTimeoutOrNull(COMMIT_ACK_TIMEOUT_MS) { ackDeferred.await() }
        clearAckExpectation()

        return if (ack != null) {
            GattPushOutcome(request, success = true, detail = ack.hex)
        } else {
            GattPushOutcome(request, success = true, detail = "sent (no 0x33f2 ack)")
        }
    }

    private fun clearAckExpectation() {
        activeCommitAckDeferred = null
        expectedAckAppId = null
        expectedAckTotalLen = null
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun writeCharacteristicPacket(
        bluetoothGatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        bytes: ByteArray
    ): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                bluetoothGatt.writeCharacteristic(
                    characteristic,
                    bytes,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                ) == BluetoothStatusCodes.SUCCESS
            } else {
                characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                characteristic.value = bytes
                bluetoothGatt.writeCharacteristic(characteristic)
            }
        } catch (_: SecurityException) {
            false
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun writeDescriptorCompat(
        bluetoothGatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray
    ): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                bluetoothGatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
            } else {
                descriptor.value = value
                bluetoothGatt.writeDescriptor(descriptor)
            }
        } catch (_: SecurityException) {
            false
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(bluetoothGatt: BluetoothGatt, status: Int, newState: Int) {
            if (bluetoothGatt != gatt) return

            if (newState == BluetoothProfile.STATE_CONNECTED) {
                onConnectionStateChanged(
                    BleConnectionState.CONNECTING,
                    "Discovering 0x55FF...",
                    bluetoothGatt.device
                )
                scope.launch {
                    // Brief delay prevents GATT discovery races on some Android BLE stacks.
                    delay(200L)
                    if (gatt == bluetoothGatt && PermissionHelper.hasBluetoothConnect(context)) {
                        runCatching { bluetoothGatt.discoverServices() }
                    }
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                writeChar = null
                notifyChar = null
                failPendingGattOperations()

                if (userRequestedDisconnect) {
                    onConnectionStateChanged(BleConnectionState.DISCONNECTED, "Disconnected", null)
                    closeGattInternal()
                    return
                }

                val savedTarget = targetDevice
                if (status == GATT_ERROR_133 || status == GATT_INSUFFICIENT_RESOURCES) {
                    onConnectionStateChanged(
                        BleConnectionState.CONNECTING,
                        "BLE status $status, retrying...",
                        savedTarget
                    )
                    closeGattInternal()
                    scheduleReconnect(savedTarget)
                } else {
                    onConnectionStateChanged(
                        BleConnectionState.CONNECTING,
                        "Reconnecting (status $status)...",
                        savedTarget
                    )
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(bluetoothGatt: BluetoothGatt, status: Int) {
            if (bluetoothGatt != gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onConnectionStateChanged(
                    BleConnectionState.ERROR,
                    "Service discovery failed ($status)",
                    bluetoothGatt.device
                )
                return
            }

            val service = bluetoothGatt.getService(Gtr3Protocol.SERVICE_UUID)
            val wChar = service?.getCharacteristic(Gtr3Protocol.WRITE_CHAR_UUID)
            val nChar = service?.getCharacteristic(Gtr3Protocol.NOTIFY_CHAR_UUID)
            if (service == null || wChar == null || nChar == null) {
                onConnectionStateChanged(
                    BleConnectionState.ERROR,
                    "0x55FF/0x33F1/0x33F2 missing (check com.yc.aolon)",
                    bluetoothGatt.device
                )
                return
            }

            writeChar = wChar
            notifyChar = nChar

            scope.launch {
                val cccdEnabled = enableNotifications(bluetoothGatt, nChar)
                if (!cccdEnabled) {
                    onTelemetryEvent("CCCD 0x2902 enable timed out; writes still attempted", true)
                }
                if (gatt == bluetoothGatt) {
                    onConnectionStateChanged(
                        BleConnectionState.CONNECTED,
                        "Connected",
                        bluetoothGatt.device
                    )
                    onReadyForSync()
                }
            }
        }

        override fun onDescriptorWrite(
            bluetoothGatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (descriptor.uuid == Gtr3Protocol.CCCD_UUID) {
                activeDescriptorDeferred?.complete(status)
            }
        }

        override fun onCharacteristicWrite(
            bluetoothGatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (characteristic.uuid == Gtr3Protocol.WRITE_CHAR_UUID) {
                activeWriteDeferred?.complete(status)
            }
        }

        @Deprecated("Deprecated in API 33")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            bluetoothGatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            val value = characteristic.value ?: return
            handleNotifyBytes(characteristic.uuid, value)
        }

        override fun onCharacteristicChanged(
            bluetoothGatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleNotifyBytes(characteristic.uuid, value)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun enableNotifications(
        bluetoothGatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic
    ): Boolean {
        if (!PermissionHelper.hasBluetoothConnect(context)) return false
        runCatching { bluetoothGatt.setCharacteristicNotification(characteristic, true) }
        val cccd = characteristic.getDescriptor(Gtr3Protocol.CCCD_UUID) ?: return false

        val deferred = CompletableDeferred<Int>()
        activeDescriptorDeferred = deferred
        val ok = writeDescriptorCompat(
            bluetoothGatt,
            cccd,
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        )
        if (!ok) {
            activeDescriptorDeferred = null
            return false
        }
        val status = withTimeoutOrNull(WRITE_TIMEOUT_MS) { deferred.await() }
        activeDescriptorDeferred = null
        return status == BluetoothGatt.GATT_SUCCESS
    }

    private fun handleNotifyBytes(uuid: UUID, bytes: ByteArray) {
        if (uuid != Gtr3Protocol.NOTIFY_CHAR_UUID) return
        val ack = AckParser.parse(bytes)
        if (ack.isCommitAck) {
            val expApp = expectedAckAppId
            val expLen = expectedAckTotalLen
            val matches = (expApp == null || ack.appId == null || ack.appId == expApp) &&
                (expLen == null || ack.totalLen == null || ack.totalLen == expLen)
            if (matches) {
                activeCommitAckDeferred?.complete(ack)
            }
        }
    }

    private fun scheduleReconnect(device: BluetoothDevice?) {
        if (device == null || userRequestedDisconnect) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(2_000L)
            if (!userRequestedDisconnect && targetDevice?.address == device.address) {
                connect(device)
            }
        }
    }

    private fun failPendingGattOperations() {
        activeWriteDeferred?.complete(BluetoothGatt.GATT_FAILURE)
        activeWriteDeferred = null
        activeDescriptorDeferred?.complete(BluetoothGatt.GATT_FAILURE)
        activeDescriptorDeferred = null
        activeCommitAckDeferred?.cancel()
        clearAckExpectation()
    }

    @SuppressLint("MissingPermission")
    private fun closeGattInternal() {
        val existing = gatt
        gatt = null
        writeChar = null
        notifyChar = null
        if (existing != null && PermissionHelper.hasBluetoothConnect(context)) {
            runCatching { existing.disconnect() }
            runCatching { existing.close() }
        }
    }

    fun release() {
        disconnect()
        writerJob.cancel()
    }

    companion object {
        private const val WRITE_TIMEOUT_MS = 3_000L
        private const val COMMIT_ACK_TIMEOUT_MS = 1_500L
        private const val GATT_ERROR_133 = 133
        private const val GATT_INSUFFICIENT_RESOURCES = 257
    }
}
