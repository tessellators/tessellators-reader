package com.tessellators.reader.text

import com.tessellators.reader.text.BlockKind.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {
    private fun blocks(source: String) = Markdown.parse(source).blocks
    private fun Block.text() = texts.joinToString("|") { it.text }
    private fun Block.styles() = texts.flatMap { t -> t.spans.map { it.style to t.text.substring(it.start, it.end) } }

    @Test fun noMarkupIsLeft() {
        val b = blocks("# Title #\n\nSome **bold**, *italic*, ~~old~~ and `code`.\nNext line  \nbroken line\n\n---\n")
        assertEquals(listOf(Heading, Paragraph, Rule), b.map { it.kind })
        assertEquals("Title", b[0].text())
        assertEquals("Some bold, italic, old and code. Next line\nbroken line", b[1].text())
        assertEquals(
            listOf(SpanStyle.Bold to "bold", SpanStyle.Italic to "italic", SpanStyle.Strike to "old", SpanStyle.Code to "code"),
            b[1].styles(),
        )
    }

    @Test fun listsNestAndKeepTheirMarkers() {
        val b = blocks("- one\n  - two\n    1. three\n- [x] done\n- [ ] open\n\n9. nine\n10. ten\n\n    more\n")
        assertEquals(listOf("one", "two", "three", "done", "open", "nine", "ten", "more"), b.map { it.text() })
        assertEquals(listOf("\u2022", "\u25E6", "1.", Block.DONE, Block.TODO, "9.", "10.", null), b.map { it.marker })
        assertEquals(listOf(listOf(2), listOf(2, 2), listOf(2, 2, 2), listOf(2), listOf(2), listOf(3), listOf(3), listOf(3)), b.map { it.nest })
        assertEquals("only the start of a list is set apart", listOf(false, true, true, true), b.take(4).map { it.tight })
        assertFalse(b[6].tight)
    }

    @Test fun quotesAndAlerts() {
        val b = blocks("> quote\n>\n> > inner\n\n> [!WARNING]\n> Careful\n")
        assertEquals(listOf(listOf(0), listOf(0, 0), listOf(-4), listOf(-4)), b.map { it.nest })
        assertEquals(AlertTitle, b[2].kind)
        assertEquals("warning", Block.ALERTS[b[2].level])
    }

    @Test fun codeKeepsItsShape() {
        val b = blocks("```kotlin\nfun a() {\n    b(\"<x>\")\n}\n```\n\n    indented\n")
        assertEquals("fun a() {\n    b(\"<x>\")\n}", b[0].text())
        assertEquals(listOf(Code, Code), b.map { it.kind })
        assertEquals("indented", b[1].text())
    }

    @Test fun tables() {
        val t = blocks("| A | B |\n|:-:|--:|\n| 1 | **2** |\n| 3 |\n").single()
        assertEquals(Table, t.kind)
        assertEquals(2, t.level)
        assertTrue(t.header)
        assertEquals(listOf("A", "B", "1", "2", "3", ""), t.texts.map { it.text })
        assertEquals(listOf(Alignment.Center, Alignment.End), t.align)
    }

    @Test fun linksInsideTheFileLeadToBlocks() {
        val b = blocks("[down](#the-end-of-it) and [gone](#nowhere) and https://example.org/a_(b). Note[^1]\n\n## The End, of It!\n\n[^1]: Foot\n")
        assertEquals("down and gone and https://example.org/a_(b). Note1", b[0].text())
        val targets = b[0].texts[0].spans.filter { it.style == SpanStyle.Link }.map { it.target }
        assertEquals(setOf("#1", "https://example.org/a_(b)", "#2"), targets.toSet())
        assertEquals("Foot \u21A9", b[2].text())
    }

    @Test fun picturesAreNeverFetched() {
        val b = blocks("![A cat](https://example.org/cat.png)\n\n[![Build](https://example.org/b.svg)](https://example.org)\n")
        assertEquals(Image, b[0].kind)
        assertEquals(Picture(null), b[0].picture)
        assertEquals("A cat", b[0].text())
        assertEquals("Build", b[1].text())
    }

    @Test fun htmlIsReadAndNeverRun() {
        val b = blocks(
            "<p align=\"center\"><b>Hi</b><br>there</p>\n\n<script>alert('x')</script>\n\n<style>p{}</style>\n\n" +
                "<details><summary>More</summary>\n\n*inside*\n\n</details>\n\n<iframe src=\"https://example.org\">x</iframe>\n\n<!-- note -->\n\nEnd <kbd>A</kbd>"
        )
        assertEquals(listOf("Hi\nthere", "More", "inside", "End A"), b.map { it.text() })
        assertEquals(listOf(Alignment.Center), b[0].align)
    }

    @Test fun frontMatterIsLeftOut() {
        assertEquals(listOf("Text"), blocks("---\ntitle: X\ntags: [a]\n---\nText").map { it.text() })
        assertEquals(listOf(Rule, Paragraph, Rule, Paragraph), blocks("---\n\nA\n\n---\n\nB").map { it.kind })
    }

    @Test fun contentsComeFromHeadings() {
        val o = Markdown.parse("## A\n\nx\n\n### B\n\n## C\n").outline
        assertEquals(listOf(Triple("A", 0, 0), Triple("B", 1, 2), Triple("C", 0, 3)), o.map { Triple(it.title, it.level, it.page) })
    }

    @Test fun decodesOldAndNewFiles() {
        assertEquals("Grüße", Markdown.decode("Grüße".toByteArray()))
        assertEquals("Grüße", Markdown.decode("Grüße".toByteArray(charset("windows-1252"))))
        assertEquals("Hi", Markdown.decode(byteArrayOf(-1, -2, 72, 0, 105, 0)))
        assertEquals(null, Markdown.decode(byteArrayOf(1, 0, 2, 0)))
    }

    @Test fun longTextsAreCutIntoPieces() {
        val b = blocks("word ".repeat(10_000) + "\n\n```\n" + "line\n".repeat(1_000) + "```\n")
        assertTrue(b.all { it.text().length <= 12_000 })
        assertEquals(10_000, b.filter { it.kind == Paragraph }.sumOf { p -> p.text().split(' ').count { it.isNotEmpty() } })
        assertEquals(1_000, b.filter { it.kind == Code }.sumOf { it.text().lines().size })
    }

    /** Input made to be slow. Each must be read in a fraction of the time that the app waits. */
    @Test fun hostileInputEnds() {
        val n = 100_000
        listOf(
            "> ".repeat(n), "[".repeat(n), "*a ".repeat(n), "<b>".repeat(n), "<div>".repeat(n), "<table><tr><td>".repeat(20_000),
            "<!--".repeat(n), "`".repeat(n), "- ".repeat(n), "https://a" + ")".repeat(n), "<a href=".repeat(n), "&".repeat(n),
            "<q>".repeat(n), "<ul><li>".repeat(n), "<p id=x>".repeat(n), "|a".repeat(5_000) + "\n" + "|-".repeat(5_000) + "\n" + "|b\n".repeat(200),
        ).forEach { source ->
            val start = System.nanoTime()
            try {
                Markdown.parse(source)
            } catch (_: RuntimeException) {
                // Refused by the limits of the library.
            }
            val took = (System.nanoTime() - start) / 1_000_000
            assertTrue("${source.take(12)} took $took ms", took < 5_000)
        }
    }

    // ---- Transport ----------------------------------------------------------------------------

    private fun bytes(doc: TextDocument) = ByteArrayOutputStream().also { TextCodec.write(doc, DataOutputStream(it)) }.toByteArray()
    private fun read(bytes: ByteArray) = TextCodec.read(DataInputStream(ByteArrayInputStream(bytes)))

    private val everything = Markdown.parse(
        "# T\n\n> [!TIP]\n> a **b** [c](https://example.org)\n\n1. x\n\n|a|b|\n|-|-|\n|c|d|\n\n![p](q.png)\n\n---\n\n    code\n"
    ).copy(title = "Ä", cover = "c.png")

    @Test fun survivesTheWayToTheApp() = assertEquals(everything, read(bytes(everything)))

    @Test fun damagedTransportIsRefused() {
        val good = bytes(everything)
        val random = Random(1)
        repeat(20_000) {
            val bad = good.copyOf(random.nextInt(1, good.size + 1))
            repeat(random.nextInt(1, 4)) { bad[random.nextInt(bad.size)] = random.nextInt().toByte() }
            try {
                for (b in read(bad).blocks) for (t in b.texts) for (s in t.spans) t.text.substring(s.start, s.end)
            } catch (_: IOException) {
                // the only way it may fail
            }
        }
    }
}
