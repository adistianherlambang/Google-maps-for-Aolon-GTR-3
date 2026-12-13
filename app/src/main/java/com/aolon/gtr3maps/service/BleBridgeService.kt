package com.aolon.gtr3maps.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.aolon.gtr3maps.AolonMapsApp
import com.aolon.gtr3maps.MainActivity
import com.aolon.gtr3maps.R
import com.aolon.gtr3maps.ble.PermissionHelper
import com.aolon.gtr3maps.data.BleConnectionState
import com.aolon.gtr3maps.data.BridgeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class BleBridgeService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var timerJob: Job? = null

    private val repository: BridgeRepository
        get() = (application as AolonMapsApp).repository

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        ensureNotificationChannel(this)
        startForegroundCompat(
            buildNotification(
                this,
                repository.uiState.value.connectionState,
                repository.uiState.value.connectedDevice?.name
            )
        )
        startRoutineTimerLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!PermissionHelper.hasBluetoothConnect(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val state = repository.uiState.value
        startForegroundCompat(
            buildNotification(this, state.connectionState, state.connectedDevice?.name)
        )

        when (intent?.action) {
            ACTION_CONNECT -> {
                val address = intent.getStringExtra(EXTRA_DEVICE_ADDRESS)
                if (!address.isNullOrBlank()) {
                    repository.connectAddressInternal(address)
                }
            }
            ACTION_ENSURE_BRIDGE -> {
                val selected = state.selectedDevice?.address
                if (state.connectionState == BleConnectionState.DISCONNECTED && selected != null) {
                    repository.connectAddressInternal(selected)
                }
            }
            ACTION_STOP -> {
                repository.gattClient.disconnect()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        timerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startRoutineTimerLoop() {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (isActive) {
                delay(ROUTINE_CHECK_POLL_MS)
                if (repository.shouldRunRoutineLoop()) {
                    repository.checkRoutineTimerTick()
                }
            }
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val CHANNEL_ID = "gtr3_bridge_channel"
        private const val NOTIFICATION_ID = 3301
        private const val ROUTINE_CHECK_POLL_MS = 5_000L

        private const val ACTION_CONNECT = "com.aolon.gtr3maps.action.CONNECT"
        private const val ACTION_ENSURE_BRIDGE = "com.aolon.gtr3maps.action.ENSURE_BRIDGE"
        private const val ACTION_STOP = "com.aolon.gtr3maps.action.STOP"
        private const val EXTRA_DEVICE_ADDRESS = "extra_device_address"

        @Volatile
        private var isRunning: Boolean = false

        fun startForConnect(context: Context, address: String) {
            if (!PermissionHelper.hasBluetoothConnect(context)) return
            val intent = Intent(context, BleBridgeService::class.java).apply {
                action = ACTION_CONNECT
                putExtra(EXTRA_DEVICE_ADDRESS, address)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startBridge(context: Context) {
            if (!PermissionHelper.hasBluetoothConnect(context)) return
            val intent = Intent(context, BleBridgeService::class.java).apply {
                action = ACTION_ENSURE_BRIDGE
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            if (!isRunning) return
            val intent = Intent(context, BleBridgeService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }

        fun updateNotificationIfRunning(
            context: Context,
            state: BleConnectionState,
            deviceName: String?
        ) {
            if (!isRunning) return
            ensureNotificationChannel(context)
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.notify(NOTIFICATION_ID, buildNotification(context, state, deviceName))
        }

        private fun ensureNotificationChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Aolon GTR3 Bridge",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Maintains BLE link to Aolon GTR3 for Maps alerts"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }

        private fun buildNotification(
            context: Context,
            state: BleConnectionState,
            deviceName: String?
        ): Notification {
            val statusLabel = when (state) {
                BleConnectionState.CONNECTED ->
                    if (!deviceName.isNullOrBlank()) "Connected ($deviceName)" else "Connected"
                BleConnectionState.CONNECTING -> "Connecting..."
                BleConnectionState.ERROR -> "Connection error"
                BleConnectionState.DISCONNECTED -> "Disconnected"
            }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_bridge)
                .setContentTitle("Aolon GTR3 Maps Bridge: $statusLabel")
                .setOngoing(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(pendingIntent)
                .build()
        }
    }
}
