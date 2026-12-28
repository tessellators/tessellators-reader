package com.tessellators.reader.ui.text

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.tessellators.reader.text.Block
import com.tessellators.reader.text.BlockKind
import com.tessellators.reader.text.RichText
import com.tessellators.reader.ui.reader.PageMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextProgressTest {
    private fun paragraph(text: String) = Block(BlockKind.Paragraph, listOf(RichText(text)))
    private val blocks = List(100) { paragraph("x".repeat(60 + it)) }
    private val progress = TextProgress(blocks)

    @Test fun goesFromStartToEnd() {
        val screen = progress.visible(90, 0f, 99, 1f)
        assertEquals(0f, progress.share(0, 0f, screen))
        assertEquals(1f, progress.share(90, 0f, screen), 0.001f)
        assertEquals(1f, TextProgress(blocks.take(1)).run { share(0, 0f, visible(0, 0f, 0, 1f)) })
    }

    @Test fun sliderAndPositionAgree() {
        val screen = progress.visible(10, 0f, 18, 0.5f)
        for (share in listOf(0f, 0.1f, 0.5f, 0.77f, 1f)) {
            val place = progress.place(share, screen)
            assertEquals(share, progress.share(place.page, place.y, screen), 0.001f)
        }
        assertEquals(0, TextProgress(emptyList()).place(0.5f, 0.0).page)
    }

    @Test fun oneHundredMeansDone() = assertEquals(listOf(0, 50, 99, 100), listOf(0f, 0.5f, 0.999f, 1f).map(::percent))

    @Test fun findsEveryPlace() {
        val table = Block(BlockKind.Table, listOf(RichText("Aa"), RichText("b aA")), level = 2)
        val found = findIn(listOf(paragraph("aaa"), table), "aa", 100)
        assertEquals(listOf(listOf(0, 0, 0), listOf(1, 0, 0), listOf(1, 1, 2)), found.map { listOf(it.page, it.part, it.start) })
        assertEquals(5, findIn(blocks, "x", 5).size)
    }

    @Test fun everyColourIsReadable() = PageMode.entries.forEach { mode ->
        val ink = TextInk.of(mode)
        fun check(what: String, color: Color, on: Color) {
            val (dark, light) = listOf(color.luminance(), on.luminance()).sorted()
            val contrast = (light + 0.05f) / (dark + 0.05f)
            assertTrue("$what in $mode: $contrast", contrast >= 4.5f)
        }
        for ((name, on) in mapOf("paper" to ink.paper, "panel" to ink.panel)) {
            check("text on $name", ink.text, on)
            check("quiet on $name", ink.quiet, on)
            check("link on $name", ink.link, on)
        }
        ink.alerts.forEachIndexed { i, c -> check("alert $i", c, ink.paper) }
        for ((name, on) in mapOf("mark" to ink.mark, "match" to ink.match, "current match" to ink.currentMatch)) check("text on $name", ink.text, on)
    }
}
