package com.tessellators.reader.ui.reader

/**
 * Where the reader is. [x] and [y] are the point of [page] at the top left of the reading area, in
 * PDF points (y can be negative when the page starts further down). [zoom] is relative to fitting
 * the width, so a position survives rotation and other screens. 0 means never saved.
 */
data class ReadingPosition(val page: Int, val x: Float = 0f, val y: Float = 0f, val zoom: Float = 0f)

/** Vertical extent of a page on screen, in pixels. */
data class PageSpan(val page: Int, val top: Float, val bottom: Float)

/**
 * The page the user would say they are on: the first one that shows at least half of itself or fills
 * half of the reading area. The last page wins once its end is visible, so progress can reach 100 %.
 */
fun currentPage(visible: List<PageSpan>, areaTop: Float, areaBottom: Float, pageCount: Int): Int {
    if (visible.isEmpty()) return 0
    val last = visible.last()
    val atStart = visible.first().let { it.page == 0 && it.top >= areaTop - 1 }
    if (!atStart && last.page == pageCount - 1 && last.bottom <= areaBottom + 1) return last.page
    fun shown(p: PageSpan) = minOf(p.bottom, areaBottom) - maxOf(p.top, areaTop)
    val enough = visible.firstOrNull { shown(it) >= minOf(it.bottom - it.top, areaBottom - areaTop) / 2 - 1 }
    return (enough ?: visible.maxBy(::shown)).page
}
