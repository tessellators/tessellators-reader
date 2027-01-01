# Reader

Minimal Android reader for PDF, EPUB and Markdown. Kotlin, Compose, Material 3, `androidx.pdf`, commonmark-java. One module, no DI, no navigation library.

## Commands

- Fast check: `./gradlew testDebugUnitTest lintDebug`
- Everything before a merge: `.\scripts\check.ps1` in PowerShell. It builds, tests, runs lint, checks the APK size and looks up known vulnerabilities.
- Also the emulator tests: `.\scripts\check.ps1 -Device`. It takes the connected phone, or the emulator `-Avd` on port 5580, which it starts if needed. Emulators on other ports are left alone; `ANDROID_SERIAL` overrides the choice (slow emulator: set `WAIT` to `300000`). Results and screenshots are in `build/instrumented/`. Uninstall a release build from the device first: with two apps called Reader, the test of the default app picks the wrong one.
- Needs JDK 21, Android platform 37.2, Git for Windows, Python and access to `dl.google.com` and `api.osv.dev`. The scripts take the paths from `JAVA_HOME`, `ANDROID_HOME` and `ANDROID_AVD_HOME`, or from `jdk.dir`, `sdk.dir` and `avd.dir` in `local.properties`.
- Nothing runs on GitHub. There are no workflows, and Actions are switched off.

## Release

1. Look for newer library versions and update what has a known security problem. Do this at least once a month, also without a release.
2. Raise `reader.version` in `gradle.properties` and complete `CHANGELOG.md`. Versions are `MAJOR.MINOR.PATCH`; fixes bump PATCH. A beta ends in `-beta` and is a pre-release.
3. Merge, run `.\scripts\check.ps1 -Device` on `main`, then push the tag `v<version>`.
4. Run `.\scripts\release.ps1`. It tests, builds and signs a fresh clone of the tag and makes a **draft** release with the APK and `SHA256SUMS.txt`. `-DryRun` does everything except the release.
5. Download the files of the draft and check names, checksum, the version inside the APK and the signing certificate. Then publish it.
6. Never replace a file in a published release. Fix mistakes with a new version.

The signing key exists once and never enters the repository. It is in `signing/`, which git ignores: `tessellators-reader-release.jks` and `password.txt`. Keep a backup of both in a safe place, such as a password manager. Without them no new version can update an installed app. `release.ps1` hands them to Gradle as `READER_KEYSTORE_FILE`, `READER_KEYSTORE_PASSWORD`, `READER_KEY_ALIAS` and `READER_KEY_PASSWORD`, for its own process only.

## Map (`app/src/main/java/com/tessellators/reader`)

- `MainActivity`, `MainViewModel`: intents, which screen is open. `ReaderApp`: shared objects.
- `ui/reader/ReaderPdfView`: library view plus positions, page turns, taps, dimming swipe.
- `ui/reader/ReaderScreen`: wires everything. `ReaderChrome`: bars. `ReaderSheets`: contents, pages, dialogs. `ReaderWindow`: system bars, brightness, rotation.
- `ui/reader/ReaderViewModel`: open document, position saving, search.
- `ui/reader/PageMode`, `PageLook` (photos, margins), `Dimming`, `PageGeometry`: pure logic, unit tested.
- `ui/theme/Prism`: mark, glow, progress and stand-in covers shared by the app's own screens.
- `doc/`: opening, fingerprint, private copies, page pictures, share, print, default PDF app.
- `outline/`: parser for contents, links and image places, in its isolated service.
- `text/`: Markdown and EPUB to plain blocks, in its isolated service (`TextService`). `TextSession` is its side in the app, `TextCodec` the format between them.
- `ui/text/`: draws the blocks. `TextScreen` wires everything, `BlockView` draws one, `TextInk` has the colours of the page modes.
- `data/` Room, `settings/` DataStore, `update/` GitHub check.

## Rules

- Every file is untrusted: parse it only in an isolated process. No `WebView`. Nothing that a file refers to is ever loaded.
- Network code only in `update/`, only after opt-in. No storage permissions. No new library unless a feature is impossible without it.
- Look and feel follow Player: its tile colours, Inter, rounded cards. Check every screen in the dark and the light theme.
- `scripts/sample_epub.py` makes the sample book of the emulator tests.
- Nothing visible while reading. Text at least 14 sp, touch targets at least 48 dp, all text in `strings.xml`.
- Non-obvious choices get one line in `DECISIONS.md`.
- Commits, pull requests and comments name no assistant as author, and no tool adds a line about itself.
- `CHANGELOG.md` gets a line for every change that users notice.
