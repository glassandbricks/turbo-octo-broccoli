# Quest ADB Menu

A standalone Quest/Android app that runs its own ADB client on the headset and talks to the
headset's own `adbd` over localhost. No PC is needed once ADB-over-TCP is enabled.
It shows a menu of switches and sliders that run `setprop debug.oculus.*` commands.

## Build
1. Open this folder in Android Studio (it creates the Gradle wrapper), or run `gradle assembleDebug`.
2. Install: `adb install app/build/outputs/apk/debug/app-debug.apk`.
   Then find it under Unknown Sources in the Quest library.

## First-time connection
1. Enable Developer Mode on the headset.
2. From a PC, run `adb tcpip 5555` once. Repeat after each headset reboot.
3. Open the app, tap Connect, and accept the "Allow USB debugging" prompt. The key is saved.

## Customise
All commands live in `Mods.java`. Add a `Toggle` or `Slider`, or any shell command.

## Status
- `AdbClient.java` (protocol and RSA auth) was tested against a mock adbd (`test/`).
- The Android UI and Gradle files have NOT been compiled or run on a device.
- Only plain TCP ADB is supported, not Android 11+ "Wireless debugging" TLS pairing.
- Whether each `debug.oculus.*` property does anything depends on your Horizon OS version.
- Using view-offset tweaks in online multiplayer games can violate their terms and get accounts banned.
