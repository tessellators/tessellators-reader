package com.tessellators.reader.ui.reader

import kotlin.math.abs

/**
 * What a small rendering of a page tells about it: which images are photos and where the margins
 * end. Works on ARGB pixels, so it is unit tested without Android.
 */
class PageLook(private val pixels: IntArray, val width: Int, val height: Int) {

    init { require(pixels.size == width * height) }

    /**
     * True for pictures that look wrong with inverted colours. Charts, scanned text and screenshots
     * are mostly paper-white and stay inverted, because they would glare on a dark page.
     * The area is given as shares of the page.
     */
    fun isPhoto(left: Float, top: Float, right: Float, bottom: Float): Boolean {
        val xs = (left * width).toInt().coerceIn(0, width - 1)..(right * width).toInt().coerceIn(0, width - 1)
        val ys = (top * height).toInt().coerceIn(0, height - 1)..(bottom * height).toInt().coerceIn(0, height - 1)
        var paper = 0
        var pale = 0
        for (y in ys) for (x in xs) {
            val p = pixels[y * width + x]
            val light = luminance(p)
            if (light > 0.6f) pale++
            if (light > 0.85f && saturation(p) < 0.15f) paper++
        }
        val all = xs.count() * ys.count()
        // Something that fills the page is usually a scan, and old paper is more yellow than white.
        val fillsPage = (right - left) * (bottom - top) > 0.6f
        return if (fillsPage) pale < all * 0.25f else paper < all * 0.4f
    }

    /**
     * Left and right edge of the content as shares of the page width, or null for an empty page.
     * Lone dark dots, as scans have them, do not count.
     */
    fun contentEdges(): ClosedFloatingPointRange<Float>? {
        val background = background()
        val needed = maxOf(2, height / 200)
        fun used(x: Int) = (0 until height).count { y -> differs(pixels[y * width + x], background) } >= needed
        val first = (0 until width).firstOrNull(::used) ?: return null
        val last = (width - 1 downTo first).first(::used)
        return first.toFloat() / width..(last + 1).toFloat() / width
    }

    /** The most common corner colour. */
    private fun background(): Int {
        val corners = listOf(pixels[0], pixels[width - 1], pixels[pixels.size - width], pixels[pixels.size - 1])
        return corners.maxBy { c -> corners.count { !differs(it, c) } }
    }

    private fun differs(a: Int, b: Int) =
        abs(red(a) - red(b)) + abs(green(a) - green(b)) + abs(blue(a) - blue(b)) > 60

    private fun red(p: Int) = p shr 16 and 0xFF
    private fun green(p: Int) = p shr 8 and 0xFF
    private fun blue(p: Int) = p and 0xFF
    private fun luminance(p: Int) = (0.213f * red(p) + 0.715f * green(p) + 0.072f * blue(p)) / 255f
    private fun saturation(p: Int): Float {
        val max = maxOf(red(p), green(p), blue(p))
        return if (max == 0) 0f else (max - minOf(red(p), green(p), blue(p))) / max.toFloat()
    }
}
