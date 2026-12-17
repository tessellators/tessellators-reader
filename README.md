# Tessellators Reader

A minimalist, offline Android PDF reader. Kotlin, Jetpack Compose, Material 3, `androidx.pdf`.

Status: beta. See `DECISIONS.md` for the reasoning behind choices.

## Install on a phone

1. Open the latest release on GitHub: Releases page of this repository.
2. Download `tessellators-reader-<version>.apk` on the phone.
3. Open it and allow "Install unknown apps" for your browser or Files app when Android asks.
4. To make Tessellators Reader your default PDF app: open any PDF, choose Tessellators Reader, then "Always".

## Build

Requirements: JDK 21, Android SDK with platform 37 (Android Studio installs both).

```
./gradlew assembleDebug
```

The APK is at `app/build/outputs/apk/debug/app-debug.apk`. Install with:

```
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Tests and lint:

```
./gradlew testDebugUnitTest lintDebug
./gradlew connectedDebugAndroidTest   # needs a device or emulator
```

## Release

Releases are built by GitHub Actions when a `v*` tag is pushed.

1. One-time: run `scripts/setup-signing.ps1` on your PC. It creates the keystore in `signing/` (git-ignored) and sets the repository secrets `READER_KEYSTORE_BASE64`, `READER_KEYSTORE_PASSWORD`, `READER_KEY_ALIAS`, `READER_KEY_PASSWORD`. Back up `signing/`.
2. Set `reader.version` in `gradle.properties`, e.g. `0.2.0-beta`.
3. Commit, then tag and push: `git tag v0.2.0-beta && git push origin v0.2.0-beta`.
4. The workflow tests, builds a signed R8 APK, and publishes `tessellators-reader-<version>.apk`. Versions ending in `-beta` are marked pre-release.

Local signed release builds read the same four values (with `READER_KEYSTORE_FILE` as a path) from environment variables or `local.properties`. Never commit them.

## Privacy

No internet access, no analytics, no accounts, no storage permissions. Files are opened through the system picker or "Open with".
