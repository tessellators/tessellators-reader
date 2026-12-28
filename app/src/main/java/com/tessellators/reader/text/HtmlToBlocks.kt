package com.tessellators.reader.text

/**
 * Turns markup into plain blocks. Everything that is not text, structure or a picture inside the file is left out:
 * scripts, forms, media, embedded pages and styles.
 *
 * @param pictureOf the picture for an address, or null if the file does not contain it
 * @param linkOf the target to store for an address, or null to keep only the text
 */
class HtmlToBlocks(
    private val css: Css = Css(),
    private val pictureOf: (String) -> Picture? = { null },
    private val linkOf: (String) -> String? = { it },
    /** Shows where a picture is missing. Books use this for decoration, so there it would only be noise. */
    private val showMissingPictures: Boolean = false,
    /** Makes links of addresses that are written out, as Markdown readers do. */
    private val findAddresses: Boolean = false,
) {
    val blocks = ArrayList<Block>()

    /** Named places: number of the block that comes next. */
    val places = HashMap<String, Int>()

    /** Levels of nesting are shared, because the width of a list's markers is only known at its end. */
    private class Level(var width: Int)
    private class Draft(val block: Block, val nest: List<Level>)

    private class Items(val ordered: Boolean, var number: Int, val level: Level)

    private class Element(val name: String) {
        val styles = ArrayList<SpanStyle>()
        var level: Level? = null
        var items: Items? = null
        var hidden = false
        var align: Alignment? = null
        var heading = 0
        var block = false
        var code = false
        var alertTitle = -1
    }

    private class Table {
        val rows = ArrayList<List<RichText>>()
        var row: ArrayList<RichText>? = null
        var inCell = false
        var header = false
        val align = ArrayList<Alignment>()
        val pictures = ArrayList<Pair<Picture, String>>()
        var cells = 0
        /** Tables in tables are read as text of their cell. */
        var inner = 0
    }

    private val drafts = ArrayList<Draft>()
    private val stack = ArrayList<Element>()
    private val nest = ArrayList<Level>()
    private val lists = ArrayList<Items>()
    private val waitingPlaces = ArrayList<String>()
    private var marker: String? = null
    private var hidden = 0
    private var table: Table? = null
    private var chapter = false
    /** The next item is the first of a list that is not inside another one. */
    private var startsList = false
    private var alert = 0

    private class Open(val style: SpanStyle, val target: String?, var start: Int)
    private val text = StringBuilder()
    private val spans = ArrayList<Span>()
    private val open = ArrayList<Open>()

    // ---- Input --------------------------------------------------------------------------------

    fun add(markup: String) {
        for (token in Tokens(markup)) when (token) {
            is Token.Start -> start(token)
            is Token.End -> end(token.name)
            is Token.Text -> if (hidden == 0) text(token.text)
        }
    }

    /** The next block starts a chapter, and [place] leads to it. */
    fun startChapter(place: String) {
        closeAll()
        chapter = true
        waitingPlaces += place
    }

    fun picture(picture: Picture, description: String) = emit(
        Block(BlockKind.Image, listOf(RichText(description)), picture = picture)
    )

    fun finish(): List<Block> {
        closeAll()
        // Places after the last block lead to the end.
        waitingPlaces.forEach { places.putIfAbsent(it, maxOf(0, drafts.size - 1)) }
        drafts.mapTo(blocks) { d -> d.block.copy(nest = d.nest.map { it.width }) }
        drafts.clear()
        return blocks
    }

    /** So far. Counts while the document is still being read. */
    val size get() = drafts.size

    private fun closeAll() {
        while (stack.isNotEmpty()) pop()
        endTable()
        flush()
        open.clear()
        lists.clear()
        nest.clear()
        marker = null
        hidden = 0
    }

    // ---- Tags ---------------------------------------------------------------------------------

    private fun start(tag: Token.Start) {
        val name = tag.name
        val at = tag.attributes
        val look = css.of(name, at)
        val e = Element(name)
        e.hidden = name in SKIPPED || look.hidden == true || "hidden" in at
        val isBlock = name in BLOCKS

        if (hidden == 0 && !e.hidden) {
            if (isBlock) {
                if (name in CLOSE_P) closeOpen("p", until = P_BORDERS)
                when (name) {
                    "li" -> closeOpen("li", until = LISTS)
                    "dt", "dd" -> { closeOpen("dt", until = LISTS); closeOpen("dd", until = LISTS) }
                }
                flush()
                e.block = true
            }
            listOfNotNull(at["id"], at["name"].takeIf { name == "a" }).forEach { if (waitingPlaces.size < 10_000) waitingPlaces += it }
            e.align = Css.alignment(at["align"]) ?: look.align ?: if (name == "center") Alignment.Center else null
            if (table?.inCell != true) structure(e, at) else if (name == "li") text.append("${BULLETS[0]} ")
            if (table != null || name == "table") tableTag(e, at, look)
            inline(e, at, look)
        }

        if (tag.closed || name in VOID) {
            if (hidden == 0 && !e.hidden) undo(e)
            return
        }
        if (stack.size >= MAX_DEPTH) return undo(e, quiet = true)
        if (e.hidden) hidden++
        stack += e
    }

    private fun structure(e: Element, at: Map<String, String>) {
        when (e.name) {
            "h1", "h2", "h3", "h4", "h5", "h6" -> e.heading = e.name[1] - '0'
            "blockquote" -> push(e, Level(Block.QUOTE))
            "div" -> Block.ALERTS.indexOf(at["data-alert-type"]).takeIf { it >= 0 }?.let {
                alert = it
                push(e, Level(-1 - it))
            }
            "p" -> if (at["class"] == "markdown-alert-title" && nest.lastOrNull()?.width == -1 - alert) e.alertTitle = alert
            "ul", "menu" -> list(e, Items(false, 0, Level(2)))
            "ol" -> list(e, Items(true, at["start"]?.toIntOrNull() ?: 1, Level(2)))
            "li" -> {
                val list = lists.lastOrNull()
                push(e, list?.level ?: Level(2))
                marker = if (list?.ordered == true) {
                    at["value"]?.toIntOrNull()?.let { list.number = it }
                    "${list.number++}.".also { list.level.width = minOf(MAX_MARKER, maxOf(list.level.width, it.length)) }
                } else BULLETS[(lists.size - 1).coerceIn(BULLETS.indices)]
            }
            "dd" -> push(e, Level(2))
            "pre" -> e.code = true
            "hr" -> emit(Block(BlockKind.Rule, emptyList()))
            "input" -> if (at["type"] == "checkbox") {
                val box = if ("checked" in at) Block.DONE else Block.TODO
                if (marker != null) marker = box else text(box)
            }
        }
    }

    private fun list(e: Element, items: Items) {
        startsList = lists.isEmpty()
        e.items = items
        lists += items
    }

    private fun push(e: Element, level: Level) {
        e.level = level
        nest += level
    }

    private fun inline(e: Element, at: Map<String, String>, look: Look) {
        fun style(style: SpanStyle, target: String? = null) {
            e.styles += style
            open += Open(style, target, text.length)
        }
        val heading = e.heading > 0 || stack.any { it.heading > 0 }
        val bold = look.bold ?: (e.name == "b" || e.name == "strong" || e.name == "dt" || e.name == "summary")
        val italic = look.italic ?: (e.name in ITALIC)
        // A heading is bold by itself.
        if (bold && !heading) style(SpanStyle.Bold)
        if (italic) style(SpanStyle.Italic)
        look.script?.let { style(it) }
        when (e.name) {
            "a" -> at["href"]?.trim()?.takeIf { it.isNotEmpty() }?.let(linkOf)?.let { style(SpanStyle.Link, it) }
            "code", "tt", "kbd", "samp" -> if (!inPre()) style(SpanStyle.Code)
            "u", "ins" -> style(SpanStyle.Underline)
            "s", "del", "strike" -> style(SpanStyle.Strike)
            "mark" -> style(SpanStyle.Mark)
            "sup" -> if (look.script == null) style(SpanStyle.Super)
            "sub" -> if (look.script == null) style(SpanStyle.Sub)
            "br" -> { trimEnd(); text.append('\n') }
            "q" -> text.append('\u201C')
            "rt" -> text.append(" (")
            "math" -> at["alttext"]?.takeIf { it.isNotBlank() }?.let { text(it); e.hidden = true }
            "img", "image" -> image(at["src"] ?: at["href"], at["alt"] ?: at["title"])
        }
    }

    private fun image(address: String?, description: String?) {
        val about = description.orEmpty().replace(SPACES, " ").trim().take(1_000)
        val picture = address?.let(pictureOf)
        val t = table
        when {
            t != null && picture != null -> if (t.pictures.size < 1_000) t.pictures += picture to about
            // In a link or a cell the description takes the place of the picture.
            t != null || (picture == null && open.any { it.style == SpanStyle.Link }) -> text(about)
            picture != null || showMissingPictures -> {
                flush()
                picture(picture ?: Picture(null), about)
            }
            else -> text(about)
        }
    }

    private fun end(name: String) {
        var i = stack.size - 1
        while (i >= 0 && stack[i].name != name) i--
        if (i < 0) return
        while (stack.size > i) pop()
    }

    /** HTML allows leaving out some end tags. */
    private fun closeOpen(name: String, until: Set<String>) {
        for (i in stack.indices.reversed()) {
            if (stack[i].name == name) {
                while (stack.size > i) pop()
                return
            }
            if (stack[i].name in until) return
        }
    }

    private fun pop() {
        val e = stack.removeAt(stack.size - 1)
        if (e.hidden) hidden--
        // Popped only for the block it belongs to, so the styles of the text are still open here.
        stack += e
        if (hidden == 0) undo(e) else undo(e, quiet = true)
        stack.remove(e)
    }

    private fun undo(e: Element, quiet: Boolean = false) {
        if (!quiet) when (e.name) {
            "q" -> text.append('\u201D')
            "rt" -> text.append(")")
        }
        if (e.block && !quiet) flush()
        e.styles.asReversed().forEach(::close)
        // An item without any text still shows its marker.
        if (e.name == "li" && e.level != null && marker != null && !quiet) emit(Block(BlockKind.Paragraph, listOf(RichText(""))))
        if (e.name == "li" && e.level != null) marker = null
        e.level?.let { if (nest.isNotEmpty()) nest.removeAt(nest.size - 1) }
        e.items?.let { lists.remove(it) }
        if (!quiet && table != null) endTableTag(e.name)
    }

    private fun close(style: SpanStyle) {
        val i = open.indexOfLast { it.style == style }
        if (i < 0) return
        val o = open.removeAt(i)
        if (o.start < text.length) spans += Span(o.start, text.length, o.style, o.target)
    }

    // ---- Tables -------------------------------------------------------------------------------

    private fun tableTag(e: Element, at: Map<String, String>, look: Look) {
        val t = table
        when (e.name) {
            "table" -> if (t == null) { flush(); table = Table() } else t.inner++
            "tr" -> if (t != null && t.inner == 0) endRow()
            "td", "th" -> if (t != null && t.inner == 0) {
                endCell()
                val row = t.row ?: ArrayList<RichText>().also { t.row = it }
                if (e.name == "th" && t.rows.isEmpty() && row.isEmpty()) t.header = true
                if (t.rows.isEmpty()) t.align += Css.alignment(at["align"]) ?: look.align ?: Alignment.Start
                t.inCell = true
                repeat((at["colspan"]?.toIntOrNull() ?: 1).coerceIn(1, MAX_COLUMNS) - 1) { spare++ }
            }
        }
    }

    /** Empty cells to add after the current one, which spans more than one column. */
    private var spare = 0

    private fun endTableTag(name: String) {
        val t = table ?: return
        when (name) {
            "table" -> if (t.inner > 0) t.inner-- else endTable()
            "tr" -> if (t.inner == 0) endRow()
            "td", "th" -> if (t.inner == 0) endCell()
        }
    }

    private fun endCell() {
        val t = table ?: return
        if (!t.inCell) return
        t.inCell = false
        val cell = take()
        val row = t.row ?: return
        if (row.size < MAX_COLUMNS && t.cells < MAX_CELLS) {
            row += cell
            t.cells++
            while (spare > 0 && row.size < MAX_COLUMNS) { row += RichText(""); spare-- }
        }
        spare = 0
    }

    private fun endRow() {
        endCell()
        val t = table ?: return
        t.row?.let { if (it.isNotEmpty()) t.rows += it }
        t.row = null
    }

    private fun endTable() {
        val t = table ?: return
        endRow()
        table = null
        val columns = t.rows.maxOfOrNull { it.size } ?: 0
        val filled = t.rows.filter { row -> row.any { it.text.isNotEmpty() } }
        if (columns == 1 || filled.any { row -> row.any { it.text.length > LONG_CELL } }) {
            // Books and old pages use such tables for layout.
            filled.flatten().forEach { emitText(Block(BlockKind.Paragraph, listOf(it))) }
        } else if (filled.isNotEmpty()) {
            val align = List(columns) { t.align.getOrElse(it) { Alignment.Start } }
            filled.chunked(TABLE_ROWS).forEachIndexed { i, rows ->
                val cells = rows.flatMap { row -> List(columns) { row.getOrElse(it) { RichText("") } } }
                emit(Block(BlockKind.Table, cells, columns, align = align, header = t.header && i == 0, tight = i > 0))
            }
        }
        t.pictures.forEach { (picture, about) -> picture(picture, about) }
    }

    // ---- Text ---------------------------------------------------------------------------------

    private fun inPre() = stack.any { it.code }

    private fun text(s: String) {
        // Text between rows is only the indentation of the source.
        if (table.let { it != null && !it.inCell } && s.isBlank()) return
        if (inPre()) {
            text.append(s.replace("\r\n", "\n"))
            return
        }
        val from = text.length
        for (c in s) {
            if (c == ' ' || c == '\n' || c == '\t' || c == '\r' || c == '\u000C') {
                val last = text.lastOrNull()
                if (last != null && last != ' ' && last != '\n') text.append(' ')
            } else if (c != SOFT_HYPHEN) { // it would hide words from the search
                text.append(c)
            }
        }
        if (findAddresses && open.none { it.style == SpanStyle.Link || it.style == SpanStyle.Code }) addresses(from)
    }

    private fun addresses(from: Int) {
        val added = text.substring(from)
        if ("://" !in added) return
        for (found in ADDRESS.findAll(added)) {
            var address = found.value.trimEnd('.', ',', ';', ':', '!', '?', '\'', '*', '_')
            // "(see https://example.org)" but not "https://example.org/a_(b)".
            while (address.endsWith(')') && address.count { it == ')' } > address.count { it == '(' }) address = address.dropLast(1)
            val start = from + found.range.first
            linkOf(address)?.let { spans += Span(start, start + address.length, SpanStyle.Link, it) }
        }
    }

    private fun trimEnd() {
        while (text.isNotEmpty() && text.last() == ' ') text.setLength(text.length - 1)
    }

    /** Ends the current text. Styles that are still open go on in the next one. */
    private fun take(): RichText {
        open.forEach { if (it.start < text.length) spans += Span(it.start, text.length, it.style, it.target) }
        open.forEach { it.start = 0 }
        val pre = inPre()
        val raw = text.toString()
        text.setLength(0)
        val from = if (pre) 0 else raw.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) raw.length else it }
        val to = maxOf(from, raw.indexOfLast { !it.isWhitespace() } + 1)
        val kept = spans.mapNotNull { s ->
            val start = (s.start - from).coerceIn(0, to - from)
            val end = (s.end - from).coerceIn(0, to - from)
            if (start < end) s.copy(start = start, end = end) else null
        }
        spans.clear()
        return RichText(raw.substring(from, to), kept)
    }

    private fun flush() {
        val t = table
        if (t != null && t.inCell) {
            // Paragraphs in a cell become lines.
            trimEnd()
            if (text.isNotEmpty() && text.last() != '\n') text.append('\n')
            return
        }
        val pre = inPre()
        val rich = take()
        if (rich.text.isEmpty()) return
        val heading = stack.lastOrNull { it.heading > 0 }?.heading ?: 0
        val title = stack.lastOrNull { it.alertTitle >= 0 }
        when {
            pre -> code(rich)
            title != null -> emitText(Block(BlockKind.AlertTitle, listOf(rich), title.alertTitle))
            heading > 0 -> emitText(Block(BlockKind.Heading, listOf(rich), heading))
            else -> emitText(Block(BlockKind.Paragraph, listOf(rich)))
        }
    }

    private fun code(rich: RichText) {
        var from = 0
        var first = true
        while (from < rich.text.length) {
            var to = from
            var lines = 0
            while (to < rich.text.length && lines < CODE_LINES && to - from < CODE_CHARS) if (rich.text[to++] == '\n') lines++
            val part = rich.part(from, to).let { if (it.text.endsWith("\n")) it.part(0, it.text.length - 1) else it }
            emit(Block(BlockKind.Code, listOf(part), tight = !first))
            from = to
            first = false
        }
    }

    /** A text without any paragraphs would take too long to lay out as a whole. */
    private fun emitText(block: Block) {
        var rest = block.texts[0]
        while (rest.text.length > LONG_TEXT) {
            val cut = rest.text.lastIndexOf(' ', LONG_TEXT).let { if (it < LONG_TEXT / 2) LONG_TEXT else it + 1 }
            emit(block.copy(texts = listOf(rest.part(0, cut))))
            rest = rest.part(cut, rest.text.length)
        }
        if (rest.text.isNotEmpty()) emit(block.copy(texts = listOf(rest)))
    }

    private fun RichText.part(from: Int, to: Int) = if (from == 0 && to == text.length) this else RichText(
        text.substring(from, to),
        spans.mapNotNull { s ->
            val start = maxOf(s.start, from) - from
            val end = minOf(s.end, to) - from
            if (start < end) s.copy(start = start, end = end) else null
        },
    )

    private fun emit(block: Block) {
        if (drafts.size >= MAX_BLOCKS) return
        waitingPlaces.forEach { places.putIfAbsent(it, drafts.size) }
        waitingPlaces.clear()
        val align = stack.lastOrNull { it.align != null }?.align
        // Text directly in a list item, not in a paragraph, is how a simple list looks.
        val simple = stack.lastOrNull { it.block && it.name != "div" }?.name.let { it == "li" || it == "dd" }
        drafts += Draft(
            block.copy(
                marker = marker,
                tight = block.tight || (simple && !startsList),
                chapter = chapter,
                align = block.align.ifEmpty { listOfNotNull(align) },
            ),
            nest.toList(),
        )
        marker = null
        chapter = false
        startsList = false
    }

    private companion object {
        const val MAX_DEPTH = 200
        const val MAX_BLOCKS = 300_000
        const val MAX_COLUMNS = 40
        const val MAX_CELLS = 100_000
        const val MAX_MARKER = 8
        const val TABLE_ROWS = 60
        const val CODE_LINES = 150
        const val CODE_CHARS = 12_000
        const val LONG_TEXT = 5_000
        const val LONG_CELL = 1_500
        const val SOFT_HYPHEN = '\u00AD'
        val BULLETS = listOf("\u2022", "\u25E6", "\u25AA")
        val SPACES = Regex("\\s+")
        val ADDRESS = Regex("\\bhttps?://[^\\s<>\"]{1,2000}", RegexOption.IGNORE_CASE)
        val ITALIC = setOf("i", "em", "cite", "dfn", "var", "address")
        val LISTS = setOf("ul", "ol", "menu", "dl", "table")
        val P_BORDERS = setOf("table", "td", "th", "li", "blockquote", "body")
        val VOID = setOf("br", "hr", "img", "image", "input", "wbr", "meta", "link", "col", "area", "base", "source", "track", "embed", "param")
        val SKIPPED = setOf(
            "head", "style", "script", "template", "iframe", "embed", "video", "audio", "canvas",
            "button", "select", "textarea", "rp", "title", "desc", "metadata", "annotation", "annotation-xml",
        )
        val CLOSE_P = setOf(
            "p", "div", "section", "article", "aside", "header", "footer", "nav", "main", "figure", "address", "dl", "ul", "ol",
            "menu", "blockquote", "pre", "h1", "h2", "h3", "h4", "h5", "h6", "hr", "table", "form", "fieldset", "details",
        )
        val BLOCKS = CLOSE_P + setOf("html", "body", "figcaption", "center", "dt", "dd", "li", "summary", "legend", "caption", "optgroup")
    }
}
