package com.tessellators.reader.data

import com.tessellators.reader.data.DocumentKind.Epub
import com.tessellators.reader.data.DocumentKind.Markdown
import com.tessellators.reader.data.DocumentKind.Pdf
import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentKindTest {
    private val zip = "PK\u0003\u0004" + "\u0000".repeat(26)
    private fun kind(start: String, name: String, type: String?) = DocumentKind.detect(start.toByteArray(Charsets.ISO_8859_1), name, type)

    @Test fun contentCountsMoreThanTheName() {
        assertEquals(Pdf, kind("%PDF-1.7", "notes.md", "text/markdown"))
        assertEquals(Epub, kind(zip + "mimetypeapplication/epub+zip", "download", "application/octet-stream"))
    }

    @Test fun nameOrTypeDecideForMarkdown() {
        assertEquals(Markdown, kind("# Hi", "README.MD", "text/plain"))
        assertEquals(Markdown, kind("# Hi", "notes.markdown", "application/octet-stream"))
        assertEquals(Markdown, kind("# Hi", "content", "text/markdown; charset=utf-8"))
    }

    @Test fun everythingElseIsRefused() {
        assertEquals(null, kind("Dear all", "letter.txt", "text/plain"))
        assertEquals(null, kind(zip, "photos.zip", "application/zip"))
        assertEquals(null, kind("GIF89a", "a.gif", "application/octet-stream"))
    }

    @Test fun damagedPdfIsStillAPdf() = assertEquals(Pdf, kind("junk", "a.pdf", null))

    @Test fun namesAndTitles() {
        assertEquals("Read.me", Markdown.titleOf("Read.me.md"))
        assertEquals("book.epub", Epub.fileNameOf("book"))
        assertEquals("book.EPUB", Epub.fileNameOf("book.EPUB"))
    }
}
