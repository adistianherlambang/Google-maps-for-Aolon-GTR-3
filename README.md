# Aolon GTR3 Maps Bridge

Android app (Kotlin + Jetpack Compose, Material 3) that forwards real-time **Google Maps** turn-by-turn navigation notifications from an Android phone to an **Aolon GTR 3** smartwatch (`AB503AV001161`) over Bluetooth Low Energy (BLE).

## Features

- **Direct Paired/Connected BLE Link**: Lists bonded and GATT-connected devices (prioritizing `Aolon GTR3` or saved MAC in DataStore) and connects directly via `connectGatt(..., autoConnect = true, ..., TRANSPORT_LE)`, with a manual `Scan` fallback.
- **Sequential `0xC5` Write Queue**: Encodes text in `UTF-16BE` (max 80 characters, `16` + `18` byte even chunks so 2-byte characters never split across packets) and waits for `onCharacteristicWrite()` + `0x33f2` ACK (`c5fd...`).
- **Bilingual Google Maps Parser (ID & EN)**: Parses `EXTRA_TITLE` and `EXTRA_TEXT` into watch-supported Unicode arrows (`↑`, `→`, `←`, `↺`, `✓`) and ignores ticking ETA updates in `EXTRA_SUB_TEXT`.
- **Hybrid Alert Trigger Engine**:
  - **`0x04` (Vibrate + Pop-up)**: Fires on maneuver/street changes and monotonic distance crossings (`<= 200m` and `<= 50m`) with 2-second duplicate debounce.
  - **`0xA6` (Silent Update)**: Fires every 120 seconds on long straight segments without waking the screen or vibrating, stopping automatically upon arrival (`✓`) or notification dismissal.
- **Foreground Service & Minimalist UI**: Runs `BleBridgeService` (`connectedDevice`), collapses permissions once granted, provides `Test Vibrate` / `Test Silent` controls, and shows a live packet log.

## Verified BLE GATT Protocol (`AB503AV001161`)

- **Service UUID**: `000055ff-0000-1000-8000-00805f9b34fb`
- **Write Characteristic (`WRITE_TYPE_DEFAULT`)**: `000033f1-0000-1000-8000-00805f9b34fb`
- **Notify Characteristic (CCCD `00002902-...`)**: `000033f2-0000-1000-8000-00805f9b34fb`
- **Framing (`0xC5`)**:
  - Packet 0: `[0xC5, 0x00, appId, totalLen]` + first up to 16 bytes (`UTF-16BE`)
  - Continuation (`seq = 1..n`): `[0xC5, seq]` + up to 18 bytes (`UTF-16BE`)
  - Commit: `[0xC5, 0xFD]`

## Setup & Usage

1. Pair the **Aolon GTR 3** in Android Bluetooth settings (or use **Scan** in the app).
2. Grant **Notification Access**, **Bluetooth Connect**, and **Notifications** (Android 13+).
3. Select the watch, tap **Connect**, and enable the **Bridge** switch.
4. Start navigation in **Google Maps**.

> If GATT service discovery fails or connection drops, close or disable background auto-connect in the official companion app (`com.yc.aolon`) while navigating.

## Build & Test

- **Min SDK**: 26 (Android 8.0)
- **Target / Compile SDK**: 35 (Android 15)

Run unit tests and build the debug APK:

```bash
./gradlew testDebugUnitTest assembleDebug
```

Install onto a connected device via ADB:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Project Structure

```text
app/src/main/java/com/aolon/gtr3maps/
├── MainActivity.kt
├── AolonMapsApp.kt
├── protocol/Gtr3Protocol.kt
├── ble/
│   ├── BleDeviceDiscovery.kt
│   ├── Gtr3GattClient.kt
│   └── PermissionHelper.kt
├── maps/
│   ├── MapsNavigationParser.kt
│   └── BridgeTriggerEngine.kt
├── data/
│   ├── BridgeModels.kt
│   ├── BridgePreferences.kt
│   └── BridgeRepository.kt
├── service/
│   ├── BleBridgeService.kt
│   └── MapsNotificationListenerService.kt
└── ui/
    ├── MainScreen.kt
    ├── MainViewModel.kt
    └── theme/Theme.kt
```
