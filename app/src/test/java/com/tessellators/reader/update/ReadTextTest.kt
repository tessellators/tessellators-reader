package com.tessellators.reader.update

import java.io.IOException
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadTextTest {
    @Test fun readsUpToTheLimit() {
        val text = "é".repeat(20_000)
        assertEquals(text, text.byteInputStream().readText(40_000))
    }

    @Test fun stopsAnAnswerWithoutEnd() {
        var served = 0L
        val endless = object : InputStream() {
            override fun read(): Int = 'x'.code
            override fun read(b: ByteArray, off: Int, len: Int): Int = len.also { served += it }
        }
        assertThrows(IOException::class.java) { endless.readText(1024 * 1024) }
        assertTrue("read $served", served <= 1024 * 1024 + 16 * 1024)
    }
}
