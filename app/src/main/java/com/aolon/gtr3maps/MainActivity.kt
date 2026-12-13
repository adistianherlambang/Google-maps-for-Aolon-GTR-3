package com.aolon.gtr3maps

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aolon.gtr3maps.ble.PermissionHelper
import com.aolon.gtr3maps.ui.MainScreen
import com.aolon.gtr3maps.ui.MainViewModel
import com.aolon.gtr3maps.ui.theme.Gtr3BridgeTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            Gtr3BridgeTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()

                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    viewModel.refresh()
                }

                val connectPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) {
                    viewModel.refresh()
                }

                val postNotificationsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) {
                    viewModel.refresh()
                }

                val scanPermissionsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { grants ->
                    viewModel.refresh()
                    if (grants.values.all { it }) {
                        viewModel.toggleScan()
                    }
                }

                MainScreen(
                    state = state,
                    showPostNotificationsRow = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                    onSelectDevice = viewModel::selectDevice,
                    onConnectClick = {
                        if (!PermissionHelper.hasBluetoothConnect(this) &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        ) {
                            connectPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        } else {
                            viewModel.connectSelected()
                        }
                    },
                    onDisconnectClick = viewModel::disconnect,
                    onScanClick = {
                        if (PermissionHelper.hasBluetoothScan(this) &&
                            PermissionHelper.hasLegacyScanLocation(this)
                        ) {
                            viewModel.toggleScan()
                        } else {
                            scanPermissionsLauncher.launch(PermissionHelper.requiredScanPermissions())
                        }
                    },
                    onRequestNotificationAccess = {
                        startActivity(PermissionHelper.notificationListenerSettingsIntent())
                    },
                    onRequestBluetoothConnect = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            connectPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        }
                    },
                    onRequestPostNotifications = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onBridgeToggle = viewModel::setBridgeEnabled,
                    onTestVibrate = viewModel::sendTestVibrate,
                    onTestSilent = viewModel::sendTestSilent,
                    onClearLogs = viewModel::clearLogs,
                    onDismissError = viewModel::dismissError
                )
            }
        }
    }
}
