# DeviceDeck

A modern Kotlin-only Android app (`minSdk = 36`, `compileSdk = 37.2`, AGP `9.5.3` built-in Kotlin, Kotlin `2.5.0`) for managing local network devices and sending requests to them—starting with **Wake-on-LAN**—complete with a **1×1 Jetpack Glance home screen widget button** and **Android AppFunctions (on-device MCP)** integration for Google Gemini and Android AI agents.

## Features

- **Extensible Device & Request Model**: Devices hold a polymorphic `List<DeviceRequest>` (`sealed interface DeviceRequest` + `DeviceRequestDispatcher`), starting with `WakeOnLanRequest` (102-byte UDP magic packet over `DatagramSocket`). Adding HTTP/SSH/MQTT request types only requires a new `DeviceRequest` subtype and `DeviceRequestHandler`.
- **1×1 Home Screen Widget Button (Jetpack Glance)**: Configurable & reconfigurable 1×1 button (`WakeButtonWidget`) that sends the bound device's Wake-on-LAN request on tap and shows inline `"Sent!"` / `"Failed"` confirmation. Supports both the launcher widget picker and one-tap pinning from inside the app.
- **On-Device MCP / AI Agent Integration (Android AppFunctions `1.0.0`)**: Exposes `listDevices`, `wakeDevice`, `sendWakeOnLanPacket`, and `addWakeOnLanDevice` via `@AppFunctionServiceEntryPoint` + `@AppFunctionDeclaration(isDescribedByKDoc = true)` so Google Gemini and authorized Android AI agents can discover and invoke Wake-on-LAN actions directly on-device.

## Build & Test

```bash
./gradlew assembleDebug testDebugUnitTest
```
