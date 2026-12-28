package com.tessellators.reader.text

import com.tessellators.reader.outline.ByteSource
import com.tessellators.reader.outline.OutlineItem
import java.io.IOException
import java.nio.charset.Charset

/** The book is encrypted for the programs of one shop. */
class ProtectedBookException : IOException("Copy protection")

/**
 * Reads the text, the contents and the names of the pictures of an EPUB book. Only files inside the archive are
 * looked at; addresses of anything else are either links to show or ignored.
 *
 * @param sizeOf width and height of a picture from its first bytes, or null if it cannot be shown
 */
class Epub(source: ByteSource, private val sizeOf: (ByteArray) -> Pair<Int, Int>?) {
    private val zip = Zip(source)
    private val pictures = HashMap<String, Picture?>()
    private val sheets = HashMap<String, String>()
    private var budget = MAX_TEXT

    private class Item(val path: String, val type: String, val properties: List<String>)

    fun parse(): TextDocument {
        refuseEncrypted()
        val packagePath = text("META-INF/container.xml")
            ?.let { xml -> Tokens(xml).asSequence().filterIsInstance<Token.Start>().firstOrNull { it.name == "rootfile" } }
            ?.attributes?.get("full-path")?.let(zip::find)
            ?: zip.names.firstOrNull { it.endsWith(".opf", ignoreCase = true) }
            ?: throw IOException("No book in it")

        val items = LinkedHashMap<String, Item>()
        val spine = ArrayList<String>()
        var ncx: String? = null
        var coverId: String? = null
        val title = StringBuilder()
        var titles = 0
        var inTitle = false
        for (token in Tokens(text(packagePath) ?: throw IOException("No package file"))) when (token) {
            is Token.Start -> when (token.name) {
                "item" -> token.attributes["id"]?.let { id ->
                    items[id] = Item(
                        resolve(packagePath, token.attributes["href"].orEmpty()),
                        token.attributes["media-type"].orEmpty().lowercase(),
                        token.attributes["properties"].orEmpty().split(' '),
                    )
                }
                "itemref" -> token.attributes["idref"]?.let { spine += it }
                "spine" -> ncx = token.attributes["toc"]
                "meta" -> if (token.attributes["name"] == "cover") coverId = token.attributes["content"]
                "title" -> inTitle = !token.closed && titles++ == 0
            }
            is Token.End -> if (token.name == "title") inTitle = false
            is Token.Text -> if (inTitle) title.append(token.text)
        }

        var current = ""
        val css = HashMap<List<String>, Css>()
        val places = HashMap<String, Int>()
        val blocks = ArrayList<Block>()
        for (item in spine.distinct().mapNotNull(items::get).take(MAX_CHAPTERS)) {
            current = item.path
            if (item.type.startsWith("image/")) {
                places.putIfAbsent(current, blocks.size)
                picture(current)?.let { blocks += Block(BlockKind.Image, listOf(RichText("")), chapter = true, picture = it) }
                continue
            }
            val page = text(current) ?: continue
            val sheetPaths = sheetsOf(page, current)
            val reader = HtmlToBlocks(
                css = css.getOrPut(sheetPaths) { Css().apply { sheetPaths.forEach { add(sheet(it)) } } },
                pictureOf = { address -> if (isOutside(address)) null else picture(resolve(current, address)) },
                linkOf = { address -> if (isOutside(address)) address else "$INSIDE${resolve(current, address, fragment = true)}" },
            )
            reader.startChapter("")
            reader.add(page)
            val first = blocks.size
            blocks += reader.finish()
            if (blocks.size > MAX_BLOCKS) throw IOException("Too long")
            reader.places.forEach { (id, at) -> places.putIfAbsent(if (id.isEmpty()) current else "$current#$id", first + at) }
        }
        if (blocks.isEmpty()) throw IOException("Nothing to read")

        /** A place that is missing leads to the start of its chapter. */
        fun blockAt(place: String): Int? = (places[place] ?: places[place.substringBefore('#')])?.takeIf { it < blocks.size }

        val contents = items.values.firstOrNull { "nav" in it.properties }?.let(::navigation).orEmpty()
            .ifEmpty { (items[ncx] ?: items.values.firstOrNull { it.type == NCX })?.let(::ncx).orEmpty() }
            .take(MAX_OUTLINE)
            .map { (name, level, place) -> OutlineItem(name, level, place?.let(::blockAt) ?: -1) }
        val cover = items.values.firstOrNull { "cover-image" in it.properties }
            ?: items[coverId]?.takeIf { it.type.startsWith("image/") }
        return TextDocument(
            title = title.toString().replace(SPACES, " ").trim().take(300).ifEmpty { null },
            blocks = blocks.map { b ->
                b.linked { to -> if (to.startsWith(INSIDE)) blockAt(to.removePrefix(INSIDE))?.let { "#$it" } else to }
            },
            outline = contents.takeIf { c -> c.any { it.page >= 0 } } ?: outlineOf(blocks),
            cover = (cover?.path?.let(::picture) ?: blocks.take(COVER_WITHIN).firstNotNullOfOrNull { it.picture })?.name,
        )
    }

    /** Fonts may be scrambled in an open book. Anything else that is encrypted needs a key that only the shop has. */
    private fun refuseEncrypted() {
        val xml = text("META-INF/encryption.xml") ?: return
        var method = ""
        for (tag in Tokens(xml).asSequence().filterIsInstance<Token.Start>()) when (tag.name) {
            "encrypteddata" -> method = ""
            "encryptionmethod" -> if (method.isEmpty()) method = tag.attributes["algorithm"].orEmpty()
            "cipherreference" -> if (method !in FONT_METHODS) throw ProtectedBookException()
        }
    }

    // ---- Files --------------------------------------------------------------------------------

    private fun text(path: String): String? {
        val bytes = zip.read(path, MAX_FILE) ?: return null
        budget -= bytes.size
        if (budget < 0) throw IOException("Too much text")
        fun mark(a: Int, b: Int) = bytes.size > 1 && bytes[0] == a.toByte() && bytes[1] == b.toByte()
        if (mark(0xFF, 0xFE)) return String(bytes, Charsets.UTF_16LE)
        if (mark(0xFE, 0xFF)) return String(bytes, Charsets.UTF_16BE)
        val start = String(bytes, 0, minOf(200, bytes.size), Charsets.ISO_8859_1)
        val named = ENCODING.find(start)?.groupValues?.get(1)
        val charset = try {
            if (named == null) Charsets.UTF_8 else Charset.forName(named)
        } catch (_: IllegalArgumentException) {
            Charsets.UTF_8
        }
        return String(bytes, charset).removePrefix("\uFEFF")
    }

    private fun sheetsOf(page: String, path: String): List<String> {
        val head = page.substring(0, page.indexOf("<body", ignoreCase = true).let { if (it < 0) minOf(page.length, 20_000) else it })
        return Tokens(head).asSequence().filterIsInstance<Token.Start>()
            .filter { it.name == "link" && it.attributes["rel"].orEmpty().contains("stylesheet", ignoreCase = true) }
            .mapNotNull { it.attributes["href"] }.filterNot(::isOutside).map { resolve(path, it) }.take(20).toList()
    }

    private fun sheet(path: String) = sheets.getOrPut(path) { zip.read(path, MAX_SHEET)?.let { String(it) }.orEmpty() }

    private fun picture(path: String): Picture? = pictures.getOrPut(path) {
        val name = zip.find(path) ?: return@getOrPut null
        // The size is known early on, except behind large embedded previews.
        val size = zip.read(name, 64 * 1024, cut = true)?.let(sizeOf) ?: zip.read(name, MAX_PICTURE)?.let(sizeOf)
        size?.let { (w, h) -> if (w in 1..MAX_SIDE && h in 1..MAX_SIDE) Picture(name, w, h) else null }
    }

    private fun isOutside(address: String) = OUTSIDE.containsMatchIn(address)

    private fun resolve(base: String, address: String, fragment: Boolean = false): String {
        val place = if (fragment && '#' in address) "#" + decodePercent(address.substringAfter('#')) else ""
        val relative = decodePercent(address.substringBefore('#').substringBefore('?'))
        if (relative.isEmpty()) return base + place
        val parts = ArrayList<String>()
        val full = if (relative.startsWith("/")) relative else base.substringBeforeLast('/', "") + "/" + relative
        for (part in full.split('/')) when (part) {
            "", "." -> Unit
            ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
            else -> parts += part
        }
        return parts.joinToString("/") + place
    }

    // ---- Contents -----------------------------------------------------------------------------

    private fun navigation(item: Item): List<Triple<String, Int, String?>> {
        val found = ArrayList<Triple<String, Int, String?>>()
        var inside = false
        var depth = 0
        var place: String? = null
        var name: StringBuilder? = null
        for (token in Tokens(text(item.path) ?: return found)) when (token) {
            is Token.Start -> when (token.name) {
                "nav" -> inside = token.attributes["type"].let { it == null || "toc" in it.split(' ') } && found.isEmpty()
                "ol" -> if (inside) depth++
                "a", "span" -> if (inside && name == null) {
                    name = StringBuilder()
                    place = token.attributes["href"]?.let { resolve(item.path, it, fragment = true) }
                }
            }
            is Token.Text -> name?.append(token.text)
            is Token.End -> when (token.name) {
                "nav" -> inside = false
                "ol" -> if (inside) depth--
                "a", "span" -> {
                    val text = name?.replace(SPACES, " ")?.trim().orEmpty()
                    if (text.isNotEmpty() && (token.name == "a" || place == null)) found += Triple(text.take(300), (depth - 1).coerceIn(0, 20), place)
                    if (token.name == "a" || place == null) name = null
                }
            }
        }
        return found
    }

    private fun ncx(item: Item): List<Triple<String, Int, String?>> {
        val found = ArrayList<Triple<String, Int, String?>>()
        var depth = 0
        var inPoint = false
        var name: StringBuilder? = null
        for (token in Tokens(text(item.path) ?: return found)) when (token) {
            is Token.Start -> when (token.name) {
                "navpoint" -> { depth++; inPoint = true; name = StringBuilder() }
                "content" -> if (inPoint) {
                    val text = name?.replace(SPACES, " ")?.trim().orEmpty()
                    val place = token.attributes["src"]?.let { resolve(item.path, it, fragment = true) }
                    if (text.isNotEmpty()) found += Triple(text.take(300), (depth - 1).coerceIn(0, 20), place)
                    inPoint = false
                }
            }
            is Token.Text -> if (inPoint) name?.append(token.text)
            is Token.End -> if (token.name == "navpoint") depth--
        }
        return found
    }

    companion object {
        const val MAX_PICTURE = 40_000_000
        private const val MAX_FILE = 20_000_000
        private const val MAX_SHEET = 1_000_000
        private const val MAX_TEXT = 60_000_000L
        private const val MAX_BLOCKS = 350_000
        private const val MAX_CHAPTERS = 10_000
        private const val MAX_SIDE = 60_000
        private const val COVER_WITHIN = 5
        private const val INSIDE = "inside:"
        private const val NCX = "application/x-dtbncx+xml"
        private val SPACES = Regex("\\s+")
        private val OUTSIDE = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*:|//)")
        private val ENCODING = Regex("encoding\\s*=\\s*[\"']([\\w-]+)[\"']")
        private val FONT_METHODS = setOf("http://www.idpf.org/2008/embedding", "http://ns.adobe.com/pdf/enc#RC")
    }
}
