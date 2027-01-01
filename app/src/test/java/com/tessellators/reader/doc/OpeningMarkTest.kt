package com.tessellators.reader.doc

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OpeningMarkTest {
    @get:Rule val folder = TemporaryFolder()
    private val file by lazy { File(folder.root, "opening") }

    /** Each mark stands for a process of its own. */
    private fun process() = OpeningMark(file)

    @Test fun staysWhenTheAppEndsWhileOpening() {
        process().run { begin(); begin("abc") }
        assertEquals("abc", process().left())
        assertEquals("until something else was opened", "abc", process().left())
        process().run { begin("def"); end() }
        assertNull(process().left())
    }

    @Test fun isGoneOnceTheDocumentIsShown() {
        process().run { begin("abc"); end() }
        assertNull(process().left())
    }

    @Test fun isNotLeftOverInTheSameProcess() = assertNull(process().run { begin("abc"); left() })

    @Test fun endingInTheBackgroundDoesNotCount() {
        val mark = process().apply { begin("abc"); pause() }
        assertNull(process().left())
        mark.resume()
        assertEquals("abc", process().left())
        mark.end()
        mark.resume()
        assertNull(process().left())
    }

    @Test fun endWithoutAnOpeningKeepsWhatWasLeft() {
        process().begin("abc")
        val next = process().apply { end(); pause() }
        assertEquals("abc", next.left())
        next.forgetLeft()
        assertNull(next.left())
    }
}
