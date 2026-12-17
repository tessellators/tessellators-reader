# Decisions

One line per non-obvious choice. Newest at the bottom.

- Renderer: `androidx.pdf` 1.0.0-beta01 Compose `PdfViewer` (experimental API, opted in globally). Its state exposes page, in-page offset, zoom, scroll-to-point and search; page modes will be a colour matrix on its layer.
- Table of contents: `androidx.pdf` has no outline API. Milestone 5 needs a small outline parser or PdfBox-Android; decision deferred to then.
- No navigation library: three screens are a sealed `Screen` in `MainViewModel` plus `BackHandler`.
- No DI framework: `ReaderApp` holds the database, opener, thumbnail store and PDF loader.
- Reader ViewModel is activity-scoped so the open document survives rotation; it closes the document when the reader is left.
- Document identity is SHA-256(size, first 64 KB, last 64 KB), computed with positional reads, never reading the whole file.
- Room schema already has position, page-mode and cache columns so later milestones need no migration.
- Removing from Recents only sets `hidden`; reopening the file unhides it and keeps its position.
- `file://` URIs are registered for completeness but usually fail without storage permission; they show the calm error screen.
- Room 2.8.5 over Room 3.x: stable, Android-only app, no need for KMP.
- System font instead of bundled Inter: 0 KB, follows user font scaling. Small M3 styles raised to 14 sp minimum.
- Dynamic colour off: one warm amber accent by design.
- Built-in Kotlin of AGP 9; `org.jetbrains.kotlin.android` is declared `apply false` only to pin KGP 2.5.0.
- Versioning: `MAJOR.MINOR.PATCH-beta`, no counter; fixes bump PATCH (0.1.0-beta, 0.1.1-beta). Valid SemVer, so 0.1.0-beta < 0.1.0. `versionCode = major*1e6 + minor*1e4 + patch*100 + (1 beta, 2 final)`.
- Releases are built and signed only by GitHub Actions from `v*` tags; the keystore never enters the repo.
- INTERNET permission is not in the manifest yet. It arrives with the update check (milestone 6), off by default and asked once at first launch.
- Debug builds use the `.debug` application id suffix so they install next to release builds.
- The Application returns early in androidx.pdf's isolated sandbox process; binding services there crashes it.
