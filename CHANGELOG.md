# Changelog

Changes that users notice. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), versions follow [Semantic Versioning](https://semver.org/).

## [Unreleased]

## [1.0.0] - 2027-01-01

First stable release. Reader opens PDFs, EPUB books and Markdown files on Android, and each one opens again exactly where you stopped. It works offline, has no accounts, ads or analytics, and shows nothing but the page while you read.

### Changed

- Once a stable version is installed, the update notice offers only stable versions. A beta is still offered both.

### Fixed

- If the app ends while it opens a file, the next start shows Recents and says so, instead of opening that file again. A tap on the file tries again.
- A file that needs more memory than the phone can give shows "This file can't be opened" and no longer ends the app.
- A Markdown file that writes about the PDF format is no longer taken for a PDF.

## [0.8.0-beta] - 2026-12-28

### Added

- Reads Markdown files (`.md`) as formatted text, with lists, tables, code, quotes, notes and footnotes.
- Reads EPUB books, with their pictures, contents and notes. Copy-protected books can't be opened.
- Both have the four page modes, search, contents, sharing and a text size, and open again where you stopped.
- Nothing in a file can run a script or load anything from the internet. Links ask first, as in PDFs.

### Changed

- Recents shows Markdown files and books next to PDFs, books with their cover and title.
- When space for private copies runs out, files that you never read make room first.

### Security

- A document is recognised by its whole content.
- Reading the contents of a PDF has a time limit, and its process ends with the document.
- File names are shown without invisible characters that could hide their real ending.

## [0.7.1-beta] - 2026-12-27

### Fixed

- After an update, the app no longer offers the version that is already installed.
- The notice about a new version also shows in Recents when the list is empty.

## [0.7.0-beta] - 2026-12-27

### Changed

- The app is now called Reader. Your settings and data stay.

## [0.6.1-beta] - 2026-12-26

### Changed

- The guide that opens after you choose the default app has a new look on A4 pages.
- "Clear history" is at the end of Recents, and only there when there is something to clear.
- "Two pages in landscape" is in the menu of the reader.
- Printing suggests A4.

### Fixed

- The settings no longer offer to make the app your PDF app when it already is.
- The first start after an update returns to the last page instead of saying that the file can't be opened.

## [0.6.0-beta] - 2026-12-25

### Added

- About section in Settings: links to the source code, release notes, privacy policy, licence and issues, and the licences of everything in the app.

### Changed

- Red text is darker in the light theme, and the outlines of the search field and the page mode samples are easier to see.
- Corners and fades are more even across the app.

### Fixed

- "Clear history" also deletes pages that were shared as images, and nothing still being written comes back afterwards.
- "Remove from recents" deletes the private copy and the thumbnail once the offer to undo has passed. The reading position is kept, and the app says so.

## [0.5.0-beta] - 2026-12-23

### Added

- Settings and Recents help you make the app your default for PDFs.
- Pin PDFs to the top of Recents.
- Share a page as an image.
- Fit the text to the width of the screen, for PDFs with wide margins.

### Changed

- New icon, colours, typeface and rounded cards, in line with Tessellators Player.
- Recents starts with a "Continue reading" card, and the reader controls sit within reach of the thumb.
- Page modes are shown as samples.
- Photos keep their colours in Dark and Calm.

### Fixed

- Titles and labels were black on a black background in the dark theme.

## [0.4.0-beta] - 2026-12-23

### Added

- PDFs reopen at the exact page, position and zoom. The last one opens again when the app starts.
- Tap for controls: page slider, go to page, contents, page overview, search, share, print and save a copy.
- Page modes for each PDF: Original, Paper, Dark and Calm. Swipe on the left edge to dim the screen.
- Password-protected PDFs. The password is never saved.
- Attachments from mail and chat get a private copy, up to 500 MB in total.
- Settings with theme, default page mode, keep awake, volume keys, two pages in landscape, rotation lock and clear history.
- An optional check for new versions. It is off until you turn it on.

### Changed

- The controls are hidden while you read.
- Links to websites ask before they open.

## [0.1.0-beta] - 2026-12-17

First beta.

### Added

- Open PDF files from the file picker or from another app with "Open with".
- A list of recently opened PDFs with a picture of the first page.
- Light and dark theme that follow the system.
- PDFs are decoded in a separate process without permissions. The app works offline and has no ads, accounts or analytics.
