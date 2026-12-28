package com.tessellators.reader.doc

import org.junit.Assert.assertEquals
import org.junit.Test

class FileNamesTest {
    @Test fun nothingTurnsANameAround() {
        assertEquals("invoicefdp.epub", cleanName("invoice\u202Efdp.epub"))
        assertEquals("ab.pdf", cleanName("\u2066a\u200Fb\u2069.pdf\n"))
    }

    @Test fun ordinaryNamesStay() = listOf("Bücher (2).pdf", "كتاب.pdf", "本.epub").forEach { assertEquals(it, cleanName(it)) }
}
