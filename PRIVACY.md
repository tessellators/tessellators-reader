# Privacy policy of Reader

The app has no accounts, no ads, no analytics and no crash reports.

## What stays on your device

The app keeps this in its private storage, where other apps cannot read it:

- The list of recent files: file name, title of a book, address and size of the file, a checksum of its content, number of pages or paragraphs, reading position, zoom, page mode, pin and the time you last opened it.
- A small picture of the first page of each PDF and of the cover of each book. Files with a password get none.
- A private copy of files that another app lent for a short time only, such as mail attachments. Up to 500 MB in total. Files that were never read and the least recently opened ones make room for new ones, pinned ones stay.
- Pages that you shared as images.
- Your settings.
- While a file is being opened, a note of its checksum. It is deleted once the file is on screen, and stays only if the app ends before that.

Passwords of PDFs are used once and never saved. Android's cloud backup and device transfer are switched off for all of this. Files are decoded in separate processes without permissions and without access to the app's data.

## What the app sends and to whom

Nothing, unless you turn on the update check below. Scripts in a file never run. Pictures, styles and fonts that a book or a Markdown file refers to on the internet are never loaded.

When you share, print or save a copy, the PDF or page goes to the app or printer you choose. When you tap a link in a file, the app asks first and then hands the address to your browser, mail or phone app. From there on, the privacy policy of that app applies.

## Update check

The update check is off until you turn it on. When it is on, the app asks GitHub for the list of releases at most once a day, when it starts, and when you tap "Check now".

This is a request to `api.github.com`. GitHub sees your IP address and the name of the app. No information about you, your phone or your files is part of the request. Nothing is downloaded or installed. GitHub's [privacy statement](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement) applies.

You can turn the check off again in the settings.

## Permissions

- Internet access (`INTERNET`): only for the update check.

There is no storage permission. The app sees only the files that you open with it. It asks Android which app opens PDFs now, to offer itself as the default.

## Delete your data

- "Remove from recents" takes a file off the list. When the offer to undo has passed, its private copy and the picture of its first page or cover are deleted. The file name, title, checksum, reading position and page mode are kept, so the file opens at the same spot if you open it again.
- "Clear history" at the end of Recents deletes the list, reading positions, pictures of first pages and covers, private copies, pages shared as images and saved file permissions.
- Uninstalling the app, or "Clear storage" in Android's settings, deletes everything.

Your original files are never changed or deleted.

## Changes to this policy

Changes are made in this file. The [history of this file](https://github.com/tessellators/tessellators-reader/commits/main/PRIVACY.md) shows every earlier version.
