package com.tessellators.reader.ui.reader

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.util.SparseArray
import android.view.ContextThemeWrapper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.core.util.forEach
import androidx.core.view.doOnLayout
import androidx.pdf.PdfDocument
import androidx.pdf.PdfPoint
import androidx.pdf.view.PdfView
import com.tessellators.reader.R
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The library viewer plus what the reader needs and the library does not offer: exact positions,
 * page turns, a tap callback and the dimming swipe. Everything else (scroll, fling, pinch,
 * double-tap, selection, links) is the library's own behaviour.
 *
 * The theme wrapper matters: the library reports render errors in a Snackbar, which throws under
 * any theme that is not a Material Components theme.
 */
@SuppressLint("ViewConstructor")
class ReaderPdfView(
    context: Context,
    document: PdfDocument,
    /** Width of the first page in PDF points; zoom is expressed relative to fitting it. */
    private val firstPageWidth: Int,
    private val perRow: Int,
    topPadding: Int,
    bottomPadding: Int,
    start: ReadingPosition,
    private val listener: Listener,
) : PdfView(ContextThemeWrapper(context, R.style.PdfViewTheme)) {

    interface Listener {
        fun onMoved(position: ReadingPosition)
        fun onReady()
        /** The start position is laid out and drawn, which can be later than [onReady] for a slow file. */
        fun onShown()
        /** A single tap that did not end a text selection. [before] is where the reader was. */
        fun onTap(point: PdfPoint?, before: ReadingPosition)
        fun onDimStart()
        /** [delta] is a share of the full range, positive for brighter. */
        fun onDim(delta: Float)
        fun onDimEnd()
    }

    var dimGesture = true

    /** How pages are coloured. Applied while drawing, so switching never renders a page again. */
    var mode = PageMode.Original
        set(value) {
            if (field == value) return
            field = value
            filters = value.matrices.map { m -> Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(m)) } }
            photoPaint = value.photoLight?.let { light ->
                Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(light, light, light, 1f) }) }
            }
            invalidate()
        }
    private var filters = emptyList<Paint>()
    private var photoPaint: Paint? = null

    /** Areas in PDF points that keep their own colours in the inverted modes, by page. */
    private val photos = SparseArray<List<RectF>>()

    fun setPhotos(page: Int, areas: List<RectF>) {
        if (photos[page].orEmpty() == areas) return
        photos.put(page, areas)
        invalidate()
    }

    private val spans = ArrayList<PageSpan>()
    private val rects = SparseArray<RectF>()
    private var target: ReadingPosition? = null
    var ready = false
        private set
    private var contentShown = false
    private var shown = false

    var position = start
        private set

    private val pageCount = document.pageCount
    private val areaBottom get() = (height - paddingBottom).toFloat()
    private val fitZoom: Float
        get() {
            val content = firstPageWidth * perRow + if (perRow > 1) PAGE_GAP else 0
            return if (width > 0 && content > 0) width.toFloat() / content else 1f
        }

    init {
        setPadding(0, topPadding, 0, bottomPadding)
        clipToPadding = false
        pagesPerRow = perRow
        // The gap is in PDF points: the library scales it together with the pages.
        verticalPageSpacing = PAGE_GAP
        horizontalPageSpacing = PAGE_GAP
        addOnViewportChangedListener(object : OnViewportChangedListener {
            override fun onViewportChanged(
                firstVisiblePage: Int, visiblePagesCount: Int, pageLocations: SparseArray<RectF>, zoomLevel: Float,
            ) = onViewport(pageLocations, zoomLevel)
        })
        addOnFirstContentLoadListener { contentShown = true; reportShown(); reportReady() }
        pdfDocument = document
        hideLibraryScroller()
        doOnLayout {
            minZoom = fitZoom / 2
            maxZoom = fitZoom * 8
            // The library would fit the whole page, which is tiny in landscape.
            moveTo(if (start.zoom > 0f) start else start.copy(zoom = 1f))
        }
        // Never leave the page covered for long. A pending target stays pending, so a slow file still
        // arrives at its saved position and nothing is saved over it.
        postDelayed({ if (!ready) { ready = true; listener.onReady() } }, READY_TIMEOUT_MS)
    }

    /**
     * On a cold start the system bar sizes arrive after the first layout. The content moves with the
     * padding, so the position, which counts from the padding, stays the same.
     */
    fun setBars(top: Int, bottom: Int) {
        if (top == paddingTop && bottom == paddingBottom) return
        val moved = (top - paddingTop).toFloat()
        setPadding(0, top, 0, bottom)
        rects.forEach { _, r -> r.offset(0f, moved) }
        for (i in spans.indices) spans[i] = spans[i].run { copy(top = this.top + moved, bottom = this.bottom + moved) }
    }

    /** One scroll control is enough, and the app has its own. The setting has no public equivalent. */
    @SuppressLint("RestrictedApi")
    private fun hideLibraryScroller() {
        fastScrollVisibility = FastScrollVisibility.ALWAYS_HIDE
    }

    // ---- Colours ------------------------------------------------------------------------------

    @SuppressLint("DrawAllocation", "WrongCall")
    override fun onDraw(canvas: Canvas) {
        if (filters.isEmpty()) return super.onDraw(canvas)
        val left = scrollX.toFloat()
        val top = scrollY.toFloat()
        // One layer inside the other: the first matrix has to be applied first.
        filters.asReversed().forEach { canvas.saveLayer(left, top, left + width, top + height, it) }
        super.onDraw(canvas)
        repeat(filters.size) { canvas.restore() }

        val paint = photoPaint ?: return
        rects.forEach { page, _ ->
            photos[page].orEmpty().forEach { area ->
                val from = pdfToViewPoint(PdfPoint(page, area.left, area.top))
                val to = pdfToViewPoint(PdfPoint(page, area.right, area.bottom))
                if (from != null && to != null && to.x > 0 && to.y > 0 && from.x < width && from.y < height) {
                    val shown = RectF(from.x + left, from.y + top, to.x + left, to.y + top)
                    canvas.saveLayer(shown, paint)
                    canvas.clipRect(shown)
                    super.onDraw(canvas)
                    canvas.restore()
                }
            }
        }
    }

    // ---- Position -----------------------------------------------------------------------------

    /** Goes to an exact position. Pages that are not laid out yet are waited for by the library. */
    fun moveTo(to: ReadingPosition) {
        val wanted = to.copy(page = to.page.coerceIn(0, maxOf(0, pageCount - 1)))
        if (to.zoom > 0f) zoom = (to.zoom * fitZoom).coerceIn(minZoom, maxZoom)
        target = wanted
        // The library centres this point; onViewport then corrects to the exact position.
        scrollToPosition(PdfPoint(wanted.page, wanted.x.coerceAtLeast(0f), wanted.y.coerceAtLeast(0f)))
        settle()
    }

    fun moveToPage(page: Int) = moveTo(ReadingPosition(page, x = position.x))

    /** Makes a vertical strip of the page, in PDF points, as wide as the screen. */
    fun fitWidth(left: Float, right: Float) = moveTo(
        position.copy(x = left, zoom = (firstPageWidth / (right - left)).coerceAtLeast(1f))
    )

    /** Scrolls so that the area is comfortably visible, unless it already is. */
    fun reveal(page: Int, area: RectF) {
        val at = rects[page]
        if (target == null && at != null) {
            val top = at.top + area.top * zoom
            val left = at.left + area.left * zoom
            val right = at.left + area.right * zoom
            if (top > paddingTop && top < paddingTop + areaBottom / 2 && left >= 0 && right <= width) return
        }
        val visibleWidth = width / zoom
        val x = if (position.zoom <= 1.01f) position.x else area.centerX() - visibleWidth / 2
        moveTo(ReadingPosition(page, x, area.top - (areaBottom - paddingTop) / 4 / zoom))
    }

    /** Next or previous page, or most of a screen while a page is larger than the screen. */
    fun turnPage(forward: Boolean) {
        val step = ((areaBottom - paddingTop) * 0.9f).roundToInt()
        val anchor = spans.firstOrNull { it.bottom > paddingTop + 2 } ?: return
        val row = anchor.page - anchor.page % perRow
        if (forward) {
            if (anchor.bottom > areaBottom + 2) scrollBy(0, step)
            else if (row + perRow < pageCount) moveToPage(row + perRow)
        } else {
            val above = paddingTop - anchor.top
            if (above > step) scrollBy(0, -step)
            else if (above > 2) moveToPage(row)
            else if (row > 0) moveToPage(row - perRow)
        }
    }

    private fun onViewport(locations: SparseArray<RectF>, zoomLevel: Float) {
        spans.clear()
        rects.clear()
        locations.forEach { number, r ->
            // Locations are pooled by the library and exclude the top padding.
            val rect = RectF(r).apply { offset(0f, paddingTop.toFloat()) }
            rects.put(number, rect)
            spans += PageSpan(number, rect.top, rect.bottom)
        }
        if (settle()) return // scrolling reported the new viewport already
        if (target != null || spans.isEmpty() || width == 0) return
        val page = currentPage(spans, paddingTop.toFloat(), areaBottom, pageCount)
        val at = rects[page] ?: return
        val relative = zoomLevel / fitZoom
        position = ReadingPosition(
            page = page,
            x = -at.left / zoomLevel,
            y = (paddingTop - at.top) / zoomLevel,
            zoom = if (abs(relative - 1f) < 0.01f) 1f else relative,
        )
        reportShown()
        if (ready) listener.onMoved(position) else reportReady()
    }

    /** Once the target page is on screen, moves the remaining distance. True if that scrolled. */
    private fun settle(): Boolean {
        val to = target ?: return false
        val at = rects[to.page]?.takeIf { it.height() > 0 } ?: return false
        target = null
        val fits = abs(zoom / fitZoom - 1f) < 0.01f
        val dx = if (fits) -scrollX else (at.left + to.x * zoom).roundToInt()
        val dy = (at.top - paddingTop + to.y * zoom).roundToInt()
        val before = scrollX to scrollY
        if (dx != 0 || dy != 0) scrollBy(dx, dy)
        if (before != scrollX to scrollY) return true
        return false
    }

    private fun reportShown() {
        if (shown || !contentShown || target != null) return
        shown = true
        listener.onShown()
    }

    private fun reportReady() {
        if (ready || !contentShown || target != null) return
        ready = true
        listener.onReady()
        listener.onMoved(position)
    }

    // ---- Touch --------------------------------------------------------------------------------

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val down = PointF()
    private var dimCandidate = false
    private var dimming = false
    private var lastY = 0f
    private var positionAtDown = start
    private var selectionAtDown = false

    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (!selectionAtDown) listener.onTap(viewToPdfPoint(e.x, e.y), positionAtDown)
            return true
        }
    })

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                down.set(event.x, event.y)
                dimming = false
                // The second tap of a double tap must not overwrite where the first one started.
                positionAtDown = position
                selectionAtDown = currentSelection != null
                dimCandidate = dimGesture && !selectionAtDown && event.x < width * Dimmer.ZONE
                if (ready) target = null
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (!dimming) dimCandidate = false
            MotionEvent.ACTION_MOVE -> if (dimCandidate && !dimming) {
                val dx = abs(event.x - down.x)
                val dy = abs(event.y - down.y)
                val held = event.eventTime - event.downTime > ViewConfiguration.getLongPressTimeout()
                if (held || (dx > slop && dx > dy)) {
                    dimCandidate = false
                } else if (dy > slop) {
                    dimming = true
                    lastY = event.y
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    taps.onTouchEvent(cancel)
                    cancel.recycle()
                    parent?.requestDisallowInterceptTouchEvent(true)
                    listener.onDimStart()
                }
            }
        }
        if (dimming) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    listener.onDim((lastY - event.y) / (height * Dimmer.TRAVEL))
                    lastY = event.y
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dimming = false
                    dimCandidate = false
                    listener.onDimEnd()
                }
            }
            return true
        }
        taps.onTouchEvent(event)
        return super.dispatchTouchEvent(event)
    }

    private companion object {
        const val PAGE_GAP = 8
        const val READY_TIMEOUT_MS = 6_000L
    }
}
