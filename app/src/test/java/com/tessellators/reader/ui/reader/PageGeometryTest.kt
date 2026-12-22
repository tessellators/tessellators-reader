package com.tessellators.reader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class PageGeometryTest {
    /** Pages of [height] with a gap of 10, scrolled by [scroll], in a reading area from 100 to 1100. */
    private fun page(height: Float, scroll: Float, count: Int): Int {
        val spans = (0 until count)
            .map { PageSpan(it, 100 + it * (height + 10) - scroll, 100 + it * (height + 10) - scroll + height) }
            .filter { it.bottom > 0 && it.top < 1200 }
        return currentPage(spans, 100f, 1100f, count)
    }

    @Test fun startsOnTheFirstPage() = assertEquals(0, page(300f, 0f, 10))

    @Test fun jumpingToAPageShowsThatPage() = assertEquals(4, page(300f, 4 * 310f, 10))

    @Test fun switchesWhenHalfAPageHasLeft() {
        assertEquals(0, page(700f, 340f, 10))
        assertEquals(1, page(700f, 360f, 10))
    }

    @Test fun endOfTheDocumentIsTheLastPage() = assertEquals(9, page(300f, 10 * 310f - 10 - 1000, 10))

    @Test fun shortDocumentStartsAtItsFirstPage() = assertEquals(0, page(300f, 0f, 2))

    @Test fun zoomedPageLargerThanTheScreen() {
        assertEquals(0, page(5000f, 3000f, 3))
        assertEquals(1, page(5000f, 4600f, 3))
    }

    @Test fun nothingLaidOutYet() = assertEquals(0, currentPage(emptyList(), 0f, 100f, 5))
}
