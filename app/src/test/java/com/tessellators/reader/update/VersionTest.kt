package com.tessellators.reader.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VersionTest {
    @Test fun ordersBetasAndFinals() {
        val sorted = listOf("0.1.0-beta", "0.1.1-beta", "0.2.0-beta", "0.10.0-beta", "1.0.0-beta", "1.0.0", "1.0.1-beta")
            .map { Version.parse(it)!! }
        assertEquals(sorted, sorted.shuffled().sorted())
    }

    @Test fun findsNewestIgnoringForeignTags() =
        assertEquals("0.10.0-beta", Version.newest("0.4.0-beta", listOf("v0.9.0-beta", "nightly", "v0.10.0-beta", "v0.1.0")).toString())

    @Test fun offersFinalOverItsBeta() =
        assertEquals("0.4.0", Version.newest("0.4.0-beta", listOf("v0.4.0", "v0.4.0-beta")).toString())

    @Test fun stableIgnoresBetas() {
        assertNull(Version.newest("1.0.0", listOf("v1.1.0-beta")))
        assertEquals("1.0.1", Version.newest("1.0.0", listOf("v1.1.0-beta", "v1.0.1")).toString())
    }

    @Test fun betaIsOfferedTheFinalRelease() {
        assertEquals("1.0.0", Version.newest("0.8.0-beta", listOf("v1.0.0", "v0.8.0-beta")).toString())
        assertEquals("1.1.0", Version.newest("1.1.0-beta", listOf("v1.1.0", "v1.1.0-beta")).toString())
    }

    @Test fun upToDateOrOlderIsNull() {
        assertNull(Version.newest("0.4.0-beta", listOf("v0.4.0-beta", "v0.1.0-beta")))
        assertNull(Version.newest("0.4.0-beta-debug", listOf("v0.4.0-beta")))
        assertNull(Version.newest("0.4.0-beta", emptyList()))
    }

    @Test fun rejectsAnythingElse() {
        for (t in listOf("1.0", "1.0.0-rc1", "1.0.0/../x", "", "1.0.0-beta.1", "99999999999.0.0")) assertNull(Version.parse(t))
    }
}
