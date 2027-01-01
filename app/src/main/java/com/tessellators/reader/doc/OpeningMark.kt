package com.tessellators.reader.doc

import java.io.File
import java.io.IOException

/**
 * Remembers in [file] that a document is being opened, until it is on screen or the reader is left. If the mark
 * is still there at the next start, opening ended the app, and the same document must not be opened by itself again.
 * For the main thread only.
 */
class OpeningMark(private val file: File) {
    /** What this process is opening, or null. Empty as long as the document is not known yet. */
    private var current: String? = null

    /** The fingerprint that an earlier process left, empty if it did not get that far, or null for none. */
    fun left(): String? = if (current != null || !file.exists()) null else try {
        file.readText()
    } catch (_: IOException) {
        ""
    }

    fun begin(fingerprint: String = "") {
        current = fingerprint
        write(fingerprint)
    }

    /** The document is on screen, was refused or is not wanted any more. Keeps what an earlier process left. */
    fun end() {
        if (current == null) return
        current = null
        file.delete()
    }

    fun forgetLeft() {
        if (current == null) file.delete()
    }

    /** Android may end an app in the background at any time, which says nothing about the document. */
    fun pause() {
        if (current != null) file.delete()
    }

    fun resume() {
        current?.let(::write)
    }

    private fun write(fingerprint: String) {
        try {
            file.writeText(fingerprint)
        } catch (_: IOException) {
            // No space left. The document opens without the safeguard.
        }
    }
}
