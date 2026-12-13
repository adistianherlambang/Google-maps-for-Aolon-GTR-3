package com.aolon.gtr3maps.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.aolon.gtr3maps.AolonMapsApp
import com.aolon.gtr3maps.data.BleDeviceItem
import com.aolon.gtr3maps.data.BridgeUiState
import kotlinx.coroutines.flow.StateFlow

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as AolonMapsApp).repository

    val uiState: StateFlow<BridgeUiState> = repository.uiState

    fun refresh() = repository.refreshPermissionsAndDevices()

    fun selectDevice(device: BleDeviceItem) = repository.selectDevice(device)

    fun connectSelected() = repository.connectSelectedDevice()

    fun disconnect() = repository.disconnectDevice()

    fun toggleScan() = repository.startOrStopScan()

    fun setBridgeEnabled(enabled: Boolean) = repository.setBridgeEnabled(enabled)

    fun sendTestVibrate() = repository.sendTestVibrate()

    fun sendTestSilent() = repository.sendTestSilent()

    fun clearLogs() = repository.clearLogs()

    fun dismissError() = repository.dismissError()
}
