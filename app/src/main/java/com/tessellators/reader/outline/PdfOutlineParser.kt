package com.tessellators.reader.outline

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** One line of the table of contents. [page] is zero-based, or -1 for a heading without a target. */
data class OutlineItem(val title: String, val level: Int, val page: Int)

/**
 * A link to another place in the same document. [area] is left, top, right, bottom in points from
 * the top left corner of the page as displayed; [targetY] counts from the top of the target page.
 */
data class PageLink(val page: Int, val area: List<Float>, val target: Int, val targetY: Float) {
    fun contains(x: Float, y: Float) = x >= area[0] && x <= area[2] && y >= area[1] && y <= area[3]
}

/** An image drawn on a page: left, top, right, bottom in points from the top left corner as displayed. */
data class PageImage(val page: Int, val area: List<Float>)

/** Random access to the bytes of a PDF. */
interface ByteSource {
    val size: Long

    /** Fills [into] from [offset]. Returns the number of bytes read, less than asked only at the end. */
    fun read(offset: Long, into: ByteArray): Int
}

class ArraySource(private val bytes: ByteArray) : ByteSource {
    override val size get() = bytes.size.toLong()
    override fun read(offset: Long, into: ByteArray): Int {
        if (offset < 0 || offset >= bytes.size) return 0
        val n = minOf(into.size, bytes.size - offset.toInt())
        bytes.copyInto(into, 0, offset.toInt(), offset.toInt() + n)
        return n
    }
}

/**
 * Reads only the outline, the in-document links and the places of images of a PDF: cross-reference data,
 * the outline tree, named destinations, the page tree, link annotations and the drawing instructions of
 * pages with images. The input is untrusted, so every loop is bounded and any malformed structure
 * yields an empty result. It runs in an isolated process (see [OutlineService]).
 *
 * Encrypted files yield nothing: their strings cannot be read without the key.
 */
class PdfOutlineParser(source: ByteSource, limitMs: Long = 25_000) {
    /** For everything together. Each part has a smaller budget of its own where it can grow. */
    private val end = System.nanoTime() + limitMs * 1_000_000

    private fun checkTime() {
        if (System.nanoTime() - end > 0) throw Malformed("takes too long")
    }

    private class Malformed(message: String) : IOException(message)
    private data class Ref(val num: Int)
    private data class Name(val value: String)
    private object Keyword
    private class Stream(val dict: Map<*, *>, val offset: Long)

    private val file = Blocks(source)
    private var headerOffset = 0L

    /** Object number to location. Even: file offset * 2. Odd: (object stream << 20 | index) * 2 + 1. */
    private val xref = HashMap<Int, Long>()
    private var trailer: Map<*, *> = emptyMap<String, Any>()
    private val objects = HashMap<Int, Any?>()
    private val loading = HashSet<Int>()
    private val objectStreams = object : LinkedHashMap<Int, ObjectStream>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ObjectStream>) = size > 8
    }

    private class ObjectStream(val bytes: Blocks, val numbers: IntArray, val offsets: LongArray)

    fun parse(): List<OutlineItem> = orEmpty(::outline)

    /** In document order. Stops early in files with very many links or after [budgetMs]. */
    fun links(budgetMs: Long = 10_000): List<PageLink> = orEmpty { collectLinks(System.nanoTime() + budgetMs * 1_000_000) }

    /** Where images are drawn, in page order. Pages that cannot be understood are left out. */
    fun images(budgetMs: Long = 10_000): List<PageImage> {
        val out = ArrayList<PageImage>()
        orEmpty { collectImages(System.nanoTime() + budgetMs * 1_000_000, out); out }
        return out // also what was found before the file turned out to be damaged
    }

    private fun <T> orEmpty(read: () -> List<T>): List<T> = try {
        read()
    } catch (_: IOException) {
        emptyList()
    } catch (_: DataFormatException) {
        emptyList()
    } catch (_: StackOverflowError) {
        emptyList()
    } catch (_: OutOfMemoryError) {
        emptyList()
    }

    private var opened = false

    private fun root(): Map<*, *>? {
        if (!opened) {
            opened = true
            headerOffset = findHeader()
            readXrefChain(findStartXref())
        }
        return if (trailer["Encrypt"] != null) null else dict(trailer["Root"])
    }

    private fun outline(): List<OutlineItem> {
        val root = root() ?: return emptyList()
        val outlines = dict(root["Outlines"]) ?: return emptyList()

        val raw = ArrayList<Triple<String, Int, Any?>>()
        collect(outlines["First"], 0, HashSet(), raw)
        val targets = raw.map { pageTarget(it.third, root) }
        val pages = pageIndices(root, targets.mapNotNullTo(HashSet()) { (it as? Ref)?.num })
        val items = raw.mapIndexed { i, (title, level, _) ->
            val page = when (val t = targets[i]) {
                is Ref -> pages[t.num] ?: -1
                is Int -> t
                else -> -1
            }
            OutlineItem(title, level, page)
        }
        return if (items.any { it.page >= 0 }) items else emptyList()
    }

    // ---- Outline tree -------------------------------------------------------------------------

    private fun collect(first: Any?, level: Int, seen: HashSet<Int>, out: MutableList<Triple<String, Int, Any?>>) {
        var next = first
        while (next is Ref && seen.add(next.num) && out.size < MAX_ITEMS) {
            val item = dict(next) ?: return
            val title = (resolve(item["Title"]) as? ByteArray)?.let(::decodeText).orEmpty()
            if (title.isNotEmpty()) out += Triple(title, level, destination(item))
            if (level < MAX_LEVEL) collect(item["First"], if (title.isEmpty()) level else level + 1, seen, out)
            next = item["Next"]
        }
    }

    private fun destination(item: Map<*, *>): Any? {
        item["Dest"]?.let { return it }
        val action = dict(item["A"]) ?: return null
        return if (resolve(action["S"]) == Name("GoTo")) action["D"] else null
    }

    /** Page [Ref], zero-based page number, or null. Follows named destinations. */
    private fun pageTarget(destination: Any?, root: Map<*, *>): Any? =
        when (val target = explicit(destination, root)?.firstOrNull()) {
            is Ref -> target
            is Number -> target.toInt().takeIf { it in 0 until MAX_PAGES }
            else -> null
        }

    /** The array form "[page /XYZ left top zoom]" of any kind of destination. */
    private fun explicit(destination: Any?, root: Map<*, *>): List<*>? {
        var d = resolve(destination)
        if (d is Name) d = resolve(dict(root["Dests"])?.get(d.value))
        if (d is ByteArray) d = resolve(namedDestinations(root)[latin1(d)])
        if (d is Map<*, *>) d = resolve(d["D"])
        return d as? List<*>
    }

    private var names: Map<String, Any?>? = null

    private fun namedDestinations(root: Map<*, *>): Map<String, Any?> = names ?: HashMap<String, Any?>().also { map ->
        names = map
        val seen = HashSet<Int>()
        fun walk(node: Any?, depth: Int) {
            if (depth > MAX_DEPTH || map.size > MAX_NAMES) return
            if (node is Ref && !seen.add(node.num)) return
            val dict = dict(node) ?: return
            (resolve(dict["Names"]) as? List<*>)?.chunked(2)?.forEach { pair ->
                val key = resolve(pair[0]) as? ByteArray
                if (key != null && pair.size == 2) map[latin1(key)] = pair[1]
            }
            (resolve(dict["Kids"]) as? List<*>)?.forEach { walk(it, depth + 1) }
        }
        walk(dict(root["Names"])?.get("Dests"), 0)
    }

    /** Finds the page number of every wanted page object by walking the page tree in order. */
    private fun pageIndices(root: Map<*, *>, wanted: Set<Int>): Map<Int, Int> {
        val found = HashMap<Int, Int>()
        val seen = HashSet<Int>()
        var index = 0
        fun walk(node: Any?, depth: Int) {
            if (depth > MAX_DEPTH || index >= MAX_PAGES || found.size == wanted.size) return
            if (node is Ref && !seen.add(node.num)) return
            val kids = resolve(dict(node)?.get("Kids")) as? List<*>
            if (kids != null) {
                kids.forEach { walk(it, depth + 1) }
            } else {
                if (node is Ref && node.num in wanted) found[node.num] = index
                index++
            }
            // Page dictionaries are read once; do not keep thousands of them.
            if (node is Ref) objects.remove(node.num)
        }
        walk(root["Pages"], 0)
        return found
    }

    // ---- Links --------------------------------------------------------------------------------

    /** Page box in PDF coordinates (origin bottom left) plus clockwise rotation. */
    private class PageBox(val left: Float, val bottom: Float, val right: Float, val top: Float, val rotation: Int) {
        /** Point in PDF coordinates to point as displayed, from the top left. */
        fun shown(x: Float, y: Float): Pair<Float, Float> = when (rotation) {
            90 -> y - bottom to x - left
            180 -> right - x to y - bottom
            270 -> top - y to right - x
            else -> x - left to top - y
        }
    }

    private class RawLink(val page: Int, val rect: List<Float>, val destination: List<*>)

    private fun collectLinks(deadline: Long): List<PageLink> {
        val root = root() ?: return emptyList()
        val boxes = ArrayList<PageBox?>()
        val numbers = HashMap<Int, Int>()
        val raw = ArrayList<RawLink>()
        val seen = HashSet<Int>()
        fun walk(node: Any?, depth: Int, boxAbove: List<Float>?, cropAbove: List<Float>?, rotationAbove: Int) {
            if (depth > MAX_DEPTH || boxes.size >= MAX_PAGES) return
            if (node is Ref && !seen.add(node.num)) return
            val dict = dict(node) ?: return
            val media = rect(dict["MediaBox"]) ?: boxAbove
            val crop = rect(dict["CropBox"]) ?: cropAbove
            val rotation = (resolve(dict["Rotate"]) as? Number)?.toInt()?.mod(360) ?: rotationAbove
            val kids = resolve(dict["Kids"]) as? List<*>
            if (kids != null) {
                kids.forEach { walk(it, depth + 1, media, crop, rotation) }
            } else {
                val page = boxes.size
                if (node is Ref) numbers[node.num] = page
                boxes += visible(media, crop)?.let { PageBox(it[0], it[1], it[2], it[3], rotation) }
                if (raw.size < MAX_LINKS && System.nanoTime() < deadline) {
                    (resolve(dict["Annots"]) as? List<*>)?.forEach { annotation ->
                        val link = dict(annotation)
                        if (link != null && raw.size < MAX_LINKS && resolve(link["Subtype"]) == Name("Link")) {
                            val area = rect(link["Rect"])
                            val target = explicit(destination(link), root)
                            if (area != null && target != null) raw += RawLink(page, area, target)
                        }
                        if (annotation is Ref) objects.remove(annotation.num)
                    }
                }
            }
            if (node is Ref) objects.remove(node.num)
        }
        walk(root["Pages"], 0, null, null, 0)

        return raw.mapNotNull { link ->
            val target = when (val t = link.destination.firstOrNull()) {
                is Ref -> numbers[t.num]
                is Number -> t.toInt()
                else -> null
            }
            val box = boxes[link.page]
            if (target == null || target !in boxes.indices || box == null) return@mapNotNull null
            val (x1, y1) = box.shown(link.rect[0], link.rect[1])
            val (x2, y2) = box.shown(link.rect[2], link.rect[3])
            val area = listOf(minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2))
            PageLink(link.page, area, target, targetY(link.destination, boxes[target]))
        }
    }

    private fun targetY(destination: List<*>, box: PageBox?): Float {
        val top = when (resolve(destination.getOrNull(1))) {
            Name("XYZ") -> resolve(destination.getOrNull(3))
            Name("FitH"), Name("FitBH") -> resolve(destination.getOrNull(2))
            else -> null
        } as? Number
        if (top == null || box == null || box.rotation != 0) return 0f
        return (box.top - top.toFloat()).coerceIn(0f, box.top - box.bottom)
    }

    /** Left, bottom, right, top, whatever the order in the file. */
    private fun rect(o: Any?): List<Float>? {
        val n = (resolve(o) as? List<*>)?.map { (resolve(it) as? Number)?.toFloat() ?: return null } ?: return null
        if (n.size != 4 || n.any { !it.isFinite() }) return null
        return listOf(minOf(n[0], n[2]), minOf(n[1], n[3]), maxOf(n[0], n[2]), maxOf(n[1], n[3]))
    }

    private fun visible(media: List<Float>?, crop: List<Float>?): List<Float>? {
        if (media == null || crop == null) return media
        val both = listOf(maxOf(media[0], crop[0]), maxOf(media[1], crop[1]), minOf(media[2], crop[2]), minOf(media[3], crop[3]))
        return if (both[0] < both[2] && both[1] < both[3]) both else media
    }

    // ---- Images -------------------------------------------------------------------------------

    private fun collectImages(deadline: Long, out: MutableList<PageImage>) {
        val root = root() ?: return
        val seen = HashSet<Int>()
        var page = 0
        fun walk(node: Any?, depth: Int, boxAbove: List<Float>?, cropAbove: List<Float>?, rotationAbove: Int, resourcesAbove: Any?) {
            if (depth > MAX_DEPTH || page >= MAX_PAGES || out.size >= MAX_IMAGES || System.nanoTime() > deadline) return
            if (node is Ref && !seen.add(node.num)) return
            val dict = dict(node) ?: return
            val media = rect(dict["MediaBox"]) ?: boxAbove
            val crop = rect(dict["CropBox"]) ?: cropAbove
            val rotation = (resolve(dict["Rotate"]) as? Number)?.toInt()?.mod(360) ?: rotationAbove
            val resources = dict["Resources"] ?: resourcesAbove
            val kids = resolve(dict["Kids"]) as? List<*>
            if (kids != null) {
                kids.forEach { walk(it, depth + 1, media, crop, rotation, resources) }
            } else {
                val number = page++
                val visible = visible(media, crop)
                if (visible != null && hasImages(resources, 0)) {
                    val box = PageBox(visible[0], visible[1], visible[2], visible[3], rotation)
                    try {
                        ImageFinder(visible, deadline).run {
                            contents(dict["Contents"]).forEach { read(it, resources, 0) }
                            found.forEach { r ->
                                val (x1, y1) = box.shown(r[0], r[1])
                                val (x2, y2) = box.shown(r[2], r[3])
                                out += PageImage(number, listOf(minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2)))
                            }
                        }
                    } catch (_: IOException) {
                        // One page with an unusual encoding says nothing about the others.
                    } catch (_: DataFormatException) {
                        // As above.
                    }
                }
            }
            if (node is Ref) objects.remove(node.num)
        }
        walk(root["Pages"], 0, null, null, 0, null)
    }

    /** Most pages have none, so their drawing instructions are never unpacked. */
    private fun hasImages(resources: Any?, depth: Int): Boolean {
        val named = dict(dict(resources)?.get("XObject")) ?: return false
        return named.values.any { value ->
            val item = dict(value) ?: return@any false
            when (resolve(item["Subtype"])) {
                Name("Image") -> true
                Name("Form") -> depth < MAX_FORMS && hasImages(item["Resources"], depth + 1)
                else -> false
            }
        }
    }

    /** A page may split its instructions anywhere between two of them, but the state carries over. */
    private fun contents(o: Any?): List<ByteArray> {
        val streams = when (val r = resolve(o)) {
            is Stream -> listOf(r)
            is List<*> -> r.take(MAX_NAMES).mapNotNull { resolve(it) as? Stream }
            else -> emptyList()
        }
        return streams.map(::decode)
    }

    /**
     * Follows the drawing instructions just far enough to know where images end up: the coordinate
     * system, simple clips and nested forms. Rotated images and those behind a complex clip are
     * left out, because their area is not a rectangle.
     */
    private inner class ImageFinder(page: List<Float>, private val deadline: Long) {
        val found = ArrayList<List<Float>>()

        private inner class State(val m: DoubleArray, val clip: List<Float>?)

        private var now = State(doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0), page)
        private val saved = ArrayList<State>()
        private val points = ArrayList<Pair<Float, Float>>()
        private var curved = false
        private var clipping = false
        private var steps = 0

        fun read(data: ByteArray, resources: Any?, depth: Int) {
            val named = dict(dict(resources)?.get("XObject"))
            val c = Cursor(Blocks(ArraySource(data)), 0)
            val operands = ArrayList<Any?>()
            fun n(i: Int) = (operands.getOrNull(i) as? Number)?.toDouble()?.takeIf { it.isFinite() } ?: throw Malformed("number expected")
            while (true) {
                c.skipSpace()
                val ch = c.peek()
                if (ch < 0) return
                if (++steps % 4096 == 0 && System.nanoTime() > deadline) throw Malformed("out of time")
                val operator = c.atRegular() && !c.atDigit() && ch != '+'.code && ch != '-'.code && ch != '.'.code
                if (!operator) {
                    if (operands.size > 4096) throw Malformed("too many operands")
                    operands += parseObject(c, 0)
                    continue
                }
                when (c.word()) {
                    "q" -> if (saved.size < MAX_STATES) saved += now else throw Malformed("nested too deeply")
                    "Q" -> if (saved.isNotEmpty()) now = saved.removeAt(saved.size - 1)
                    "cm" -> now = State(times(DoubleArray(6) { n(it) }, now.m), now.clip)
                    "re" -> { point(n(0), n(1)); point(n(0) + n(2), n(1)); point(n(0) + n(2), n(1) + n(3)); point(n(0), n(1) + n(3)) }
                    "m", "l" -> point(n(0), n(1))
                    "c", "v", "y" -> curved = true
                    "W", "W*" -> clipping = true
                    "n", "f", "F", "f*", "S", "s", "B", "B*", "b", "b*" -> endPath()
                    "BI" -> skipInlineImage(c)
                    "Do" -> (operands.lastOrNull() as? Name)?.let { draw(named?.get(it.value), resources, depth) }
                }
                operands.clear()
            }
        }

        private fun draw(what: Any?, resources: Any?, depth: Int) {
            val stream = resolve(what) as? Stream ?: return
            when (resolve(stream.dict["Subtype"])) {
                Name("Image") -> if (resolve(stream.dict["ImageMask"]) != true) image()
                Name("Form") -> if (depth < MAX_FORMS) {
                    if (System.nanoTime() > deadline) throw Malformed("out of time")
                    val before = now
                    val depthBefore = saved.size
                    val matrix = (resolve(stream.dict["Matrix"]) as? List<*>)?.map { (resolve(it) as? Number)?.toDouble() ?: 0.0 }
                    if (matrix?.size == 6) now = State(times(matrix.toDoubleArray(), now.m), now.clip)
                    read(decode(stream), stream.dict["Resources"] ?: resources, depth + 1)
                    while (saved.size > depthBefore) saved.removeAt(saved.size - 1)
                    now = before
                }
            }
        }

        /** An image fills the unit square of the current coordinate system. */
        private fun image() {
            val m = now.m
            val upright = (small(m[1]) && small(m[2])) || (small(m[0]) && small(m[3]))
            val clip = now.clip ?: return
            if (!upright || found.size >= MAX_PAGE_IMAGES) return
            val (x1, y1) = place(0.0, 0.0)
            val (x2, y2) = place(1.0, 1.0)
            val area = overlap(clip, bounds(listOf(x1 to y1, x2 to y2)))
            if (area != null && area[2] - area[0] >= MIN_IMAGE && area[3] - area[1] >= MIN_IMAGE) found += area
        }

        private fun small(v: Double) = kotlin.math.abs(v) < 0.01

        private fun times(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
            a[0] * b[0] + a[1] * b[2], a[0] * b[1] + a[1] * b[3],
            a[2] * b[0] + a[3] * b[2], a[2] * b[1] + a[3] * b[3],
            a[4] * b[0] + a[5] * b[2] + b[4], a[4] * b[1] + a[5] * b[3] + b[5],
        )

        private fun place(x: Double, y: Double): Pair<Float, Float> {
            val m = now.m
            return (x * m[0] + y * m[2] + m[4]).toFloat() to (x * m[1] + y * m[3] + m[5]).toFloat()
        }

        private fun point(x: Double, y: Double) {
            if (points.size < 64) points += place(x, y) else curved = true
        }

        private fun endPath() {
            if (clipping) {
                val area = if (points.isEmpty()) null else bounds(points)
                val rectangle = !curved && area != null && points.all { (x, y) ->
                    (near(x, area[0]) || near(x, area[2])) && (near(y, area[1]) || near(y, area[3]))
                }
                val clip = now.clip
                now = State(now.m, if (rectangle && clip != null) overlap(clip, area) else null)
            }
            points.clear()
            curved = false
            clipping = false
        }

        private fun near(a: Float, b: Float) = kotlin.math.abs(a - b) < 0.5f

        private fun bounds(p: List<Pair<Float, Float>>) =
            listOf(p.minOf { it.first }, p.minOf { it.second }, p.maxOf { it.first }, p.maxOf { it.second })

        private fun overlap(a: List<Float>, b: List<Float>): List<Float>? =
            listOf(maxOf(a[0], b[0]), maxOf(a[1], b[1]), minOf(a[2], b[2]), minOf(a[3], b[3]))
                .takeIf { it[0] < it[2] && it[1] < it[3] }

        /** Raw image data can look like anything; it ends at a free-standing "EI". */
        private fun skipInlineImage(c: Cursor) {
            var a = 0
            var b = 0
            while (true) {
                val ch = c.next()
                if (ch < 0) return
                if (a.isSpace() && b == 'E'.code && ch == 'I'.code && c.peek().let { it < 0 || it.isSpace() }) return
                a = b
                b = ch
            }
        }

        private fun Int.isSpace() = this == 32 || this in 9..13 || this == 0
    }

    // ---- Cross-reference data -----------------------------------------------------------------

    private fun findHeader(): Long {
        val head = ByteArray(1024)
        val n = file.source.read(0, head)
        val at = latin1(head.copyOf(maxOf(n, 0))).indexOf("%PDF-")
        if (at < 0) throw Malformed("no header")
        return at.toLong()
    }

    private fun findStartXref(): Long {
        val tail = ByteArray(minOf(file.size, 2048L).toInt())
        val start = file.size - tail.size
        file.source.read(start, tail)
        val at = latin1(tail).lastIndexOf("startxref")
        if (at < 0) throw Malformed("no startxref")
        return Cursor(file, start + at + 9).long()
    }

    private fun readXrefChain(first: Long) {
        val seen = HashSet<Long>()
        val queue = ArrayDeque(listOf(first))
        while (queue.isNotEmpty()) {
            val offset = queue.removeFirst()
            if (!seen.add(offset)) continue
            if (seen.size > MAX_SECTIONS) throw Malformed("too many sections")
            val c = Cursor(file, offset + headerOffset)
            c.skipSpace()
            val section = if (c.peek() == 'x'.code) readXrefTable(c) else readXrefStream(c)
            if (trailer.isEmpty()) trailer = section
            (section["XRefStm"] as? Number)?.let { queue += it.toLong() }
            (section["Prev"] as? Number)?.let { queue += it.toLong() }
        }
    }

    private fun readXrefTable(c: Cursor): Map<*, *> {
        if (c.word() != "xref") throw Malformed("xref expected")
        while (true) {
            c.skipSpace()
            if (!c.atDigit()) break
            var start = c.long()
            val count = c.long()
            if (count > MAX_OBJECTS) throw Malformed("xref too large")
            for (i in 0 until count) {
                val offset = c.long()
                val generation = c.long()
                val inUse = c.word() == "n"
                // Some writers number the first section from 1 although it starts with object 0.
                if (i == 0L && start == 1L && !inUse && offset == 0L && generation == 65535L) start = 0
                addEntry(start + i, if (inUse) offset * 2 else FREE)
            }
        }
        if (c.word() != "trailer") throw Malformed("trailer expected")
        return parseObject(c, 0) as? Map<*, *> ?: throw Malformed("trailer is not a dictionary")
    }

    private fun readXrefStream(c: Cursor): Map<*, *> {
        val stream = parseIndirect(c, null) as? Stream ?: throw Malformed("xref stream expected")
        val dict = stream.dict
        val w = (dict["W"] as? List<*>)?.map { (it as? Number)?.toInt() ?: -1 }
        if (w == null || w.size < 3 || w.any { it !in 0..8 }) throw Malformed("bad W")
        val data = decode(stream)
        val index = (dict["Index"] as? List<*>)?.map { (it as? Number)?.toLong() ?: 0L }
            ?: listOf(0L, (dict["Size"] as? Number)?.toLong() ?: 0L)
        var p = 0
        fun field(width: Int): Long {
            var v = 0L
            repeat(width) { v = (v shl 8) or (data[p++].toLong() and 0xFF) }
            return v
        }
        val row = w.sum()
        if (row == 0) throw Malformed("empty rows")
        for (pair in index.chunked(2)) {
            if (pair.size < 2) break
            for (i in 0 until pair[1]) {
                if (p + row > data.size) return dict
                val type = if (w[0] == 0) 1L else field(w[0])
                val a = field(w[1])
                val b = field(w[2])
                p += row - w[0] - w[1] - w[2]
                val entry = when (type) {
                    1L -> a * 2
                    2L -> if (a in 0..Int.MAX_VALUE && b in 0 until (1 shl 20)) ((a shl 20) or b) * 2 + 1 else FREE
                    else -> FREE
                }
                addEntry(pair[0] + i, entry)
            }
        }
        return dict
    }

    /** Sections are read newest first, so the first entry for an object wins. */
    private fun addEntry(number: Long, entry: Long) {
        if (number !in 0..Int.MAX_VALUE) return
        if (xref.size >= MAX_OBJECTS) throw Malformed("too many objects")
        xref.putIfAbsent(number.toInt(), entry)
    }

    // ---- Objects ------------------------------------------------------------------------------

    private fun dict(o: Any?): Map<*, *>? = when (val r = resolve(o)) {
        is Map<*, *> -> r
        is Stream -> r.dict
        else -> null
    }

    private fun resolve(o: Any?): Any? {
        checkTime()
        var v = o
        repeat(8) {
            val ref = v as? Ref ?: return v
            v = load(ref.num)
        }
        return null
    }

    private fun load(number: Int): Any? {
        if (objects.containsKey(number)) return objects[number]
        val entry = xref[number] ?: return null
        if (entry == FREE || !loading.add(number)) return null
        try {
            val value = if (entry and 1L == 0L) {
                parseIndirect(Cursor(file, entry / 2 + headerOffset), number)
            } else {
                loadCompressed(number, (entry shr 21).toInt(), ((entry shr 1) and 0xFFFFF).toInt())
            }
            if (objects.size > MAX_CACHED) objects.clear()
            objects[number] = value
            return value
        } finally {
            loading.remove(number)
        }
    }

    private fun loadCompressed(number: Int, streamNumber: Int, index: Int): Any? {
        val container = objectStreams[streamNumber] ?: run {
            val stream = load(streamNumber) as? Stream ?: return null
            val count = (resolve(stream.dict["N"]) as? Number)?.toInt() ?: return null
            val first = (resolve(stream.dict["First"]) as? Number)?.toLong() ?: return null
            if (count !in 0..MAX_OBJECTS) return null
            val blocks = Blocks(ArraySource(decode(stream)))
            val header = Cursor(blocks, 0)
            val numbers = IntArray(count)
            val offsets = LongArray(count)
            for (i in 0 until count) {
                numbers[i] = header.long().toInt()
                offsets[i] = first + header.long()
            }
            ObjectStream(blocks, numbers, offsets).also { objectStreams[streamNumber] = it }
        }
        val at = if (container.numbers.getOrNull(index) == number) index else container.numbers.indexOf(number)
        if (at < 0) return null
        return parseObject(Cursor(container.bytes, container.offsets[at]), 0)
    }

    /** Parses "12 0 obj ... endobj". With [expected], a different object number means a broken table. */
    private fun parseIndirect(c: Cursor, expected: Int?): Any? {
        val number = c.long()
        c.long()
        if (c.word() != "obj" || (expected != null && number != expected.toLong())) return null
        val value = parseObject(c, 0)
        if (value !is Map<*, *>) return value
        c.skipSpace()
        if (c.peek() != 's'.code || c.word() != "stream") return value
        if (c.peek() == '\r'.code) c.next()
        if (c.peek() == '\n'.code) c.next()
        return Stream(value, c.pos)
    }

    private fun decode(stream: Stream): ByteArray {
        val length = (resolve(stream.dict["Length"]) as? Number)?.toLong() ?: throw Malformed("no length")
        if (length !in 0..MAX_STREAM || stream.offset + length > file.size) throw Malformed("bad length")
        val raw = ByteArray(length.toInt())
        if (file.source.read(stream.offset, raw) < raw.size) throw Malformed("truncated stream")
        val filters = resolve(stream.dict["Filter"]).let { it as? List<*> ?: listOfNotNull(it) }
        val parms = resolve(stream.dict["DecodeParms"]).let { it as? List<*> ?: listOf(it) }
        return filters.foldIndexed(raw) { i, data, filter ->
            when (resolve(filter)) {
                Name("FlateDecode") -> unpredict(inflate(data), dict(parms.getOrNull(i)))
                Name("ASCII85Decode") -> ascii85(data)
                else -> throw Malformed("unsupported filter")
            }
        }
    }

    private fun ascii85(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size)
        var group = 0L
        var digits = 0
        fun flush(bytes: Int) {
            for (i in 0 until bytes) out.write((group shr (24 - 8 * i)).toInt())
            group = 0
            digits = 0
        }
        for (b in data) {
            val c = b.toInt().toChar()
            when {
                c == '~' -> break
                c == 'z' && digits == 0 -> flush(4)
                c in '!'..'u' -> {
                    group = group * 85 + (c - '!')
                    if (++digits == 5) flush(4)
                }
                c > ' ' -> throw Malformed("bad text encoding")
            }
            if (out.size() > MAX_STREAM) throw Malformed("stream too large")
        }
        if (digits > 1) {
            val bytes = digits - 1
            repeat(5 - digits) { group = group * 85 + 84 }
            flush(bytes)
        }
        return out.toByteArray()
    }

    private fun inflate(data: ByteArray): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(data)
            val out = ByteArrayOutputStream(data.size * 3)
            val buffer = ByteArray(16 * 1024)
            while (!inflater.finished()) {
                checkTime()
                val n = inflater.inflate(buffer)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                out.write(buffer, 0, n)
                if (out.size() > MAX_STREAM) throw Malformed("stream too large")
            }
            return out.toByteArray()
        } finally {
            inflater.end()
        }
    }

    /** Undoes the PNG row predictors that cross-reference streams normally use. */
    private fun unpredict(data: ByteArray, parms: Map<*, *>?): ByteArray {
        fun int(key: String, default: Int) = (resolve(parms?.get(key)) as? Number)?.toInt() ?: default
        val predictor = int("Predictor", 1)
        if (predictor <= 1) return data
        if (predictor < 10) throw Malformed("unsupported predictor")
        val columns = int("Columns", 1)
        val colors = int("Colors", 1)
        val bits = int("BitsPerComponent", 8)
        if (columns !in 1..65536 || colors !in 1..32 || bits !in 1..16) throw Malformed("bad predictor")
        val bpp = maxOf(1, colors * bits / 8)
        val rowSize = (columns * colors * bits + 7) / 8
        val rows = data.size / (rowSize + 1)
        val out = ByteArray(rows * rowSize)
        for (r in 0 until rows) {
            val type = data[r * (rowSize + 1)].toInt()
            for (i in 0 until rowSize) {
                val at = r * rowSize + i
                val left = if (i >= bpp) out[at - bpp].toInt() and 0xFF else 0
                val up = if (r > 0) out[at - rowSize].toInt() and 0xFF else 0
                val upLeft = if (r > 0 && i >= bpp) out[at - rowSize - bpp].toInt() and 0xFF else 0
                val add = when (type) {
                    0 -> 0
                    1 -> left
                    2 -> up
                    3 -> (left + up) / 2
                    4 -> paeth(left, up, upLeft)
                    else -> throw Malformed("bad row filter")
                }
                out[at] = (data[r * (rowSize + 1) + 1 + i] + add).toByte()
            }
        }
        return out
    }

    private fun paeth(a: Int, b: Int, c: Int): Int {
        val p = a + b - c
        val pa = kotlin.math.abs(p - a)
        val pb = kotlin.math.abs(p - b)
        val pc = kotlin.math.abs(p - c)
        return if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
    }

    // ---- Syntax -------------------------------------------------------------------------------

    private fun parseObject(c: Cursor, depth: Int): Any? {
        checkTime()
        if (depth > MAX_DEPTH) throw Malformed("nested too deeply")
        c.skipSpace()
        val ch = c.peek()
        return when {
            ch < 0 -> throw Malformed("unexpected end")
            ch == '/'.code -> name(c)
            ch == '('.code -> literalString(c)
            ch == '['.code -> {
                c.next()
                val list = ArrayList<Any?>()
                while (true) {
                    c.skipSpace()
                    if (c.peek() == ']'.code) { c.next(); break }
                    if (list.size > MAX_OBJECTS) throw Malformed("array too long")
                    list += parseObject(c, depth + 1)
                }
                list
            }
            ch == '<'.code -> {
                c.next()
                if (c.peek() == '<'.code) { c.next(); dictionary(c, depth) } else hexString(c)
            }
            ch == '+'.code || ch == '-'.code || ch == '.'.code || c.atDigit() -> numberOrRef(c)
            else -> when (c.word()) {
                "true" -> true
                "false" -> false
                "null" -> null
                "" -> throw Malformed("unexpected character")
                else -> Keyword
            }
        }
    }

    private fun dictionary(c: Cursor, depth: Int): Map<String, Any?> {
        val map = HashMap<String, Any?>()
        while (true) {
            c.skipSpace()
            if (c.peek() == '>'.code) {
                c.next()
                if (c.peek() == '>'.code) c.next()
                return map
            }
            if (c.peek() != '/'.code || map.size > MAX_NAMES) throw Malformed("bad dictionary")
            val key = name(c).value
            map[key] = parseObject(c, depth + 1)
        }
    }

    private fun name(c: Cursor): Name {
        c.next()
        val sb = StringBuilder()
        while (c.atRegular() && sb.length < 1024) {
            val ch = c.next()
            val hi = if (ch == '#'.code) hex(c.peek()) else -1
            if (hi >= 0) {
                c.next()
                val lo = hex(c.peek())
                if (lo >= 0) { c.next(); sb.append((hi * 16 + lo).toChar()) }
            } else {
                sb.append(ch.toChar())
            }
        }
        return Name(sb.toString())
    }

    private fun numberOrRef(c: Cursor): Any {
        val text = c.word()
        val whole = text.toLongOrNull() ?: return text.toDoubleOrNull() ?: 0L
        if (whole !in 0..Int.MAX_VALUE) return whole
        // "12 0 R" is a reference; anything else leaves the cursor after the first number.
        val mark = c.pos
        c.skipSpace()
        if (c.atDigit()) {
            val generation = c.word()
            c.skipSpace()
            if (generation.toIntOrNull() != null && c.peek() == 'R'.code) {
                c.next()
                if (!c.atRegular()) return Ref(whole.toInt())
            }
        }
        c.pos = mark
        return whole
    }

    private fun literalString(c: Cursor): ByteArray {
        c.next()
        val out = ByteArrayOutputStream()
        var depth = 1
        while (true) {
            val ch = c.next()
            if (out.size() > MAX_STRING) throw Malformed("string too long")
            when (ch) {
                -1 -> throw Malformed("unterminated string")
                '('.code -> { depth++; out.write(ch) }
                ')'.code -> { if (--depth == 0) return out.toByteArray(); out.write(ch) }
                '\\'.code -> when (val e = c.next()) {
                    'n'.code -> out.write(10)
                    'r'.code -> out.write(13)
                    't'.code -> out.write(9)
                    'b'.code -> out.write(8)
                    'f'.code -> out.write(12)
                    '\r'.code -> if (c.peek() == '\n'.code) c.next()
                    '\n'.code -> Unit
                    in '0'.code..'7'.code -> {
                        var v = e - '0'.code
                        repeat(2) { if (c.peek() in '0'.code..'7'.code) v = v * 8 + (c.next() - '0'.code) }
                        out.write(v)
                    }
                    -1 -> throw Malformed("unterminated string")
                    else -> out.write(e)
                }
                else -> out.write(ch)
            }
        }
    }

    private fun hexString(c: Cursor): ByteArray {
        val out = ByteArrayOutputStream()
        var high = -1
        while (true) {
            val ch = c.next()
            if (ch < 0 || out.size() > MAX_STRING) throw Malformed("bad hex string")
            if (ch == '>'.code) break
            val v = hex(ch)
            if (v < 0) continue
            if (high < 0) high = v else { out.write(high * 16 + v); high = -1 }
        }
        if (high >= 0) out.write(high * 16)
        return out.toByteArray()
    }

    private fun hex(ch: Int): Int = if (ch < 0) -1 else Character.digit(ch, 16)

    /** File bytes behind a small block cache, so byte-wise parsing does not mean byte-wise reads. */
    private class Blocks(val source: ByteSource) {
        val size = source.size
        private val cache = object : LinkedHashMap<Long, ByteArray>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>) = size > 32
        }
        private var currentIndex = -1L
        private var current = ByteArray(0)

        fun byteAt(pos: Long): Int {
            if (pos !in 0..<size) return -1
            val index = pos / BLOCK
            if (index != currentIndex) {
                current = cache.getOrPut(index) {
                    val b = ByteArray(minOf(BLOCK.toLong(), size - index * BLOCK).toInt())
                    if (source.read(index * BLOCK, b) < b.size) throw Malformed("truncated file")
                    b
                }
                currentIndex = index
            }
            return current[(pos % BLOCK).toInt()].toInt() and 0xFF
        }
    }

    private class Cursor(private val blocks: Blocks, var pos: Long) {
        fun peek(): Int = blocks.byteAt(pos)
        fun next(): Int = peek().also { pos++ }
        fun atDigit() = peek() in '0'.code..'9'.code
        fun atRegular(): Boolean = peek().let { it >= 0 && !isSpace(it) && DELIMITERS.indexOf(it.toChar()) < 0 }
        private fun isSpace(ch: Int) = ch == 32 || ch in 9..10 || ch in 12..13 || ch == 0

        fun skipSpace() {
            while (true) {
                val ch = peek()
                if (ch == '%'.code) {
                    while (peek().let { it >= 0 && it != 10 && it != 13 }) pos++
                } else if (ch >= 0 && isSpace(ch)) {
                    pos++
                } else {
                    return
                }
            }
        }

        fun word(): String {
            skipSpace()
            val sb = StringBuilder()
            while (atRegular() && sb.length < 64) sb.append(next().toChar())
            return sb.toString()
        }

        fun long(): Long = word().toLongOrNull()?.takeIf { it in 0..MAX_OFFSET } ?: throw Malformed("number expected")
    }

    companion object {
        const val MAX_LINKS = 20_000
        const val MAX_IMAGES = 10_000
        const val MAX_ITEMS = 4000
        private const val FREE = -1L
        private const val BLOCK = 16 * 1024
        private const val MAX_OFFSET = 1L shl 40
        private const val MAX_OBJECTS = 3_000_000
        private const val MAX_CACHED = 20_000
        private const val MAX_PAGES = 50_000
        private const val MAX_NAMES = 200_000
        private const val MAX_SECTIONS = 1000
        private const val MAX_STREAM = 64L * 1024 * 1024
        private const val MAX_STRING = 64 * 1024
        private const val MAX_DEPTH = 40
        private const val MAX_LEVEL = 12
        private const val MAX_FORMS = 5
        private const val MAX_STATES = 200
        private const val MAX_PAGE_IMAGES = 60
        /** Points. Smaller ones are icons and rules, which look right with inverted colours. */
        private const val MIN_IMAGE = 36f
        private const val MAX_TITLE = 200
        private const val DELIMITERS = "()<>[]{}/%"

        /** PDFDocEncoding where it differs from Latin-1. */
        private const val DOC_18 = "\u02D8\u02C7\u02C6\u02D9\u02DD\u02DB\u02DA\u02DC"
        private const val DOC_80 = "\u2022\u2020\u2021\u2026\u2014\u2013\u0192\u2044\u2039\u203A\u2212\u2030" +
            "\u201E\u201C\u201D\u2018\u2019\u201A\u2122\uFB01\uFB02\u0141\u0152\u0160\u0178\u017D\u0131\u0142" +
            "\u0153\u0161\u017E\uFFFD\u20AC"

        private fun latin1(b: ByteArray) = String(b, Charsets.ISO_8859_1)

        internal fun decodeText(b: ByteArray): String {
            fun at(i: Int) = b.getOrNull(i)?.toInt()?.and(0xFF) ?: -1
            val text = when {
                at(0) == 0xFE && at(1) == 0xFF -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
                at(0) == 0xFF && at(1) == 0xFE -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
                at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF -> String(b, 3, b.size - 3, Charsets.UTF_8)
                else -> buildString(b.size) {
                    for (i in b.indices) append(
                        when (val v = at(i)) {
                            in 0x18..0x1F -> DOC_18[v - 0x18]
                            in 0x80..0xA0 -> DOC_80[v - 0x80]
                            else -> v.toChar()
                        }
                    )
                }
            }
            return text
                .replace(Regex("\\u001B[^\\u001B]*\\u001B"), "") // embedded language codes
                .replace(Regex("[\\p{Cntrl}\\p{Cf}\\s]+"), " ")
                .trim()
                .take(MAX_TITLE)
        }
    }
}
