# Scooter Diagnostic

A clean-room Android BLE discovery and GATT metadata inspection app. It does not include code copied from the supplied APKs.

## Build

Requirements: JDK 17+, Android SDK Platform 35, Android Build Tools 36.1.0, and Gradle 8.13.

From this directory:

```powershell
.\gradlew.bat assembleDebug
```

If `gradle/wrapper/gradle-wrapper.jar` is missing, regenerate the wrapper once with a local Gradle 8.13 installation:

```powershell
gradle wrapper --gradle-version 8.13
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Visible screens

- **Devices** — scans for 12 seconds and lists advertised device name, address, RSSI, advertised service UUIDs, and cautious protocol hints. Tapping **Connect / inspect GATT** opens the inspector for that device. Tapping Scan again starts another scan.
- **GATT inspector** — connects to the selected device, discovers GATT services, and lists service UUIDs, characteristic UUIDs, and characteristic properties. It can disconnect explicitly and closes the GATT client when the activity is destroyed.
- **Protocols** — explains why identical BLE UUIDs do not imply compatible packet formats and summarizes the protocol-family hints.
- **About** — explains the current scope and privacy behavior.

## Safety and scope

The app scans BLE advertisements and establishes a GATT connection only after the user selects a device. It does not pair, authenticate, read/write characteristic values, contact a cloud service, send vehicle commands, or control a vehicle. Scan results and GATT metadata are memory-only. The app requests no network permission.

The protocol labels are discovery hints, not proof of device identity or protocol compatibility. In particular, the Nordic UART service is used by multiple incompatible protocols. The GATT inspector does not implement any scooter command protocol.

The supplied APKs were examined only through static package/permission metadata; they were not installed or executed. No proprietary APK code was copied into this project.
