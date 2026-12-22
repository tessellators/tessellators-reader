# Decisions

One line per non-obvious choice. Newest at the bottom.

- Renderer: `androidx.pdf` 1.0.0-beta01. Rendering, scrolling, zoom, selection and links are the library's.
- No navigation library: three screens are a sealed `Screen` in `MainViewModel` plus `BackHandler`.
- No DI framework: `ReaderApp` holds the database, opener, thumbnail store and PDF loader.
- Reader ViewModel is activity-scoped so the open document survives rotation; it closes the document when the reader is left.
- Document identity is SHA-256(size, first 64 KB, last 64 KB), computed with positional reads, never reading the whole file.
- Room schema already has position, page-mode and cache columns so later milestones need no migration.
- Removing from Recents only sets `hidden`; reopening the file unhides it and keeps its position.
- Room 2.8.5 over Room 3.x: stable, Android-only app, no need for KMP.
- System font instead of bundled Inter: 0 KB, follows user font scaling. Small M3 styles raised to 14 sp minimum.
- Dynamic colour off: one warm amber accent by design.
- Built-in Kotlin of AGP 9; `org.jetbrains.kotlin.android` is declared `apply false` only to pin KGP 2.5.0.
- Versioning: `MAJOR.MINOR.PATCH-beta`, no counter; fixes bump PATCH (0.1.0-beta, 0.1.1-beta). Valid SemVer, so 0.1.0-beta < 0.1.0. `versionCode = major*1e6 + minor*1e4 + patch*100 + (1 beta, 2 final)`.
- Releases are built and signed only by GitHub Actions from `v*` tags; the keystore never enters the repo.
- Debug builds use the `.debug` application id suffix so they install next to release builds.
- The Application returns early in androidx.pdf's isolated sandbox process; binding services there crashes it.
- `ReaderPdfView` extends the library's `PdfView` instead of using its Compose wrapper: exact positions, page turns and the dimming swipe need the view itself. It hides the library's scroll handle through a restricted setter, because there is no public one.
- The library view gets its own Material Components theme: it reports render errors in a Snackbar, which throws under any other theme.
- A position is page + point + zoom relative to fitting the width, so it survives rotation. Zoom 0 means never saved.
- The page is covered until the saved position is laid out; otherwise page 1 flashes by.
- Current page is the first one showing at least half of itself; the last page wins once its end is visible.
- Page modes are colour matrices in a `RenderEffect` on the view. Two chained matrices, because the clamp in between keeps Calm below its text colour.
- System bars hide together with the controls in every mode, not only Calm: otherwise the clock sits on top of the text.
- Dimming is handled in `dispatchTouchEvent`; brightness and overlay are set without recomposition. With no swipe yet, the system brightness is left alone. Settings can reset it.
- Attachments open from their temporary URI at once while the private copy is written in the background.
- Private copies are named by fingerprint only. `file://` is not accepted: it could point into our own storage.
- Table of contents: own read-only parser (`outline/`), no library. It runs in an isolated process, bounds every loop and returns nothing on malformed input. Encrypted PDFs show no contents, because their titles cannot be read without the key.
- Printing a password-protected PDF is refused up front: the print system cannot open the original bytes.
- Update check: `/releases`, not `/releases/latest`, which leaves out betas. Only the tag is used; the page address is built from the parsed version.
- With TalkBack on, controls stay visible; finding them must not depend on a timed tap.
- Emulator tests also run on pull requests; they open the app with real PDFs.
- In-document links the platform renderer does not report (direct `/Dest` and `/Fit` targets, common in Word exports) come from the outline parser, in the same isolated process.
