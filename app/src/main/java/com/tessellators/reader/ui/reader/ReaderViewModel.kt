package com.tessellators.reader.ui.reader

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.core.net.toUri
import androidx.core.util.forEach
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.pdf.PdfDocument
import androidx.pdf.PdfPasswordException
import com.tessellators.reader.ReaderApp
import com.tessellators.reader.data.DocumentEntity
import com.tessellators.reader.data.DocumentKind
import com.tessellators.reader.doc.pageImageIntent
import com.tessellators.reader.doc.renderPage
import com.tessellators.reader.doc.shareIntent
import com.tessellators.reader.outline.OutlineItem
import com.tessellators.reader.outline.PageImage
import com.tessellators.reader.outline.PageLink
import com.tessellators.reader.text.ProtectedBookException
import com.tessellators.reader.text.TextDocument
import com.tessellators.reader.text.TextSession
import com.tessellators.reader.ui.text.findIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ReaderState {
    data object Loading : ReaderState
    data class Ready(
        val document: PdfDocument,
        val title: String,
        val firstPageWidth: Int,
        /** Opened with a password. Such files get no thumbnail and cannot be printed. */
        val protected: Boolean,
    ) : ReaderState
    /** A Markdown file or a book. */
    data class Text(val document: TextDocument, val title: String, val kind: DocumentKind) : ReaderState
    /** A book that only the programs of its shop can open. */
    data object CopyProtected : ReaderState
    /** [attempt] makes every wrong password a new state, even when Loading in between is never drawn. */
    data class PasswordRequired(val attempt: Int) : ReaderState
    data object Failed : ReaderState
}

/** In a PDF, [areas] of a page. In a text, [length] characters from [start] in text number [part] of a block. */
data class Match(
    val page: Int, val areas: List<RectF> = emptyList(), val part: Int = 0, val start: Int = 0, val length: Int = 0,
)

data class SearchState(
    val query: String = "",
    val matches: List<Match> = emptyList(),
    val current: Int = -1,
    val running: Boolean = false,
    val failed: Boolean = false,
)

/**
 * Holds the open document. Scoped to the activity so it survives rotation; [bind] switches
 * documents and [release] closes the current one when the reader is left.
 */
class ReaderViewModel(private val app: ReaderApp) : ViewModel() {

    private val dao = app.database.documents()

    private val _state = MutableStateFlow<ReaderState>(ReaderState.Loading)
    val state: StateFlow<ReaderState> = _state.asStateFlow()

    /** The document's own page mode, or null for the default from Settings. */
    private val _pageMode = MutableStateFlow<PageMode?>(null)
    val pageMode: StateFlow<PageMode?> = _pageMode.asStateFlow()

    private val _outline = MutableStateFlow<List<OutlineItem>>(emptyList())
    val outline: StateFlow<List<OutlineItem>> = _outline.asStateFlow()

    /** In-document links by page. The renderer only reports some kinds, these are all of them. */
    private var links: Map<Int, List<PageLink>> = emptyMap()

    fun linkAt(page: Int, x: Float, y: Float): PageLink? = links[page]?.firstOrNull { it.contains(x, y) }

    /** Images by page, null until the file has been looked through. */
    private val _images = MutableStateFlow<Map<Int, List<PageImage>>?>(null)
    val images: StateFlow<Map<Int, List<PageImage>>?> = _images.asStateFlow()
    private val photos = HashMap<Int, List<RectF>>()

    /** The images of a page that are photos, in PDF points. Pages without images are never drawn for this. */
    suspend fun photos(page: Int): List<RectF> {
        photos[page]?.let { return it }
        val document = (_state.value as? ReaderState.Ready)?.document ?: return emptyList()
        val images = _images.value?.get(page) ?: return emptyList()
        val info = try {
            document.getPageInfo(page)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return emptyList()
        }
        val look = look(document, page) ?: return emptyList()
        val w = info.width.toFloat()
        val h = info.height.toFloat()
        return withContext(Dispatchers.Default) {
            images.map { it.area }
                .filter { (l, t, r, b) -> look.isPhoto(l / w, t / h, r / w, b / h) }
                .map { (l, t, r, b) -> RectF(l, t, r, b) }
        }.also { if (_state.value.let { s -> s is ReaderState.Ready && s.document === document }) photos[page] = it }
    }

    /** Left and right edge of the content of [page] and the next one, in PDF points. */
    suspend fun contentEdges(page: Int): ClosedFloatingPointRange<Float>? {
        val document = (_state.value as? ReaderState.Ready)?.document ?: return null
        // Books often mirror their margins, so one page alone would cut off the other.
        val edges = (page..minOf(page + 1, document.pageCount - 1)).mapNotNull { p ->
            val width = try {
                document.getPageInfo(p).width.toFloat()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@mapNotNull null
            }
            look(document, p)?.let { withContext(Dispatchers.Default) { it.contentEdges() } }
                ?.let { it.start * width to it.endInclusive * width }
        }
        return if (edges.isEmpty()) null else edges.minOf { it.first }..edges.maxOf { it.second }
    }

    private suspend fun look(document: PdfDocument, page: Int): PageLook? {
        val small = document.renderPage(page, LOOK_WIDTH) ?: return null
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        return PageLook(pixels, small.width, small.height)
    }

    /** null while search is closed. */
    private val _search = MutableStateFlow<SearchState?>(null)
    val search: StateFlow<SearchState?> = _search.asStateFlow()

    /** Where to go back to after a jump, or null. */
    private val _returnTo = MutableStateFlow<ReadingPosition?>(null)
    val returnTo: StateFlow<ReadingPosition?> = _returnTo.asStateFlow()

    var position = ReadingPosition(0)
        private set
    private var saved = position

    private var fingerprint: String? = null
    private var attempts = 0
    private var loadJob: Job? = null
    private var saveJob: Job? = null
    private var searchJob: Job? = null

    /** The document is on screen. */
    fun onShown() = app.openingMark.end()

    /** Ends opening with a screen that says why. */
    private fun refuse(state: ReaderState) {
        _state.value = state
        app.openingMark.end()
    }

    private fun outOfMemory() {
        closeSession()
        refuse(ReaderState.Failed)
    }

    fun bind(fingerprint: String) {
        if (fingerprint == this.fingerprint) {
            if (_state.value != ReaderState.Loading) app.openingMark.end()
            return
        }
        release()
        this.fingerprint = fingerprint
        load(fingerprint, password = null)
    }

    /** The password is only passed on to the renderer, never stored. */
    fun unlock(password: String) {
        fingerprint?.let { load(it, password) }
    }

    private fun load(fingerprint: String, password: String?) {
        loadJob?.cancel()
        app.openingMark.begin(fingerprint)
        _state.value = ReaderState.Loading
        loadJob = viewModelScope.launch {
            var opened: PdfDocument? = null
            try {
                val entity = dao.get(fingerprint)
                if (entity == null) {
                    refuse(ReaderState.Failed)
                    return@launch
                }
                if (entity.type != DocumentKind.Pdf) return@launch loadText(entity)
                val document = app.pdfLoader.openDocument(entity.uri.toUri(), password)
                opened = document
                if (document.pageCount <= 0) {
                    document.close()
                    refuse(ReaderState.Failed)
                    return@launch
                }
                val width = document.getPageInfo(0).width
                position = ReadingPosition(entity.lastPage, entity.pageX, entity.pageY, entity.zoom)
                saved = position
                _pageMode.value = PageMode.of(entity.pageMode)
                _state.value = ReaderState.Ready(
                    document, entity.title, width, protected = password != null,
                )
                if (entity.pageCount != document.pageCount) dao.setPageCount(fingerprint, document.pageCount)
            } catch (e: CancellationException) {
                if (_state.value !is ReaderState.Ready) opened?.close()
                throw e
            } catch (_: PdfPasswordException) {
                refuse(ReaderState.PasswordRequired(if (password == null) 0 else ++attempts))
                return@launch
            } catch (_: Exception) {
                // Corrupt files, revoked permissions and renderer failures all end on the same calm screen.
                opened?.close()
                refuse(ReaderState.Failed)
                return@launch
            } catch (_: OutOfMemoryError) {
                opened?.close()
                outOfMemory()
                return@launch
            }
            if (password == null) afterOpening(fingerprint, opened)
        }
    }

    // ---- Markdown and books -------------------------------------------------------------------

    private var session: TextSession? = null

    /** Pictures that were on screen lately, so that scrolling back does not decode them again. */
    private val pictures = object : LruCache<String, Bitmap>(PICTURE_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    private suspend fun loadText(entity: DocumentEntity) {
        // Read fresh each time: a private copy may have replaced the original address since opening.
        val own = TextSession(app) { dao.get(entity.fingerprint)?.let { openFile(it.uri.toUri()) } }
        session = own
        try {
            val document = own.document(entity.type)
            position = ReadingPosition(entity.lastPage.coerceIn(0, maxOf(0, document.blocks.size - 1)), entity.pageX, entity.pageY)
            saved = position
            _pageMode.value = PageMode.of(entity.pageMode)
            _outline.value = document.outline
            _state.value = ReaderState.Text(document, entity.copy(bookTitle = document.title).title, entity.type)
            if (entity.bookTitle != document.title) dao.setBookTitle(entity.fingerprint, document.title)
            if (entity.pageCount != document.blocks.size) dao.setPageCount(entity.fingerprint, document.blocks.size)
            document.cover?.let { cover -> optional { app.thumbnails.ensure(entity.fingerprint) { own.picture(cover, it) } } }
        } catch (_: ProtectedBookException) {
            closeSession()
            refuse(ReaderState.CopyProtected)
        }
    }

    fun knownPicture(name: String): Bitmap? = pictures.get(name)

    suspend fun picture(name: String, width: Int): Bitmap? {
        pictures.get(name)?.let { return it }
        val own = session ?: return null
        val picture = try {
            own.picture(name, width)
        } catch (_: OutOfMemoryError) {
            // Once more without the pictures that are only kept to save time.
            pictures.evictAll()
            try {
                own.picture(name, width)
            } catch (_: OutOfMemoryError) {
                outOfMemory()
                null
            }
        }
        return picture?.also { pictures.put(name, it) }
    }

    private fun closeSession() {
        session?.close()
        session = null
        pictures.evictAll()
    }

    private suspend fun afterOpening(fingerprint: String, document: PdfDocument) {
        optional {
            val file = withContext(Dispatchers.IO) { openFile(document.uri) }
            if (file != null) {
                _images.value = app.outlines.load(
                    file,
                    onOutline = { items -> _outline.value = items.filter { it.page < document.pageCount } },
                    onLinks = { all -> links = all.filter { it.target < document.pageCount }.groupBy { it.page } },
                ).groupBy { it.page }
            }
        }
        optional { app.thumbnails.ensure(fingerprint) { document.renderPage(0, it) } }
    }

    /** Extras must never take the reader down with them. */
    private suspend fun optional(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The document stays readable without a thumbnail or table of contents.
        } catch (_: OutOfMemoryError) {
            // Just as well.
        }
    }

    private fun openFile(uri: Uri): ParcelFileDescriptor? = app.contentResolver.openFileDescriptor(uri, "r")

    // ---- Position -----------------------------------------------------------------------------

    fun onMoved(position: ReadingPosition) {
        this.position = position
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(SAVE_DELAY_MS)
            savePosition()
        }
    }

    /** Runs in the app scope, so it completes even while the activity is going away. */
    fun savePosition() {
        saveJob?.cancel()
        val fp = fingerprint ?: return
        val p = position
        if (p == saved || (_state.value !is ReaderState.Ready && _state.value !is ReaderState.Text)) return
        saved = p
        app.scope.launch { dao.setPosition(fp, p.page, p.x, p.y, p.zoom) }
    }

    /** Remembers where a jump started. Several jumps in a row lead back to the first start. */
    fun onJump(from: ReadingPosition) {
        if (_returnTo.value == null) _returnTo.value = from
    }

    fun clearReturn() {
        _returnTo.value = null
    }

    fun setPageMode(mode: PageMode) {
        _pageMode.value = mode
        val fp = fingerprint ?: return
        app.scope.launch { dao.setPageMode(fp, mode.name) }
    }

    // ---- Share, copy, print -------------------------------------------------------------------

    /** Read fresh: a private copy may have replaced the original address since opening. */
    suspend fun entity(): DocumentEntity? = fingerprint?.let { dao.get(it) }

    suspend fun shareIntent(): Intent? = entity()?.shareIntent(app)

    suspend fun pageImageIntent(page: Int): Intent? {
        val ready = _state.value as? ReaderState.Ready ?: return null
        val fp = fingerprint ?: return null
        return ready.document.pageImageIntent(app, app.sharedPages, fp, ready.title, page)
    }

    suspend fun saveCopy(to: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val from = entity()?.uri?.toUri() ?: return@withContext false
            val input = app.contentResolver.openInputStream(from) ?: return@withContext false
            input.use { source ->
                val output = app.contentResolver.openOutputStream(to, "wt") ?: return@withContext false
                output.use { source.copyTo(it) }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    // ---- Search -------------------------------------------------------------------------------

    fun openSearch() {
        if (_search.value == null) _search.value = SearchState()
    }

    fun closeSearch() {
        searchJob?.cancel()
        _search.value = null
    }

    /** Searches from the current page onwards, then wraps, so the nearest match appears first. */
    fun search(query: String) {
        searchJob?.cancel()
        if (query.isBlank()) {
            _search.value = SearchState(query)
            return
        }
        (_state.value as? ReaderState.Text)?.let { return searchText(it.document, query) }
        val document = (_state.value as? ReaderState.Ready)?.document ?: return
        _search.value = SearchState(query, running = true)
        val from = position.page
        searchJob = viewModelScope.launch {
            delay(SEARCH_DELAY_MS)
            val before = ArrayList<Match>()
            val after = ArrayList<Match>()
            fun publish(running: Boolean) {
                val old = _search.value ?: return
                val matches = before + after
                val chosen = old.matches.getOrNull(old.current)
                val current = when {
                    matches.isEmpty() -> -1
                    chosen != null -> matches.indexOfFirst { it === chosen }
                    after.isNotEmpty() -> before.size
                    running -> -1 // the wrap-around is still looking for the first match
                    else -> 0
                }
                _search.value = old.copy(matches = matches, current = current, running = running)
            }
            suspend fun scan(pages: IntRange, into: MutableList<Match>) {
                for (chunk in pages.step(CHUNK)) {
                    val range = chunk..minOf(chunk + CHUNK - 1, pages.last)
                    document.searchDocument(query, range).forEach { page, found ->
                        found.forEach { into += Match(page, it.bounds) }
                    }
                    publish(running = true)
                    if (before.size + after.size >= MAX_MATCHES) return
                }
            }
            try {
                scan(from..<document.pageCount, after)
                if (from > 0) scan(0..<from, before)
                publish(running = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _search.value = _search.value?.copy(running = false, failed = true)
            }
        }
    }

    private fun searchText(document: TextDocument, query: String) {
        _search.value = SearchState(query, running = true)
        val from = position.page
        searchJob = viewModelScope.launch {
            delay(SEARCH_DELAY_MS)
            val matches = withContext(Dispatchers.Default) { findIn(document.blocks, query, MAX_MATCHES) }
            val current = if (matches.isEmpty()) -1 else matches.indexOfFirst { it.page >= from }.coerceAtLeast(0)
            _search.value = SearchState(query, matches, current)
        }
    }

    fun stepMatch(forward: Boolean) {
        val s = _search.value ?: return
        if (s.matches.isEmpty()) return
        val next = if (s.current < 0) 0 else (s.current + if (forward) 1 else -1).mod(s.matches.size)
        _search.value = s.copy(current = next)
    }

    // ---- Lifecycle ----------------------------------------------------------------------------

    fun release() {
        savePosition()
        loadJob?.cancel()
        closeSearch()
        (_state.value as? ReaderState.Ready)?.document?.close()
        closeSession()
        _state.value = ReaderState.Loading
        _outline.value = emptyList()
        links = emptyMap()
        _images.value = null
        photos.clear()
        _pageMode.value = null
        _returnTo.value = null
        position = ReadingPosition(0)
        saved = position
        fingerprint = null
    }

    override fun onCleared() {
        release()
    }

    private companion object {
        const val SAVE_DELAY_MS = 500L
        const val SEARCH_DELAY_MS = 250L
        const val CHUNK = 12
        const val LOOK_WIDTH = 240
        const val PICTURE_CACHE_BYTES = 64 * 1024 * 1024
        const val MAX_MATCHES = 5_000
    }
}
