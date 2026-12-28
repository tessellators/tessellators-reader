package com.tessellators.reader.text

import com.tessellators.reader.outline.ArraySource
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubTest {
    private fun zip(files: Map<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> files.forEach { (name, text) -> z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()) } }
    }.toByteArray()

    /** Any file that begins with "pic" counts as a picture of 30 by 40. */
    private fun read(files: Map<String, String>) = read(zip(files))
    private fun read(bytes: ByteArray) = Epub(ArraySource(bytes)) { if (String(it).startsWith("pic")) 30 to 40 else null }.parse()
    private fun Block.text() = texts.joinToString("|") { it.text }

    private val container = "META-INF/container.xml" to
        "<?xml version=\"1.0\"?><container><rootfiles><rootfile full-path=\"OEBPS/book.opf\"/></rootfiles></container>"

    private fun page(body: String, head: String = "") =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?><!DOCTYPE html [<!ENTITY x \"boom\">]><html xmlns=\"x\"><head><title>no</title>$head</head><body>$body</body></html>"

    private val book = mapOf(
        "mimetype" to "application/epub+zip",
        container,
        "OEBPS/book.opf" to """<package><metadata><dc:title>A &amp; B</dc:title><meta name="cover" content="c"/></metadata><manifest>
            <item id="n" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
            <item id="c" href="img/co%20ver.jpg" media-type="image/jpeg"/>
            <item id="one" href="text/one.xhtml" media-type="application/xhtml+xml"/>
            <item id="two" href="text/two.xhtml" media-type="application/xhtml+xml"/>
            </manifest><spine><itemref idref="one"/><itemref idref="two"/></spine></package>""",
        "OEBPS/nav.xhtml" to page(
            "<nav epub:type=\"toc\"><ol><li><a href=\"text/one.xhtml\">One</a><ol><li><a href=\"text/two.xhtml#deep\"><span>Deep</span> er</a></li></ol></li></ol></nav>" +
                "<nav epub:type=\"landmarks\"><ol><li><a href=\"text/one.xhtml\">Start</a></li></ol></nav>"
        ),
        "OEBPS/style.css" to "/* x */ @import url(http://example.org/a.css); @media print { .it { font-weight: bold } } p.c, .it{font-style:italic} .mid { text-align : center } .no{display:none}",
        "OEBPS/img/co ver.jpg" to "pic",
        "OEBPS/text/one.xhtml" to page(
            "<h1>One</h1><p class=\"it mid\">Slanted&nbsp;text&#8212;yes</p><p class=\"no\">hidden</p>" +
                "<p>See <a href=\"two.xhtml#deep\">there</a>, <a href=\"#none\">here</a> or <a href=\"https://example.org\">out</a> &x;</p>" +
                "<img src=\"https://example.org/track.gif\"/><img src=\"../img/co%20ver.jpg\" alt=\"Cover\"/><script>evil()</script>",
            "<link rel=\"stylesheet\" href=\"../style.css\"/>",
        ),
        "OEBPS/text/two.xhtml" to page("<p>Two</p><p><a id=\"deep\"/>Deep</p><svg><image xlink:href=\"../img/co%20ver.jpg\"/></svg>"),
    )

    @Test fun readsABook() {
        val b = read(book)
        assertEquals("A & B", b.title)
        assertEquals("OEBPS/img/co ver.jpg", b.cover)
        assertEquals(
            listOf("One", "Slanted\u00A0text\u2014yes", "See there, here or out &x;", "Cover", "Two", "Deep", ""),
            b.blocks.map { it.text() },
        )
        assertEquals(listOf(true, false, false, false, true, false, false), b.blocks.map { it.chapter })
        assertEquals(SpanStyle.Italic, b.blocks[1].texts[0].spans.single().style)
        assertEquals(listOf(Alignment.Center), b.blocks[1].align)
        assertEquals(Picture("OEBPS/img/co ver.jpg", 30, 40), b.blocks[3].picture)
        assertEquals(listOf("#5", "#0", "https://example.org"), b.blocks[2].texts[0].spans.map { it.target })
        assertEquals(listOf(Triple("One", 0, 0), Triple("Deep er", 1, 5)), b.outline.map { Triple(it.title, it.level, it.page) })
    }

    @Test fun olderBooksHaveAnotherKindOfContents() {
        val old = book - "OEBPS/nav.xhtml" + mapOf(
            "OEBPS/book.opf" to book.getValue("OEBPS/book.opf").replace(Regex("<item id=\"n\".*?/>"), "<item id=\"x\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>")
                .replace("<spine>", "<spine toc=\"x\">"),
            "OEBPS/toc.ncx" to "<ncx><docTitle><text>T</text></docTitle><navMap><navPoint><navLabel><text>One</text></navLabel><content src=\"text/one.xhtml\"/>" +
                "<navPoint><navLabel><text>Deep</text></navLabel><content src=\"text/two.xhtml#deep\"/></navPoint></navPoint></navMap></ncx>",
        )
        assertEquals(listOf(Triple("One", 0, 0), Triple("Deep", 1, 5)), read(old).outline.map { Triple(it.title, it.level, it.page) })
    }

    @Test fun copyProtectionIsRecognised() {
        fun encrypted(method: String) = book + ("META-INF/encryption.xml" to "<encryption><enc:EncryptedData><enc:EncryptionMethod Algorithm=\"$method\"/>" +
            "<ds:KeyInfo/><enc:CipherData><enc:CipherReference URI=\"OEBPS/text/one.xhtml\"/></enc:CipherData></enc:EncryptedData></encryption>")
        assertThrows(ProtectedBookException::class.java) { read(encrypted("http://www.w3.org/2001/04/xmlenc#aes128-cbc")) }
        assertEquals("A & B", read(encrypted("http://www.idpf.org/2008/embedding")).title)
    }

    @Test fun archivesThatLieAreRefused() {
        assertThrows(IOException::class.java) { read("not a zip".toByteArray()) }
        assertThrows(IOException::class.java) { read(zip(mapOf("a" to "b"))) }
        // 200 MB of spaces in a small file.
        val bomb = Zip(ArraySource(ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z -> z.putNextEntry(ZipEntry("a")); val mb = ByteArray(1 shl 20); repeat(200) { z.write(mb) } }
        }.toByteArray()))
        assertEquals(null, bomb.read("a", 1_000_000))
        assertEquals(1_000, bomb.read("a", 1_000, cut = true)!!.size)
    }

    @Test fun damagedBooksNeverCrash() {
        val good = zip(book)
        val random = Random(1)
        repeat(3_000) {
            val bad = good.copyOf(if (it % 4 == 0) random.nextInt(1, good.size) else good.size)
            repeat(random.nextInt(1, 12)) { bad[random.nextInt(bad.size)] = random.nextInt().toByte() }
            try {
                read(bad)
            } catch (_: IOException) {
                // the only way it may fail
            }
        }
    }

    @Test fun leavesTheArchiveInNoWay() {
        val outside = book + ("OEBPS/text/one.xhtml" to page("<img src=\"../../../../etc/pic\"/><img src=\"file:///pic\"/><img src=\"//example.org/pic\"/><p>x</p>"))
        assertTrue(read(outside).blocks.take(1).all { it.kind == BlockKind.Paragraph })
    }
}
