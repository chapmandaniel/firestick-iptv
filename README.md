# MooseFlix — a Fire TV client for Xtream Codes accounts

A movie browser for Xtream Codes accounts, built for Fire OS 6 and newer
(Android-based Fire TV devices) and driven entirely by the remote.

- Home screen with Continue Watching, Favourites and Recently Added rows
- Search across the whole catalogue
- Favourites, watched marks and resume
- Playlists: hand-picked sets of movies, kept as files in `config/lists/`
- Several provider accounts with a switcher
- Categories you can hide, rename, merge, pin and sort


Movies and TV shows: shows have their own side of the app, with seasons, episodes, a bookmark per show and automatic next episode.

## Settings live in this repository

The app reads [`config/app.json`](config/app.json) from the `main` branch at
every launch, so changing categories, rows, colours or playlists is a commit
here, not a reinstall. See [docs/CONFIG.md](docs/CONFIG.md) for every setting.
Passwords are never in the file; they are typed once on the device.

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

The app appears under Your Apps & Channels as "MooseFlix".

## Tests

```bash
./gradlew testDebugUnitTest
```

`XtreamTest` and `ConfigTest` cover URL building, parsing, category rules and
title clean-up. `AppFlowTest` runs the real screens against a fake server,
driving them with remote key presses, and saves screenshots to
`app/build/screens/`. Video playback is not covered by tests.

## Changing settings from the Claude Code app

Open a Claude Code session on this repository and ask in plain words, for
example "hide the Spanish categories" or "make a Tom Hanks playlist". The
`tv-curator` agent and the `tv-config` / `tv-playlists` skills in `.claude/`
make the edit, check it with `scripts/validate-config.py` and publish it.

## Updating the app

Settings → App shows when a newer build is published and installs it with one
button. The first time, the Fire TV asks you to allow installs from this app
(Settings → My Fire TV → Developer options → Install unknown apps).

## Automatic playlists

"In Theatres" and the "New on …" playlists are refreshed daily from TMDB by a
GitHub Action; see docs/CONFIG.md. This product uses the TMDB API but is not
endorsed or certified by TMDB.
