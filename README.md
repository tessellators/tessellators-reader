# Reader

A small, private reader for PDF, EPUB and Markdown files on Android that opens everything where you stopped, by Tessellators.

For Android 12 and newer. [Say what you notice](https://github.com/tessellators/tessellators-reader/issues/new/choose).

[**Download the newest version**](https://github.com/tessellators/tessellators-reader/releases/latest): take the `.apk` file. See [Install](#install).

> [!IMPORTANT]
> **Built with agentic AI. No guarantee.** Agentic AI was used to build this project, including code, tests and documents. It can contain errors and security problems that nobody has noticed yet. Review and verify the code yourself before you rely on it. See [Disclaimer](#disclaimer).

<p>
  <img src="docs/recents.webp" width="19%" alt="Recents with a book to continue and files read before">
  <img src="docs/pdf-calm.webp" width="19%" alt="A PDF in the Calm page mode, white on pure black">
  <img src="docs/epub.webp" width="19%" alt="A page of an EPUB book with a picture">
  <img src="docs/markdown.webp" width="19%" alt="A Markdown file with lists, tasks, quotes and notes">
  <img src="docs/pages.webp" width="19%" alt="The page overview of a PDF">
</p>

From left to right: Recents, a PDF in Calm, a book, a Markdown file and the page overview. All of them show sample files.

## What it does

- Opens PDFs, EPUB books and Markdown files from the file picker, "Open with" and the share sheet, and reopens the last one at the exact spot.
- Shows Markdown as formatted text and books in a clear layout of its own, both with a text size to choose.
- Shows nothing but the page while you read. Tap for the controls: page slider, go to page, contents, page overview, search, share, save a copy and print. Page overview and printing are for PDFs only.
- Has four page modes, remembered for each file: Original, Paper, Dark and Calm, which is pure black. Photos keep their colours.
- Fits the text of a PDF to the width of the screen, which moves wide margins out of the way, or shows two pages side by side in landscape.
- Dims below the system minimum with a swipe on the left edge.
- Opens PDFs with a password. The password is never saved.
- Keeps recent files at hand, with pins for the ones you need often. Attachments from mail and chat get a private copy, so they open again later.
- A Markdown file that you edit keeps its place in Recents if you chose it with "Open a file". Opened again from another app or the file picker, it counts as a new file and starts at the top.
- Offers settings for the theme, screen timeout, volume keys and rotation.

## Install

1. Open the [newest release](https://github.com/tessellators/tessellators-reader/releases/latest) on your phone and download `tessellators-reader-<version>.apk`.
2. Open the file. Android asks once whether your browser or file manager may install apps. Allow it.
3. To make it your default PDF app, open Settings in the app, tap "Make this your PDF app", choose Reader, then "Always". Some apps, such as Drive, still use their own viewer.

[Add to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/tessellators/tessellators-reader): Obtainium installs and updates the app straight from this page.

New versions install over the old one and keep your data. [SECURITY.md](SECURITY.md) says how to check the file before you install it.

## Privacy and security

- No accounts, ads, analytics or storage permission.
- The only network use is an optional check for new versions. It is off until you turn it on.
- Files are decoded in separate processes without permissions. No script in a file ever runs, and nothing that a file refers to on the internet is loaded.

The details are in [PRIVACY.md](PRIVACY.md). [SECURITY.md](SECURITY.md) says how to report a problem.

## Build

You need JDK 21 and the Android SDK with platform 37.2. Android Studio installs both.

```
./gradlew assembleDebug
```

The APK is at `app/build/outputs/apk/debug/app-debug.apk`. It installs next to a released version.

Tests and lint:

```
./gradlew testDebugUnitTest lintDebug
./gradlew connectedDebugAndroidTest   # needs a device or emulator
```

[DECISIONS.md](DECISIONS.md) has the reasons behind the technical choices.

## Contributing

Open source. Free for everyone. Issues, ideas and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) and the [Code of Conduct](CODE_OF_CONDUCT.md) first. Report security problems privately, see [SECURITY.md](SECURITY.md).

## Licence

[Apache License 2.0](LICENSE): use it, change it and share it. See [NOTICE](NOTICE). Third-party components keep their own licences, listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Disclaimer

Agentic AI was used to build Reader, directed by a person. This includes code, tests and documents. Testing does not prove that it is free of errors, security problems or behaviour that differs from the description.

Review and verify the code yourself before you install it, build on it or trust it with your data. You use it at your own risk.

The software is provided "as is", without guarantee or warranty of any kind, express or implied. The authors and contributors are not liable for any claim, damage or loss that comes from the software or its use, as far as the law allows. Sections 7 and 8 of the [licence](LICENSE) apply.
