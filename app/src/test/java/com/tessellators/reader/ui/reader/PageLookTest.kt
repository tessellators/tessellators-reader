package com.tessellators.reader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageLookTest {
    private val white = 0xFFFFFFFF.toInt()
    private val ink = 0xFF202020.toInt()

    private fun page(color: (x: Int, y: Int) -> Int) = PageLook(IntArray(100 * 140) { color(it % 100, it / 100) }, 100, 140)

    @Test fun aColourfulPictureIsAPhoto() {
        val look = page { x, y -> if (y < 50) (0xFF shl 24) or (x * 2 shl 16) or (y * 4 shl 8) or 0x60 else white }
        assertTrue(look.isPhoto(0f, 0f, 1f, 0.35f))
    }

    @Test fun aGreyPictureIsAPhoto() {
        val look = page { x, _ -> (0xFF shl 24) or (x * 2 * 0x010101) }
        assertTrue(look.isPhoto(0.1f, 0.1f, 0.9f, 0.5f))
    }

    @Test fun aChartIsNot() {
        val look = page { x, y -> if (x % 10 == 0 || y == 40) 0xFF3060C0.toInt() else white }
        assertFalse(look.isPhoto(0.1f, 0.1f, 0.9f, 0.5f))
    }

    @Test fun aScanOnYellowedPaperIsNot() {
        val look = page { x, y -> if (y % 4 == 0 && x in 10..90) ink else 0xFFE4D6B0.toInt() }
        assertFalse(look.isPhoto(0f, 0f, 1f, 1f))
    }

    @Test fun aFullPagePhotoIs() = assertTrue(page { _, y -> if (y < 30) 0xFFA0C8F0.toInt() else 0xFF305020.toInt() }.isPhoto(0f, 0f, 1f, 1f))

    @Test fun marginsEndWhereTheContentStarts() {
        val look = page { x, y -> if (x in 20..79 && y % 3 == 0) ink else if (x == 5 && y == 5) ink else white }
        assertEquals(0.20f..0.80f, look.contentEdges())
    }

    @Test fun anEmptyPageHasNoContent() = assertNull(page { _, _ -> white }.contentEdges())
}
