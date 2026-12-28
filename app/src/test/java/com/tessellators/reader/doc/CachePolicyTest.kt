package com.tessellators.reader.doc

import com.tessellators.reader.doc.CachePolicy.Entry
import org.junit.Assert.assertEquals
import org.junit.Test

class CachePolicyTest {
    private val entries = listOf(Entry("new", 40, 3), Entry("old", 30, 1), Entry("mid", 20, 2))

    private fun evicted(incoming: Long, cap: Long) =
        CachePolicy.toEvict(entries, incoming, cap).map { it.fingerprint }

    @Test fun keepsEverythingThatFits() = assertEquals(emptyList<String>(), evicted(10, 100))

    @Test fun evictsLeastRecentlyOpenedFirst() = assertEquals(listOf("old"), evicted(11, 100))

    @Test fun evictsOnlyAsManyAsNeeded() = assertEquals(listOf("old", "mid"), evicted(41, 100))

    @Test fun evictsAllForAFileOfTheFullCap() = assertEquals(listOf("old", "mid", "new"), evicted(100, 100))

    @Test fun filesInUseOutliveAFloodOfNewOnes() {
        val book = Entry("book", 30, 1, started = true)
        val flood = (2L..8L).map { Entry("new$it", 10, it) }
        assertEquals(listOf("new2", "new3"), CachePolicy.toEvict(flood + book, 20, 100).map { it.fingerprint })
    }
}
