package com.tessellators.reader.outline

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfOutlineParserTest {

    private fun parse(bytes: ByteArray) = PdfOutlineParser(ArraySource(bytes)).run { parse().also { links(); images() } }
    private fun links(bytes: ByteArray) = PdfOutlineParser(ArraySource(bytes)).links()

    /** Object number to body. Two nested outline entries, three pages in a nested page tree. */
    private val objects = mapOf(
        1 to "<< /Type /Catalog /Pages 2 0 R /Outlines 7 0 R /Names << /Dests 11 0 R >> >>",
        2 to "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 3 >>",
        3 to "<< /Type /Page /Parent 2 0 R >>",
        4 to "<< /Type /Pages /Kids [5 0 R 6 0 R] /Count 2 /Parent 2 0 R >>",
        5 to "<< /Type /Page /Parent 4 0 R >>",
        6 to "<< /Type /Page /Parent 4 0 R >>",
        7 to "<< /First 8 0 R /Last 10 0 R /Count 2 >>",
        8 to "<< /Title (One \\(1\\)) /Dest [3 0 R /Fit] /First 9 0 R /Last 9 0 R /Next 10 0 R >>",
        9 to "<< /Title <FEFF00DC0062> /A << /S /GoTo /D (sec) >> >>",
        10 to "<< /Title (Three) /Dest [2 /XYZ 0 700 0] /Prev 8 0 R >>",
        11 to "<< /Names [(sec) << /D [5 0 R /Fit] >>] >>",
    )
    private val expected = listOf(OutlineItem("One (1)", 0, 0), OutlineItem("Üb", 1, 1), OutlineItem("Three", 0, 2))

    private fun classic(objects: Map<Int, String> = this.objects, prefix: String = "", trailerExtra: String = ""): ByteArray {
        val sb = StringBuilder("%PDF-1.7\n")
        val offsets = objects.mapValues { (n, body) -> sb.length.also { sb.append("$n 0 obj\n$body\nendobj\n") } }
        val xref = sb.length
        sb.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        for (n in 1..objects.size) sb.append("%010d 00000 n \n".format(offsets[n] ?: 0))
        sb.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R $trailerExtra >>\nstartxref\n$xref\n%%EOF")
        return (prefix + sb).toByteArray(Charsets.ISO_8859_1)
    }

    /** PDF 1.5 layout: every object in a compressed object stream, found through an xref stream. */
    private fun compressed(): ByteArray {
        val out = ByteArrayOutputStream()
        fun write(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        write("%PDF-1.5\n")
        val bodies = StringBuilder()
        val header = StringBuilder()
        for ((n, body) in objects) { header.append("$n ${bodies.length} "); bodies.append(body).append('\n') }
        val streamOffset = out.size()
        val packed = deflate("$header$bodies".toByteArray(Charsets.ISO_8859_1))
        write("12 0 obj\n<< /Type /ObjStm /N ${objects.size} /First ${header.length} /Filter /FlateDecode /Length ${packed.size} >>\nstream\r\n")
        out.write(packed)
        write("\nendstream\nendobj\n")
        val xrefOffset = out.size()
        val rows = ArrayList<ByteArray>()
        fun row(type: Int, a: Int, b: Int) { rows += byteArrayOf(type.toByte(), (a shr 8).toByte(), a.toByte(), b.toByte()) }
        row(0, 0, 0)
        objects.keys.forEachIndexed { i, _ -> row(2, 12, i) }
        row(1, streamOffset, 0)
        row(1, xrefOffset, 0)
        val predicted = ByteArrayOutputStream() // PNG "up" predictor, as real writers use
        rows.forEachIndexed { r, bytes ->
            predicted.write(2)
            bytes.forEachIndexed { i, v -> predicted.write(v - (if (r > 0) rows[r - 1][i].toInt() else 0)) }
        }
        val data = deflate(predicted.toByteArray())
        write("13 0 obj\n<< /Type /XRef /Size 14 /Root 1 0 R /W [1 2 1] /Filter /FlateDecode /DecodeParms << /Predictor 12 /Columns 4 >> /Length ${data.size} >>\nstream\n")
        out.write(data)
        write("\nendstream\nendobj\nstartxref\n$xrefOffset\n%%EOF")
        return out.toByteArray()
    }

    private fun deflate(data: ByteArray): ByteArray = Deflater().run {
        setInput(data); finish()
        val buffer = ByteArray(data.size + 100)
        buffer.copyOf(deflate(buffer)).also { end() }
    }

    @Test fun readsClassicLayout() = assertEquals(expected, parse(classic()))

    @Test fun readsCompressedLayout() = assertEquals(expected, parse(compressed()))

    @Test fun toleratesJunkBeforeTheHeader() = assertEquals(expected, parse(classic(prefix = "junk\n")))

    @Test fun readsLinksWithTheirAreas() {
        fun link(rect: String, target: String) = "<< /Subtype /Link /Rect [$rect] $target >>"
        val linked = objects + mapOf(
            2 to "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 3 /MediaBox [0 0 600 800] >>",
            3 to "<< /Type /Page /Annots [" +
                link("10 700 50 720", "/Dest [6 0 R /XYZ 0 750 0]") + link("50 620 10 600", "/A << /S /GoTo /D (sec) >>") +
                link("0 0 9 9", "/A << /S /URI /URI (https://a.b) >>") + "<< /Subtype /Text /Rect [0 0 9 9] >>] >>",
            5 to "<< /Type /Page /Rotate 90 /Annots [" + link("10 700 50 720", "/Dest [0 /FitH 790]") + "] >>",
            6 to "<< /Type /Page /CropBox [0 100 600 780] /Annots [" + link("10 700 50 720", "/Dest [99 0 R /Fit]") + "] >>",
        )
        assertEquals(
            listOf(
                PageLink(0, listOf(10f, 80f, 50f, 100f), target = 2, targetY = 30f),
                PageLink(0, listOf(10f, 180f, 50f, 200f), target = 1, targetY = 0f),
                PageLink(1, listOf(700f, 10f, 720f, 50f), target = 0, targetY = 10f),
            ),
            links(classic(linked)),
        )
    }

    /** Page 1 draws images in many ways, page 2 has none, page 3 is rotated. */
    private fun withImages(): Map<Int, String> {
        fun stream(dict: String, data: String) = "<< $dict /Length ${data.length} >>\nstream\n$data\nendstream"
        val instructions = """
            q 200 0 0 100 50 600 cm /Pic Do Q                     % plain
            /P <</MCID 0>> BDC BT (a \) Do) Tj [(x) -20 (y)] TJ ET EMC
            q 10 0 0 10 0 0 cm /Pic Do Q                          % too small
            q .7 .7 -.7 .7 300 300 cm 100 0 0 100 0 0 cm /Pic Do Q % rotated
            q 100 400 80 60 re W n 300 0 0 300 50 300 cm /Pic Do Q % cropped by a rectangle
            q 0 0 m 100 100 l 50 300 l h W n 300 0 0 300 0 0 cm /Pic Do Q % cropped by a triangle
            q 1 0 0 1 400 100 cm /Form Do Q
            BI /W 1 /H 1 ID EIx q Q EI
            q 100 0 0 100 0 0 cm /Mask Do Q
            0 -50 50 0 500 760 cm /Pic Do                         % upright after a quarter turn
        """
        val image = stream("/Subtype /Image /Width 1 /Height 1", "x")
        return objects + mapOf(
            2 to "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 3 /MediaBox [0 0 600 800] /Resources << /XObject << /Pic 12 0 R /Form 13 0 R /Mask 14 0 R >> >> >>",
            3 to "<< /Type /Page /Contents [15 0 R] >>",
            5 to "<< /Type /Page /Resources << >> /Contents 15 0 R >>",
            6 to "<< /Type /Page /Rotate 90 /Contents 16 0 R >>",
            12 to image,
            13 to stream("/Subtype /Form /Matrix [2 0 0 2 0 0] /Resources << /XObject << /Inner 12 0 R /Self 13 0 R >> >>", "q 40 0 0 40 5 5 cm /Inner Do Q"),
            14 to stream("/Subtype /Image /ImageMask true", "x"),
            15 to stream("", instructions),
            16 to stream("", "200 0 0 100 50 600 cm /Pic Do"),
        )
    }

    @Test fun findsWhereImagesAreDrawn() = assertEquals(
        listOf(
            PageImage(0, listOf(50f, 100f, 250f, 200f)),
            PageImage(0, listOf(100f, 340f, 180f, 400f)),
            PageImage(0, listOf(410f, 610f, 490f, 690f)),
            PageImage(0, listOf(500f, 40f, 550f, 90f)),
            PageImage(2, listOf(600f, 50f, 700f, 250f)),
        ),
        PdfOutlineParser(ArraySource(classic(withImages()))).images(),
    )

    /** Written by ReportLab, which packs its pages as text (ASCII85). */
    @Test fun findsImagesInTextEncodedPages() {
        val photo = listOf(80f, 80f, 320f, 240f)
        val chart = listOf(80f, 310f, 320f, 430f)
        val found = PdfOutlineParser(ArraySource(File("src/androidTest/assets/photos.pdf").readBytes())).images()
        assertEquals(listOf(0 to photo, 0 to chart, 1 to photo, 1 to chart), found.map { i -> i.page to i.area.map { Math.round(it).toFloat() } })
    }

    @Test fun formsThatContainThemselvesEnd() {
        val form = "/Self Do /Self Do /Self Do"
        val endless = withImages() + (13 to "<< /Subtype /Form /Resources << /XObject << /Self 13 0 R /Pic 12 0 R >> >> /Length ${form.length} >>\nstream\n$form\nendstream")
        assertEquals(4, PdfOutlineParser(ArraySource(classic(endless))).images().size)
    }

    @Test fun noOutlineIsEmpty() =
        assertTrue(parse(classic(objects + (1 to "<< /Type /Catalog /Pages 2 0 R >>"))).isEmpty())

    @Test fun encryptedIsEmpty() = assertTrue(parse(classic(trailerExtra = "/Encrypt 3 0 R")).isEmpty())

    @Test fun cyclesEnd() {
        val cyclic = objects +
            (10 to "<< /Title (Three) /Dest [2 /Fit] /Next 8 0 R /First 8 0 R >>") +
            (4 to "<< /Type /Pages /Kids [2 0 R 4 0 R 5 0 R] >>") +
            (11 to "<< /Kids [11 0 R] /Names [(sec) 11 0 R] >>")
        assertEquals(3, parse(classic(cyclic)).size)
    }

    @Test fun notAPdfIsEmpty() {
        assertTrue(parse(ByteArray(0)).isEmpty())
        assertTrue(parse("hello".toByteArray()).isEmpty())
        assertTrue(parse(ByteArray(5000) { '['.code.toByte() }).isEmpty())
    }

    @Test fun damagedFilesNeverThrow() {
        val random = Random(1)
        for (original in listOf(classic(), compressed(), classic(withImages()))) {
            for (cut in original.indices step 7) parse(original.copyOf(cut))
            repeat(3000) {
                val copy = original.copyOf()
                repeat(1 + random.nextInt(6)) { copy[random.nextInt(copy.size)] = random.nextInt().toByte() }
                parse(copy)
            }
        }
    }

    @Test fun endlessOutlineEnds() {
        // Every entry leads back to the first one, next to it and below it.
        val looped = objects + mapOf(
            8 to "<< /Title (One) /Dest [3 0 R /Fit] /First 9 0 R /Next 10 0 R >>",
            9 to "<< /Title (Two) /Dest [3 0 R /Fit] /First 8 0 R /Next 9 0 R >>",
            10 to "<< /Title (Three) /Dest [3 0 R /Fit] /First 7 0 R /Next 8 0 R >>",
        )
        assertEquals(listOf("One", "Two", "Three"), parse(classic(looped)).map { it.title })
    }

    @Test fun stopsWhenTheTimeIsUp() {
        // Many pages share one long list of annotations, each of which has to be looked at.
        val pages = (0 until 3_000).joinToString(" ") { "${it + 4} 0 R" }
        val shared = mapOf(
            1 to "<< /Type /Catalog /Pages 2 0 R >>",
            2 to "<< /Type /Pages /Kids [$pages] /Count 3000 /MediaBox [0 0 100 100] >>",
            3 to "[" + "<< /Subtype /Text >> ".repeat(20_000) + "]",
        ) + (0 until 3_000).associate { it + 4 to "<< /Type /Page /Parent 2 0 R /Annots 3 0 R >>" }
        val bytes = classic(shared)
        val start = System.nanoTime()
        PdfOutlineParser(ArraySource(bytes), limitMs = 300).run { parse(); links(); images() }
        val took = (System.nanoTime() - start) / 1_000_000
        assertTrue("took $took ms", took < 3_000)
    }
}
