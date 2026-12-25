# Tessellators Reader

Minimal Android PDF reader. Kotlin, Compose, Material 3, `androidx.pdf`. One module, no DI, no navigation library.

## Commands

- Fast check: `./gradlew testDebugUnitTest lintDebug`
- Everything CI builds: `./gradlew assembleDebug testDebugUnitTest lintDebug assembleRelease`
- Emulator tests: `./gradlew connectedDebugAndroidTest` (slow emulator: `-Pandroid.testInstrumentationRunnerArguments.wait=300000`)
- Needs JDK 21, Android platform 37.2 and access to `dl.google.com`.

## Release

1. Raise `reader.version` in `gradle.properties` and complete `CHANGELOG.md`. Versions end in `-beta`; fixes bump PATCH.
2. Merge and wait until CI on `main` is green, then push the tag `v<version>`. The release workflow tests, builds, signs and makes a **draft** release with the APK and `SHA256SUMS.txt`.
3. Check the draft: file names, checksums, the version inside the APK and the signing certificate. Then publish it.
4. A release can also be started on GitHub's "New release" page with a new tag; the workflow adds the files to it.
5. Never replace a file in a published release. Fix mistakes with a new version.

The signing key exists once and never enters the repository. `scripts/setup-signing.ps1` made it and stored it as the secrets `READER_KEYSTORE_BASE64`, `READER_KEYSTORE_PASSWORD`, `READER_KEY_ALIAS` and `READER_KEY_PASSWORD`. A local signed build reads the same values, with `READER_KEYSTORE_FILE` as a path, from environment variables or `local.properties`.

## Map (`app/src/main/java/com/tessellators/reader`)

- `MainActivity`, `MainViewModel`: intents, which screen is open. `ReaderApp`: shared objects.
- `ui/reader/ReaderPdfView`: library view plus positions, page turns, taps, dimming swipe.
- `ui/reader/ReaderScreen`: wires everything. `ReaderChrome`: bars. `ReaderSheets`: contents, pages, dialogs. `ReaderWindow`: system bars, brightness, rotation.
- `ui/reader/ReaderViewModel`: open document, position saving, search.
- `ui/reader/PageMode`, `PageLook` (photos, margins), `Dimming`, `PageGeometry`: pure logic, unit tested.
- `ui/theme/Prism`: mark, glow, progress and stand-in covers shared by the app's own screens.
- `doc/`: opening, fingerprint, private copies, page pictures, share, print, default PDF app.
- `outline/`: parser for contents, links and image places, in its isolated service.
- `data/` Room, `settings/` DataStore, `update/` GitHub check.

## Rules

- PDFs are untrusted: parse them only in an isolated process.
- Network code only in `update/`, only after opt-in. No storage permissions. No new library unless a feature is impossible without it.
- Look and feel follow Tessellators Player: its tile colours, Inter, rounded cards. Check every screen in the dark and the light theme.
- Nothing visible while reading. Text at least 14 sp, touch targets at least 48 dp, all text in `strings.xml`.
- Non-obvious choices get one line in `DECISIONS.md`.
- Commits, pull requests and comments name no assistant as author, and no tool adds a line about itself.
- `CHANGELOG.md` gets a line for every change that users notice.
