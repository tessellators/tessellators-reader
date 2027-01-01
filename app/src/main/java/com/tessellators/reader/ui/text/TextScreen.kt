package com.tessellators.reader.ui.text

import android.content.ActivityNotFoundException
import android.net.Uri
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tessellators.reader.MainActivity
import com.tessellators.reader.R
import com.tessellators.reader.ReaderApp
import com.tessellators.reader.settings.Settings
import com.tessellators.reader.text.Block
import com.tessellators.reader.ui.reader.*
import com.tessellators.reader.ui.theme.ReaderTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private enum class Panel { Modes, Size }

/** Reads a Markdown file or a book: the same controls as for a PDF, over text that fits every screen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TextScreen(
    ready: ReaderState.Text,
    vm: ReaderViewModel,
    settings: Settings,
    darkTheme: Boolean,
    onSettings: () -> Unit,
    onExit: () -> Unit,
) {
    val activity = LocalActivity.current ?: return
    val app = LocalContext.current.applicationContext as ReaderApp
    val scope = rememberCoroutineScope()
    val document = ready.document
    val blocks = document.blocks

    val ownMode by vm.pageMode.collectAsStateWithLifecycle()
    val mode = ownMode ?: settings.defaultPageMode.resolve(isSystemInDarkTheme())
    // There is no page to leave as it was made: Original is ink on white, so the controls are light as well.
    val dark = mode.dark ?: false
    val ink = remember(mode) { TextInk.of(mode) }
    val outline by vm.outline.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val returnTo by vm.returnTo.collectAsStateWithLifecycle()

    val list = rememberLazyListState(vm.position.page)
    val measure = remember(document) { TextProgress(blocks) }
    var covered by remember { mutableStateOf(true) }
    var block by remember { mutableIntStateOf(vm.position.page) }
    var progress by remember { mutableFloatStateOf(vm.position.x) }
    var onScreen by remember { mutableStateOf(0.0) }
    var scrollable by remember { mutableStateOf(false) }
    var chrome by remember { mutableStateOf(false) }
    var interactions by remember { mutableIntStateOf(0) }
    var menuOpen by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    var contentsOpen by rememberSaveable { mutableStateOf(false) }
    var link by remember { mutableStateOf<Uri?>(null) }
    var jumps by remember { mutableIntStateOf(0) }
    var showReturn by remember { mutableStateOf(false) }
    var cardHeight by remember { mutableIntStateOf(0) }
    val aboveCard = with(LocalDensity.current) { cardHeight.toDp() } + 16.dp
    val snackbar = remember { SnackbarHostState() }
    fun say(text: String) { scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(text) } }

    val touchExploration = rememberTouchExploration(activity)
    val chromeVisible = (chrome || touchExploration) && search == null

    // ---- Position -----------------------------------------------------------------------------

    /** Kept here as well as in the settings, so that size and position change in the same frame. */
    var scale by remember { mutableFloatStateOf(settings.textScale) }
    /** Where to go once the layout is done. While this is set, nothing on the way there counts as reading. */
    var target by remember { mutableStateOf<ReadingPosition?>(vm.position) }
    LaunchedEffect(target, scale) {
        val to = target ?: return@LaunchedEffect
        list.goTo(to)
        target = null
        covered = false
    }
    LaunchedEffect(covered) {
        if (covered) return@LaunchedEffect
        repeat(2) { withFrameNanos {} } // the text is drawn after the first of them
        vm.onShown()
    }
    LaunchedEffect(list, measure) {
        snapshotFlow { if (target == null) list.place(measure) else null }.collect { at ->
            if (at == null) return@collect
            block = at.position.page
            onScreen = at.visible
            scrollable = list.canScrollForward || list.canScrollBackward
            if (scrubbing == null) progress = at.position.x
            vm.onMoved(at.position)
        }
    }

    fun jump(to: Int) {
        vm.onJump(vm.position)
        jumps++
        target = ReadingPosition(to)
    }

    fun resize(by: Int) {
        interactions++
        val next = Settings.TEXT_SCALES.getOrNull(Settings.TEXT_SCALES.indexOf(scale) + by) ?: return
        target = vm.position
        scale = next
        app.scope.launch { app.settings.setTextScale(next) }
    }

    fun turn(forward: Boolean) {
        val info = list.layoutInfo
        val screen = info.viewportEndOffset - info.afterContentPadding
        scope.launch { list.scrollBy(screen * if (forward) 0.9f else -0.9f) }
    }

    // ---- Window -------------------------------------------------------------------------------

    val dimmer = rememberDimmer(activity, app, settings, mode)
    ReaderSystemBars(
        activity, hidden = mode == PageMode.Calm || (!chromeVisible && search == null), darkPages = dark, darkTheme = darkTheme,
    )
    LockedRotation(activity, settings.lockRotation)
    DisposableEffect(settings.volumeKeys) {
        val host = activity as? MainActivity
        host?.onVolumeKey = if (settings.volumeKeys) ::turn else null
        onDispose { host?.onVolumeKey = null }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.savePosition() }
    DisposableEffect(vm) { onDispose { vm.savePosition() } }

    // ---- Timers -------------------------------------------------------------------------------

    LaunchedEffect(chrome, interactions, menuOpen, scrubbing, contentsOpen, link) {
        if (chrome && !menuOpen && scrubbing == null && !contentsOpen && link == null) {
            val manager = activity.getSystemService(AccessibilityManager::class.java)
            delay(manager.getRecommendedTimeoutMillis(CHROME_MS, AccessibilityManager.FLAG_CONTENT_CONTROLS).toLong())
            chrome = false
        }
        if (!chrome) panel = null
    }
    LaunchedEffect(jumps) {
        if (jumps > 0) { showReturn = true; delay(RETURN_MS); showReturn = false }
    }

    // ---- Search -------------------------------------------------------------------------------

    val matches = search?.matches.orEmpty()
    val byBlock = remember(matches) { matches.groupBy { it.page } }
    val match = search?.let { it.matches.getOrNull(it.current) }
    LaunchedEffect(match) {
        if (match == null) return@LaunchedEffect
        vm.onJump(vm.position)
        list.reveal(match, blocks[match.page])
    }

    // ---- Actions ------------------------------------------------------------------------------

    val shareFailed = stringResource(R.string.share_failed)
    val linkBlocked = stringResource(R.string.link_blocked)
    val linkNoApp = stringResource(R.string.link_no_app)
    val linkBeside = stringResource(R.string.link_beside)
    val copyDone = stringResource(R.string.save_copy_done)
    val copyFailed = stringResource(R.string.save_copy_failed)

    val saveCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ready.kind.mimeType)) { to ->
        if (to != null) scope.launch { say(if (vm.saveCopy(to)) copyDone else copyFailed) }
    }

    fun share() = scope.launch {
        try {
            activity.startActivity(vm.shareIntent() ?: throw IllegalStateException("No document"))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            say(shareFailed)
        }
    }

    fun open(to: String) {
        val uri = to.toUri()
        when {
            to.startsWith("#") -> to.drop(1).toIntOrNull()?.takeIf { it in blocks.indices }?.let(::jump)
            // To another file in the same folder, which this app has no permission to see.
            uri.scheme == null -> say(linkBeside)
            else -> link = uri
        }
    }
    val onLink by rememberUpdatedState(::open)

    val reading = buildList {
        if (outline.isNotEmpty()) add(MenuAction(R.string.contents, R.drawable.ic_contents) { contentsOpen = true })
        add(MenuAction(R.string.search, R.drawable.ic_search) { chrome = false; vm.openSearch() })
        add(MenuAction(R.string.text_size, R.drawable.ic_text_size) { interactions++; panel = Panel.Size })
        add(MenuAction(R.string.page_mode, R.drawable.ic_page_mode) { interactions++; panel = Panel.Modes })
    }
    val actions = listOf(
        MenuAction(R.string.share, R.drawable.ic_share) { share() },
        MenuAction(R.string.save_copy, R.drawable.ic_save) {
            scope.launch {
                try {
                    saveCopy.launch(vm.entity()?.fileName ?: return@launch)
                } catch (_: ActivityNotFoundException) {
                    say(copyFailed)
                }
            }
        },
        MenuAction(R.string.settings, R.drawable.ic_settings, onClick = onSettings),
    )

    // ---- Page ---------------------------------------------------------------------------------

    val bars = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout).asPaddingValues()

    ReaderTheme(darkTheme = dark, paper = mode == PageMode.Paper) {
        Box(
            Modifier
                .fillMaxSize()
                .background(ink.paper)
                .then(if (settings.keepAwake) Modifier.keepScreenOn() else Modifier)
        ) {
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .dimGesture(settings.dimGesture, dimmer)
                    .onQuietTap { if (vm.search.value == null) chrome = !chrome },
            ) {
                // Lines longer than this are tiring to read.
                val width = minOf(maxWidth - 48.dp, 640.dp)
                val height = maxHeight
                val look = remember(ink, scale, width, height) {
                    TextLook(ink, scale, width, height, vm::knownPicture, vm::picture) { onLink(it) }
                }
                SelectionContainer {
                    LazyColumn(
                        state = list,
                        contentPadding = PaddingValues(
                            top = bars.calculateTopPadding() + 24.dp, bottom = bars.calculateBottomPadding() + 64.dp,
                        ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(blocks.size, contentType = { blocks[it].kind }) { i ->
                            Box(Modifier.width(width)) {
                                BlockView(blocks[i], blocks.getOrNull(i - 1), blocks.getOrNull(i + 1), look, byBlock[i].orEmpty(), match?.takeIf { it.page == i })
                            }
                        }
                    }
                }
            }
            // Hides the start of the text flashing by while the saved position is being laid out.
            AnimatedVisibility(covered, enter = EnterTransition.None, exit = fadeOut(tween(QUICK_FADE_MS))) {
                Box(Modifier.fillMaxSize().background(ink.paper))
            }

            FadingBar(chromeVisible, Alignment.TopCenter, WindowInsetsSides.Top) {
                TopBar(ready.title, actions, menuOpen, { menuOpen = it }, onExit)
            }
            BottomCard(chromeVisible, Modifier.onSizeChanged { cardHeight = it.height }) {
                if (scrollable) ProgressScrubber(
                    progress = scrubbing ?: progress,
                    onScrub = { to ->
                        if (scrubbing == null) vm.onJump(vm.position)
                        scrubbing = to
                        target = measure.place(to, onScreen)
                    },
                    onScrubEnd = { progress = scrubbing ?: progress; scrubbing = null; jumps++ },
                ) else Spacer(Modifier.heightIn(min = 8.dp))
                when (panel) {
                    Panel.Modes -> ModeSwatches(
                        options = PageMode.entries,
                        selected = mode,
                        mode = { it },
                        label = { it.label },
                        onSelect = { interactions++; vm.setPageMode(it) },
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    Panel.Size -> SizeRow(scale, ::resize)
                    null -> ActionRow(reading)
                }
            }
            FadingBar(search != null, Alignment.TopCenter, WindowInsetsSides.Top) {
                SearchBar(search ?: SearchState(), vm::search, vm::stepMatch, vm::closeSearch)
            }

            ReturnButton(
                text = returnTo?.takeIf { (showReturn || chromeVisible) && scrubbing == null }
                    ?.let { stringResource(R.string.back_to_share, percent(it.x)) },
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                    .padding(bottom = if (chromeVisible) aboveCard else 24.dp),
            ) {
                returnTo?.let { target = it }
                vm.clearReturn()
            }
            DimIndicator(dimmer.indicator) { dimmer.shownLevel }
            SnackbarHost(
                snackbar,
                Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(bottom = if (chromeVisible) aboveCard else 24.dp),
            )
            Spacer(Modifier.fillMaxSize().dimOverlay { dimmer.level })
        }

        if (contentsOpen) {
            ContentsSheet(outline, block, onOpen = { contentsOpen = false; jump(it) }, onDismiss = { contentsOpen = false }, numbers = false)
        }
        link?.let { uri -> LinkQuestion(uri, activity, { say(linkBlocked) }, { say(linkNoApp) }) { link = null } }
    }
    BackHandler(enabled = search != null) { vm.closeSearch() }
}

private const val CHROME_MS = 4_000
private const val RETURN_MS = 8_000L

/** 99 % until the very end, because 100 % means done. */
fun percent(share: Float): Int = if (share >= 1f) 100 else (share * 100).roundToInt().coerceIn(0, 99)

// ---- List -------------------------------------------------------------------------------------

private data class Place(val position: ReadingPosition, val visible: Double)

private fun LazyListState.place(measure: TextProgress): Place? {
    val info = layoutInfo
    val end = info.viewportEndOffset - info.afterContentPadding
    val items = info.visibleItemsInfo.filter { it.size > 0 }
    val first = items.firstOrNull { it.offset + it.size > 0 } ?: return null
    val last = items.lastOrNull { it.offset < end } ?: first
    val above = (-first.offset).coerceAtLeast(0) / first.size.toFloat()
    val visible = measure.visible(first.index, above, last.index, (end - last.offset) / last.size.toFloat())
    val share = when {
        !canScrollForward -> 1f
        !canScrollBackward -> 0f
        // Only the last item on screen can show that the end has come.
        else -> measure.share(first.index, above, visible).coerceAtMost(0.999f)
    }
    return Place(ReadingPosition(first.index, share, above), visible)
}

/** [ReadingPosition.y] is a share of the block, so the place stays the same when text size or width change. */
private suspend fun LazyListState.goTo(to: ReadingPosition) {
    scrollToItem(to.page)
    if (to.y <= 0f) return
    val size = layoutInfo.visibleItemsInfo.firstOrNull { it.index == to.page }?.size ?: return
    scrollToItem(to.page, (size * to.y).roundToInt())
}

/** Leaves the text where it is if the match is already comfortably visible. */
private suspend fun LazyListState.reveal(match: Match, block: Block) {
    val before = block.texts.take(match.part).sumOf { it.text.length } + match.start
    val share = before.toFloat() / block.texts.sumOf { it.text.length }.coerceAtLeast(1)
    val screen = layoutInfo.run { viewportEndOffset - afterContentPadding }
    fun top() = layoutInfo.visibleItemsInfo.firstOrNull { it.index == match.page }?.let { it.offset + it.size * share }
    top()?.let { if (it > screen * 0.12f && it < screen * 0.6f) return }
    scrollToItem(match.page)
    scrollBy((top() ?: return) - screen * 0.3f)
}

// ---- Touch ------------------------------------------------------------------------------------

/** A short tap that no link and no selection wanted. */
private fun Modifier.onQuietTap(onTap: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        // A touch that stops a moving list is not a tap.
        if (down.isConsumed) return@awaitEachGesture
        val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() }
        if (up != null) onTap()
    }
}

/** The same swipe on the left edge as on a PDF page. */
private fun Modifier.dimGesture(enabled: Boolean, dimmer: Dimmer): Modifier = if (!enabled) this else pointerInput(dimmer) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (down.position.x > size.width * Dimmer.ZONE) return@awaitEachGesture
        var dimming = false
        try {
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    if (dimming) change.consume()
                    break
                }
                if (!dimming) {
                    val moved = change.position - down.position
                    val held = change.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis
                    if (held || (abs(moved.x) > viewConfiguration.touchSlop && abs(moved.x) > abs(moved.y))) break
                    if (abs(moved.y) > viewConfiguration.touchSlop) {
                        dimming = true
                        dimmer.start()
                    }
                } else {
                    dimmer.by(-change.positionChange().y / (size.height * Dimmer.TRAVEL))
                }
                if (dimming) change.consume()
            }
        } finally {
            if (dimming) dimmer.end()
        }
    }
}

// ---- Controls ---------------------------------------------------------------------------------

@Composable
private fun SizeRow(scale: Float, onStep: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        @Composable
        fun step(by: Int, label: Int, size: Int) {
            val description = stringResource(label)
            TextButton(
                onClick = { onStep(by) },
                enabled = Settings.TEXT_SCALES.indexOf(scale) + by in Settings.TEXT_SCALES.indices,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clearAndSetSemantics { contentDescription = description; onClick { onStep(by); true } },
            ) { Text("A", fontSize = size.sp, style = MaterialTheme.typography.titleLarge) }
        }
        step(-1, R.string.text_smaller, 16)
        Text(
            stringResource(R.string.share_of_text, (scale * 100).roundToInt()),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
        )
        step(1, R.string.text_larger, 26)
    }
}
