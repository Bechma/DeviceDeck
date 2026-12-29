# DeviceDeck

A modern Kotlin-only Android app (`minSdk = 36`, `compileSdk = 37.2`, AGP `9.5.3` built-in Kotlin, Kotlin `2.5.0`, Gradle `9.9.4`) for managing local network devices and sending requests to them—starting with **Wake-on-LAN**—complete with a **1×1 Jetpack Glance home screen widget button** and **Android AppFunctions (on-device MCP)** integration for Google Gemini and Android AI agents.

## Features

- **Extensible Device & Request Model**: Devices hold a polymorphic `List<DeviceRequest>` (`sealed interface DeviceRequest` + `DeviceRequestDispatcher`), starting with `WakeOnLanRequest` (102-byte UDP magic packet over `DatagramSocket`). Adding HTTP/SSH/MQTT request types only requires a new `DeviceRequest` subtype and `DeviceRequestHandler`.
- **1×1 Home Screen Widget Button (Jetpack Glance)**: Configurable & reconfigurable 1×1 button (`WakeButtonWidget`) backed by a `shortService` foreground service (`WakeWidgetService`) so Android 15–17 background network firewall chains don't block WoL packets. Shows inline `"Sent!"` / `"Failed"` confirmation and supports both the launcher widget picker and one-tap pinning from inside the app.
- **On-Device MCP / AI Agent Integration (Android AppFunctions `1.0.0`)**: Exposes `listDevices`, `wakeDevice`, `sendWakeOnLanPacket`, and `addWakeOnLanDevice` via `@AppFunctionServiceEntryPoint` + `@AppFunctionDeclaration(isDescribedByKDoc = true)` so Google Gemini and authorized Android AI agents can discover and invoke Wake-on-LAN actions directly on-device.

## Build & Test

```bash
# Unit tests + debug APK
./gradlew assembleDebug testDebugUnitTest

# Release build (starts at version 0.0.0; set ANDROID_KEYSTORE_* env vars to sign)
./gradlew assembleRelease

# Functional / instrumented tests on an Android 17 emulator (auto-grants ACCESS_LOCAL_NETWORK)
./gradlew connectedDebugAndroidTest
```

### Local Wake-on-LAN Test Receiver

To verify real 102-byte UDP Wake-on-LAN magic packets sent from the app on an Android Emulator (using host `10.0.2.2`) or a physical device on your LAN:

```bash
python3 tools/wol_test_receiver.py --port 9999
```

## Automated Releases & F-Droid Store

GitHub Actions workflow [`.github/workflows/release.yml`](.github/workflows/release.yml) builds and signs release APKs (starting at `0.0.0`, tagged `v<version>-b<run_number>` or on `v*` tags), uploads them to GitHub Releases, and dispatches an `apk-released` event to [`Bechma/fdroid-store`](https://github.com/Bechma/fdroid-store).

Required repository secrets for signed CI releases:
- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`
- `FDROID_DISPATCH_TOKEN` *(optional — for immediate F-Droid rebuilds instead of hourly sync)*
