package com.aolon.gtr3maps.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import com.aolon.gtr3maps.data.BleDeviceItem

class BleDeviceDiscovery(private val context: Context) {

    private val bluetoothManager: BluetoothManager?
        get() = context.getSystemService(BluetoothManager::class.java)

    val adapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    fun isBluetoothEnabled(): Boolean = adapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun loadPairedAndConnectedDevices(savedMac: String?): List<BleDeviceItem> {
        if (!PermissionHelper.hasBluetoothConnect(context)) return emptyList()
        val manager = bluetoothManager ?: return emptyList()
        val btAdapter = manager.adapter ?: return emptyList()

        val gattConnectedMacs = runCatching {
            (manager.getConnectedDevices(BluetoothProfile.GATT) +
                manager.getConnectedDevices(BluetoothProfile.GATT_SERVER))
                .map { it.address }
                .toSet()
        }.getOrDefault(emptySet())

        val byMac = LinkedHashMap<String, BleDeviceItem>()

        runCatching {
            btAdapter.bondedDevices.orEmpty().forEach { device ->
                val item = device.toDeviceItem(
                    isBonded = true,
                    isGattConnected = gattConnectedMacs.contains(device.address),
                    savedMac = savedMac
                )
                byMac[item.address] = item
            }
        }

        runCatching {
            manager.getConnectedDevices(BluetoothProfile.GATT).forEach { device ->
                val existing = byMac[device.address]
                if (existing != null) {
                    byMac[device.address] = existing.copy(isGattConnected = true)
                } else {
                    val item = device.toDeviceItem(
                        isBonded = device.bondState == BluetoothDevice.BOND_BONDED,
                        isGattConnected = true,
                        savedMac = savedMac
                    )
                    byMac[item.address] = item
                }
            }
        }

        return sortDevices(byMac.values.toList())
    }

    @SuppressLint("MissingPermission")
    fun findBluetoothDevice(address: String): BluetoothDevice? {
        if (!PermissionHelper.hasBluetoothConnect(context)) return null
        val btAdapter = adapter ?: return null
        return runCatching { btAdapter.getRemoteDevice(address) }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    fun startLeScan(
        savedMac: String?,
        onDeviceFound: (BleDeviceItem) -> Unit,
        onScanError: (String) -> Unit
    ): ScanCallback? {
        if (!PermissionHelper.hasBluetoothScan(context) || !PermissionHelper.hasLegacyScanLocation(context)) {
            onScanError("Scan permission missing")
            return null
        }
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null || !isBluetoothEnabled()) {
            onScanError("Bluetooth is off")
            return null
        }

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device ?: return
                val rawName = runCatching { device.name }.getOrNull()
                    ?: result.scanRecord?.deviceName
                    ?: return
                val item = BleDeviceItem(
                    name = rawName,
                    address = device.address,
                    isBonded = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false),
                    isGattConnected = false,
                    isSaved = savedMac != null && device.address.equals(savedMac, ignoreCase = true)
                )
                onDeviceFound(item)
            }

            override fun onScanFailed(errorCode: Int) {
                onScanError("BLE scan failed (code $errorCode)")
            }
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        return try {
            scanner.startScan(null, settings, callback)
            callback
        } catch (se: SecurityException) {
            onScanError("Scan permission denied")
            null
        }
    }

    @SuppressLint("MissingPermission")
    fun stopLeScan(callback: ScanCallback?) {
        if (callback == null) return
        if (!PermissionHelper.hasBluetoothScan(context)) return
        runCatching {
            adapter?.bluetoothLeScanner?.stopScan(callback)
        }
    }

    @SuppressLint("MissingPermission")
    private fun BluetoothDevice.toDeviceItem(
        isBonded: Boolean,
        isGattConnected: Boolean,
        savedMac: String?
    ): BleDeviceItem {
        val deviceName = runCatching { name }.getOrNull()?.takeIf { it.isNotBlank() } ?: address
        return BleDeviceItem(
            name = deviceName,
            address = address,
            isBonded = isBonded,
            isGattConnected = isGattConnected,
            isSaved = savedMac != null && address.equals(savedMac, ignoreCase = true)
        )
    }

    companion object {
        fun sortDevices(items: List<BleDeviceItem>): List<BleDeviceItem> {
            return items.sortedWith(
                compareByDescending<BleDeviceItem> { it.isSaved }
                    .thenByDescending { it.name.contains("Aolon GTR3", ignoreCase = true) }
                    .thenByDescending { it.isPreferredWatch }
                    .thenByDescending { it.isGattConnected }
                    .thenByDescending { it.isBonded }
                    .thenBy { it.name.lowercase() }
            )
        }
    }
}
