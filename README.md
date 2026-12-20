# My Movies — a Fire TV client for Xtream Codes accounts

Signs in to an Xtream Codes account, lists movie categories and posters, shows
movie details, and plays movies. Built for Fire OS 6 and newer (Android-based
Fire TV devices), driven entirely by the remote.

## Build

```bash
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
`local.properties` must point `sdk.dir` at an Android SDK with platform 35.

## Install on a Firestick

1. On the Firestick: Settings → My Fire TV → Developer Options → turn on ADB Debugging.
   (If Developer Options is hidden: Settings → My Fire TV → About, click the device name 7 times.)
2. Find its IP address: Settings → My Fire TV → About → Network.
3. From a computer on the same Wi-Fi with Android platform-tools installed:

```bash
adb connect FIRESTICK_IP:5555
```

```bash
adb install -r my-movies-debug.apk
```

The app appears under Your Apps & Channels as "My Movies".

## Tests

```bash
./gradlew testDebugUnitTest
```

`XtreamTest` covers URL building and JSON parsing. `AppFlowTest` runs the real
screens against a fake server, driving them with remote key presses, and saves
screenshots to `app/build/screens/`. Video playback is not covered by tests.
