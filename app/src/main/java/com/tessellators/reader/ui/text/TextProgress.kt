package com.tessellators.reader.ui.text

import com.tessellators.reader.text.Block
import com.tessellators.reader.text.BlockKind
import com.tessellators.reader.ui.reader.Match
import com.tessellators.reader.ui.reader.ReadingPosition

/**
 * How far a text has been read. A text has no pages and only the blocks on screen are laid out, so the
 * length of the blocks stands in for their height.
 */
class TextProgress(blocks: List<Block>) {
    /** Sum of the weights before each block, and of all at the end. */
    private val before = DoubleArray(blocks.size + 1)

    init {
        blocks.forEachIndexed { i, b -> before[i + 1] = before[i] + weight(b) }
    }

    private fun weight(b: Block): Double = when (b.kind) {
        BlockKind.Image -> 600.0
        BlockKind.Table -> b.texts.sumOf { it.text.length } * 1.5 + b.texts.size / maxOf(1, b.level) * 30
        BlockKind.Code -> b.texts[0].text.count { it == '\n' } * 30.0 + 60
        else -> b.texts.sumOf { it.text.length } + 40.0
    }

    /** What is on screen, from ([first], share of it above the top) to ([last], share of it above the bottom). */
    fun visible(first: Int, firstShare: Float, last: Int, lastShare: Float): Double = at(last, lastShare) - at(first, firstShare)

    private fun at(block: Int, share: Float) = before[block] + (before[block + 1] - before[block]) * share.coerceIn(0f, 1f)

    /** 0 at the start, 1 when the end is on screen. */
    fun share(first: Int, firstShare: Float, visible: Double): Float {
        val room = before.last() - visible
        return if (room <= 0) 1f else (at(first, firstShare) / room).toFloat().coerceIn(0f, 1f)
    }

    /** The place that [share] stands for: the opposite of [share]. */
    fun place(share: Float, visible: Double): ReadingPosition {
        if (before.size < 2) return ReadingPosition(0)
        val wanted = (before.last() - visible).coerceAtLeast(0.0) * share.coerceIn(0f, 1f)
        val found = before.binarySearch(wanted).let { if (it < 0) -it - 2 else it }.coerceIn(0, before.size - 2)
        val part = (wanted - before[found]) / (before[found + 1] - before[found])
        return ReadingPosition(found, share, part.toFloat().coerceIn(0f, 1f))
    }
}

/** Every place where [query] occurs, in reading order, no matter how it is capitalised. */
fun findIn(blocks: List<Block>, query: String, limit: Int): List<Match> = buildList {
    blocks.forEachIndexed { number, block ->
        block.texts.forEachIndexed { part, rich ->
            var at = rich.text.indexOf(query, ignoreCase = true)
            while (at >= 0) {
                add(Match(number, part = part, start = at, length = query.length))
                if (size >= limit) return@buildList
                at = rich.text.indexOf(query, at + query.length, ignoreCase = true)
            }
        }
    }
}
