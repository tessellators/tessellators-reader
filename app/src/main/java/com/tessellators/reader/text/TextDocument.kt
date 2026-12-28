package com.tessellators.reader.text

import com.tessellators.reader.outline.OutlineItem
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

enum class SpanStyle { Bold, Italic, Underline, Strike, Code, Mark, Super, Sub, Link }

/** [target] is only set for links: "#12" is block 12 of the same document, everything else an address. */
data class Span(val start: Int, val end: Int, val style: SpanStyle, val target: String? = null)

data class RichText(val text: String, val spans: List<Span> = emptyList())

enum class BlockKind { Paragraph, Heading, Code, Rule, Table, Image, AlertTitle }

enum class Alignment { Start, Center, End }

/** A picture inside the file. [name] is null when the file only points to one somewhere else. Sizes are in pixels. */
data class Picture(val name: String?, val width: Int = 0, val height: Int = 0)

/**
 * One piece of a document, small enough to be drawn on its own. Text is already plain: nothing in here can run,
 * load or refer to a style.
 */
data class Block(
    val kind: BlockKind,
    /** One text, or for tables all cells row by row. For pictures, the description. */
    val texts: List<RichText>,
    /** Headings: 1 to 6. Tables: the number of columns. Alert titles: which of [ALERTS]. */
    val level: Int = 0,
    /** From the outside in: [QUOTE], a negative number for an alert, or the width of a list marker in characters. */
    val nest: List<Int> = emptyList(),
    /** Bullet, number or [TODO] / [DONE] of a list item, on its first block only. */
    val marker: String? = null,
    /** Belongs closely to the block before it, such as the items of a simple list. */
    val tight: Boolean = false,
    /** The first block of a chapter. */
    val chapter: Boolean = false,
    /** One for the text, or one for each column of a table. */
    val align: List<Alignment> = emptyList(),
    /** Tables: the first row is a header. */
    val header: Boolean = false,
    val picture: Picture? = null,
) {
    companion object {
        const val QUOTE = 0
        const val TODO = "\u2610"
        const val DONE = "\u2611"
        val ALERTS = listOf("note", "tip", "important", "warning", "caution")
    }
}

/** [OutlineItem.page] is the number of a block here. */
data class TextDocument(
    val title: String?,
    val blocks: List<Block>,
    val outline: List<OutlineItem>,
    /** Name of the cover picture inside the file. */
    val cover: String? = null,
)

/**
 * Carries a document out of the isolated process. The reading side trusts nothing: every number is checked, so
 * even a taken-over parser can only deliver text.
 */
object TextCodec {
    private const val MAX_BLOCKS = 400_000
    private const val MAX_STRING = 4_000_000
    private const val MAX_TOTAL = 80_000_000L

    fun write(doc: TextDocument, out: DataOutputStream) = with(out) {
        text(doc.title)
        text(doc.cover)
        writeInt(doc.blocks.size)
        for (b in doc.blocks) {
            writeByte(b.kind.ordinal)
            writeInt(b.level)
            writeByte((if (b.tight) 1 else 0) or (if (b.chapter) 2 else 0) or (if (b.header) 4 else 0))
            text(b.marker)
            writeInt(b.nest.size)
            b.nest.forEach(::writeInt)
            writeInt(b.align.size)
            b.align.forEach { writeByte(it.ordinal) }
            writeBoolean(b.picture != null)
            b.picture?.let { text(it.name); writeInt(it.width); writeInt(it.height) }
            writeInt(b.texts.size)
            for (t in b.texts) {
                text(t.text)
                writeInt(t.spans.size)
                t.spans.forEach { writeInt(it.start); writeInt(it.end); writeByte(it.style.ordinal); text(it.target) }
            }
        }
        writeInt(doc.outline.size)
        doc.outline.forEach { text(it.title); writeInt(it.level); writeInt(it.page) }
        flush()
    }

    private fun DataOutputStream.text(s: String?) {
        if (s == null) return writeInt(-1)
        val bytes = s.toByteArray()
        writeInt(bytes.size)
        write(bytes)
    }

    fun read(input: DataInputStream): TextDocument = Reader(input).document()

    private class Reader(private val input: DataInputStream) {
        private var budget = MAX_TOTAL

        private fun spend(bytes: Int) {
            budget -= bytes
            if (budget < 0) throw IOException("Too much text")
        }

        private fun count(max: Int): Int {
            spend(4)
            return input.readInt().also { if (it !in 0..max) throw IOException("Bad count $it") }
        }

        private fun text(): String? {
            val size = input.readInt()
            if (size == -1) return null
            if (size !in 0..MAX_STRING) throw IOException("Bad text")
            spend(size + 4)
            return String(ByteArray(size).also(input::readFully))
        }

        private inline fun <reified T : Enum<T>> pick(): T =
            enumValues<T>().getOrNull(input.readByte().toInt()) ?: throw IOException("Bad kind")

        private fun rich(): RichText {
            val text = text() ?: throw IOException("No text")
            val spans = List(count(MAX_BLOCKS)) {
                spend(17)
                val start = input.readInt()
                val end = input.readInt()
                if (start < 0 || end <= start || end > text.length) throw IOException("Bad span")
                Span(start, end, pick<SpanStyle>(), text())
            }
            return RichText(text, spans)
        }

        private fun block(): Block {
            spend(40)
            val kind = pick<BlockKind>()
            val level = input.readInt()
            val flags = input.readByte().toInt()
            val marker = text()
            val nest = List(count(1_000)) { input.readInt().also { if (it !in -Block.ALERTS.size..20) throw IOException("Bad nesting") } }
            val align = List(count(1_000)) { pick<Alignment>() }
            val picture = if (input.readBoolean()) Picture(text(), count(MAX_SIDE), count(MAX_SIDE)) else null
            val texts = List(count(MAX_BLOCKS)) { rich() }
            val valid = when (kind) {
                BlockKind.Heading -> level in 1..6 && texts.size == 1
                BlockKind.Table -> level > 0 && texts.isNotEmpty() && texts.size % level == 0 && align.size == level
                BlockKind.AlertTitle -> level in Block.ALERTS.indices
                BlockKind.Image -> picture != null && texts.size == 1
                BlockKind.Rule -> true
                BlockKind.Paragraph, BlockKind.Code -> texts.size == 1
            }
            if (!valid) throw IOException("Bad block")
            return Block(kind, texts, level, nest, marker, flags and 1 != 0, flags and 2 != 0, align, flags and 4 != 0, picture)
        }

        fun document(): TextDocument {
            val title = text()
            val cover = text()
            val blocks = List(count(MAX_BLOCKS)) { block() }
            val outline = List(count(MAX_BLOCKS)) {
                OutlineItem(text().orEmpty(), count(100), input.readInt().also { if (it !in -1 until blocks.size) throw IOException("Bad target") })
            }
            return TextDocument(title, blocks, outline, cover)
        }
    }

    private const val MAX_SIDE = 100_000
}
