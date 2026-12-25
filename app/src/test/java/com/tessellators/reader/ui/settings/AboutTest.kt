package com.tessellators.reader.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class AboutTest {
    @Test fun addressesAreFixed() = assertEquals(
        listOf(
            "https://github.com/tessellators/tessellators-reader",
            "https://github.com/tessellators/tessellators-reader/releases",
            "https://github.com/tessellators/tessellators-reader/blob/main/PRIVACY.md",
            "https://github.com/tessellators/tessellators-reader/blob/main/LICENSE",
            "https://github.com/tessellators/tessellators-reader/issues",
        ),
        ProjectLink.entries.map { it.address },
    )

    @Test fun joinsWrappedLinesAndKeepsListItemsApart() = assertEquals(
        listOf("One two", "* three four", "* five", "Six"),
        paragraphs("  One\n  two\n\n    * three\nfour\n    * five\n\n-----\nSix\n"),
    )
}
