package com.tessellators.reader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageModeTest {
    private fun PageMode.map(r: Int, g: Int, b: Int): List<Int> =
        matrices.fold(listOf(r.toFloat(), g.toFloat(), b.toFloat(), 255f)) { c, m ->
            List(4) { i -> ((0..3).map { m[i * 5 + it] * c[it] }.sum() + m[i * 5 + 4]).coerceIn(0f, 255f) }
        }.take(3).map { Math.round(it) }

    @Test fun originalChangesNothing() = assertEquals(listOf(1, 2, 3), PageMode.Original.map(1, 2, 3))

    @Test fun darkInvertsPaperAndText() {
        assertEquals(listOf(18, 18, 18), PageMode.Dark.map(255, 255, 255))
        assertEquals(listOf(242, 242, 242), PageMode.Dark.map(0, 0, 0))
    }

    @Test fun calmIsBlackPaperAndWarmText() {
        assertEquals(listOf(0, 0, 0), PageMode.Calm.map(255, 255, 255))
        assertEquals(listOf(0xD8, 0xCF, 0xC0), PageMode.Calm.map(0, 0, 0))
    }

    @Test fun paperIsWarm() {
        assertEquals(listOf(0xF4, 0xEC, 0xD8), PageMode.Paper.map(255, 255, 255))
        assertEquals(listOf(0x2A, 0x24, 0x1B), PageMode.Paper.map(0, 0, 0))
    }

    @Test fun calmIsNeverBrighterThanItsTextColour() {
        for (r in 0..255 step 51) for (g in 0..255 step 51) for (b in 0..255 step 51) {
            val (x, y, z) = PageMode.Calm.map(r, g, b)
            assertTrue(x <= 0xD8 && y <= 0xCF && z <= 0xC0)
        }
    }

    @Test fun huesSurvive() {
        val (r, g, b) = PageMode.Dark.map(200, 30, 30)
        assertTrue("red stays red", r > g && r > b)
        val (r2, g2, b2) = PageMode.Dark.map(20, 40, 180)
        assertTrue("blue stays blue", b2 > r2 && b2 > g2)
    }

    @Test fun cyclesThroughAllModes() =
        assertEquals(PageMode.entries, generateSequence(PageMode.Original) { it.next() }.take(PageMode.entries.size).toList())

    @Test fun matchSystemFollowsTheTheme() {
        assertEquals(PageMode.Dark, DefaultPageMode.MatchSystem.resolve(systemDark = true))
        assertEquals(PageMode.Original, DefaultPageMode.MatchSystem.resolve(systemDark = false))
        assertEquals(PageMode.Calm, DefaultPageMode.Calm.resolve(systemDark = false))
    }
}
