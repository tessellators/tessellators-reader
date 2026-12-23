# Tessellators Reader

A minimalist, offline Android PDF reader. Kotlin, Jetpack Compose, Material 3, `androidx.pdf`.

Status: beta. `DECISIONS.md` has the reasoning behind choices.

## What it does

- Opens PDFs from the file picker, "Open with" and the share sheet, and reopens the last one at the exact spot. Attachments from mail and chat get a private copy (500 MB cap, least recently opened removed first).
- Tap for controls: page slider, go to page, contents, page overview, search, share the PDF or a page as an image, save a copy, print.
- Fit the text to the screen width, which moves wide margins out of the way.
- Pin PDFs to the top of Recents.
- Page modes, one tap each: Original, Paper, Dark and Calm (pure black for OLED), remembered per PDF. Photos keep their colours.
- Swipe on the left edge to dim, also below the system minimum.
- Password-protected PDFs. The password is never saved.
- Settings: theme, default page mode, keep awake, volume keys, two pages in landscape, rotation lock, update check, clear history.

## Install on a phone

1. Open the latest release on GitHub: Releases page of this repository.
2. Download `tessellators-reader-<version>.apk` on the phone.
3. Open it and allow "Install unknown apps" for your browser or Files app when Android asks.
4. To make it your default PDF app: Settings, "Make this your PDF app", choose Tessellators Reader, then "Always". Some apps, such as Drive, still use their own viewer.

## Build

Requirements: JDK 21, Android SDK with platform 37.2 (Android Studio installs both).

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
2. Set `reader.version` in `gradle.properties`, e.g. `0.4.1-beta`.
3. Commit, then tag and push: `git tag v0.4.1-beta && git push origin v0.4.1-beta`. Without a PC: create a release with that new tag on GitHub's "New release" page; the workflow adds the APK to it.
4. The workflow tests, builds a signed R8 APK, and publishes `tessellators-reader-<version>.apk`. Versions ending in `-beta` are marked pre-release.

Local signed release builds read the same four values (with `READER_KEYSTORE_FILE` as a path) from environment variables or `local.properties`. Never commit them.

## Privacy

No analytics, accounts, ads or storage permissions. The only network use is an optional check for new versions: off until you turn it on, at most once a day, one anonymous request to `api.github.com`. PDFs are decoded in isolated processes without permissions.

## Credits

Inter typeface by The Inter Project Authors, SIL Open Font License 1.1 (`licenses/Inter-OFL-1.1.txt`).
