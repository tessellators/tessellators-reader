package com.tessellators.reader.text

import com.tessellators.reader.outline.OutlineItem
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import org.commonmark.ext.footnotes.FootnotesExtension
import org.commonmark.ext.gfm.alerts.AlertsExtension
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer

/**
 * Markdown as GitHub understands it. The library turns it into HTML, which takes the same way as the pages of a book,
 * so that HTML inside a Markdown file is read by the same rules.
 */
object Markdown {
    private val extensions = listOf(
        TablesExtension.create(), StrikethroughExtension.create(), TaskListItemsExtension.create(),
        FootnotesExtension.create(), AlertsExtension.create(),
    )

    fun parse(source: String): TextDocument {
        val html = HtmlRenderer.builder().extensions(extensions).build()
            .render(Parser.builder().extensions(extensions).build().parse(withoutFrontMatter(source)))
        val reader = HtmlToBlocks(showMissingPictures = true, findAddresses = true)
        reader.add(html)
        val blocks = reader.finish()
        val places = reader.places
        val used = HashMap<String, Int>()
        blocks.forEachIndexed { i, b ->
            if (b.kind == BlockKind.Heading) {
                val slug = slug(b.texts[0].text)
                val times = used.merge(slug, 1, Int::plus)!! - 1
                places.putIfAbsent(if (times == 0) slug else "$slug-$times", i)
            }
        }
        return TextDocument(null, blocks.map { it.linked { to -> inside(to, places) } }, outlineOf(blocks))
    }

    private fun inside(target: String, places: Map<String, Int>): String? {
        if (!target.startsWith("#")) return target
        val name = decodePercent(target.drop(1))
        return (places[name] ?: places[name.lowercase()])?.let { "#$it" }
    }

    /** Names of headings as GitHub makes them, because links in the file rely on them. */
    fun slug(heading: String) = heading.trim().lowercase()
        .filter { it.isLetterOrDigit() || it == '-' || it == '_' || it == ' ' || it.category in MARKS }
        .replace(' ', '-')

    private val MARKS = setOf(CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK)

    /** Settings for other programs between two lines of dashes at the very start. */
    private fun withoutFrontMatter(source: String): String {
        if (!source.startsWith("---")) return source
        val lines = source.lineSequence().take(MAX_FRONT_MATTER).toList()
        if (lines[0].trimEnd() != "---" || lines.getOrNull(1)?.let(KEY::containsMatchIn) != true) return source
        val end = lines.drop(1).indexOfFirst { it.trimEnd() == "---" || it.trimEnd() == "..." }
        return if (end < 0) source else source.split('\n', limit = end + 3).getOrElse(end + 2) { "" }
    }

    private const val MAX_FRONT_MATTER = 300
    private val KEY = Regex("^[\\w -]{1,60}:")

    /** UTF-8 or UTF-16 with a mark, otherwise UTF-8, and for files from old Windows programs their code page. */
    fun decode(bytes: ByteArray): String? {
        fun mark(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it] == b[it].toByte() }
        return when {
            mark(0xEF, 0xBB, 0xBF) -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            mark(0xFF, 0xFE) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            mark(0xFE, 0xFF) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            bytes.take(8_000).any { it == 0.toByte() } -> null // not a text
            else -> try {
                Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: CharacterCodingException) {
                String(bytes, Charset.forName("windows-1252"))
            }
        }
    }
}

/** Contents from the headings, for files that bring none of their own. */
internal fun outlineOf(blocks: List<Block>): List<OutlineItem> {
    val headings = blocks.withIndex().filter { it.value.kind == BlockKind.Heading }
    val top = headings.minOfOrNull { it.value.level } ?: return emptyList()
    return headings.take(MAX_OUTLINE).map { (i, b) -> OutlineItem(b.texts[0].text.replace('\n', ' ').take(300), b.level - top, i) }
}

internal const val MAX_OUTLINE = 20_000

/** Replaces the targets of links. A link without one becomes plain text. */
internal fun Block.linked(to: (String) -> String?): Block {
    if (texts.none { t -> t.spans.any { it.style == SpanStyle.Link } }) return this
    return copy(texts = texts.map { t ->
        t.copy(spans = t.spans.mapNotNull { s ->
            if (s.style != SpanStyle.Link) s else to(s.target.orEmpty())?.let { s.copy(target = it) }
        })
    })
}

internal fun decodePercent(s: String): String {
    if ('%' !in s) return s
    val out = java.io.ByteArrayOutputStream()
    var i = 0
    while (i < s.length) {
        val hex = if (s[i] == '%' && i + 2 < s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
        if (hex != null) {
            out.write(hex)
            i += 3
        } else {
            val end = if (s[i].isHighSurrogate() && i + 1 < s.length) i + 2 else i + 1
            out.write(s.substring(i, end).toByteArray())
            i = end
        }
    }
    return out.toByteArray().toString(Charsets.UTF_8)
}
