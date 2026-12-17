# WMovies for Android TV

This optional shortcut opens [wmovies.cc](https://wmovies.cc/) in [TV Bro](https://github.com/truefedex/tv-bro). Choose **WMovies** in Your apps or the Library. The shortcut reuses the selected TV Bro tab, so save your place on that tab before opening WMovies.

Version 1.1 replaces the former 7Movies entry in place. The Android package and activity remain `dev.zane.pretttv.sevenmovies/.MainActivity` so saved pins, visibility and browser recovery continue to refer to the same app. Install prettTV 0.8.1 or later for Home and Library artwork that follows the installed shortcut name. Older launcher builds may still draw the old name.

## Install or update

Install [TV Bro](../../docs/browser-and-voice.md) first. From the `launcher` directory, use the serial of your authorized TV from `adb devices`.

```sh
adb -s TV_SERIAL_FROM_ADB_DEVICES install -r webshortcut/build/outputs/apk/release/webshortcut-release.apk
```

An in-place update needs the same signing certificate as the installed shortcut. Keep the old installation if the signatures differ. CI uses a debug key and produces a separate test artifact.

## How it works

The activity sends a fixed HTTPS URL to TV Bro, using its [same-tab option](https://github.com/truefedex/tv-bro/blob/v2.1.6/app/src/main/java/com/phlox/tvwebbrowser/activity/main/MainActivity.kt), then finishes. A missing or blocked browser produces a local error screen. The shortcut requests no permissions, runs no background services and makes no network requests itself.

TV Bro handles browsing, saved sessions and filtering. Website access and playback depend on the site and browser. This is an unofficial shortcut and does not change Android Home. Its artwork is original to the project.

## Build

Use JDK 17, Android SDK 34 and Build Tools 35.0.0 in the parent `launcher` project.

```sh
./gradlew :webshortcut:assembleRelease :webshortcut:lintRelease
```

On Windows, use `gradlew.bat`. The build reads the parent project's untracked `signing.properties` or the existing `RIVI_KEYSTORE`, `RIVI_KEYSTORE_PASSWORD` and `RIVI_KEY_ALIAS` environment variables. Without a release key it falls back to the local debug key. The destination is defined in `MainActivity.java`.

## Device check

On December 17, 2026, the TCL accepted a signed in-place update from shortcut 1.0 to 1.1 alongside prettTV 0.8.1. Both installed APK hashes matched the checked builds. Android resolved the original TV tile component and TV Bro for the new HTTPS destination. The browser stayed in the foreground and prettTV remained Home. The shortcut requested no permissions and passed release lint. Opening the tile and streaming playback were left untested to preserve the active browser session.
