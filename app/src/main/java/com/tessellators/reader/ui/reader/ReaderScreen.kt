package com.tessellators.reader.ui.reader

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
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
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.pdf.Highlight
import androidx.pdf.PdfPoint
import androidx.pdf.PdfRect
import androidx.pdf.content.ExternalLink
import androidx.pdf.view.PdfView
import com.tessellators.reader.MainActivity
import com.tessellators.reader.R
import com.tessellators.reader.ReaderApp
import com.tessellators.reader.doc.print
import com.tessellators.reader.settings.Settings
import com.tessellators.reader.ui.theme.ReaderTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ReaderScreen(
    fingerprint: String,
    viewModel: ReaderViewModel,
    settings: Settings,
    darkTheme: Boolean,
    onSettings: () -> Unit,
    onExit: () -> Unit,
) {
    LaunchedEffect(fingerprint) { viewModel.bind(fingerprint) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    BackHandler(onBack = onExit)
    when (val s = state) {
        ReaderState.Loading -> OpeningScreen()
        ReaderState.Failed -> OpenFailedScreen(onBack = onExit)
        is ReaderState.PasswordRequired -> PasswordScreen(s.attempt, viewModel::unlock, onExit)
        is ReaderState.Ready -> Reader(s, viewModel, settings, darkTheme, onSettings, onExit)
    }
}

private enum class Sheet { Contents, Pages, GoTo }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Reader(
    ready: ReaderState.Ready,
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

    val ownMode by vm.pageMode.collectAsStateWithLifecycle()
    val mode = ownMode ?: settings.defaultPageMode.resolve(isSystemInDarkTheme())
    val dark = mode.dark ?: darkTheme
    val outline by vm.outline.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val returnTo by vm.returnTo.collectAsStateWithLifecycle()

    var view by remember { mutableStateOf<ReaderPdfView?>(null) }
    var covered by remember { mutableStateOf(true) }
    var page by remember { mutableIntStateOf(vm.position.page) }
    var chrome by remember { mutableStateOf(false) }
    var interactions by remember { mutableIntStateOf(0) }
    var menuOpen by remember { mutableStateOf(false) }
    var scrubbing by remember { mutableStateOf<Int?>(null) }
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    var link by remember { mutableStateOf<Uri?>(null) }
    var modeLabel by remember { mutableStateOf<PageMode?>(null) }
    var jumps by remember { mutableIntStateOf(0) }
    var showReturn by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    fun say(text: String) { scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(text) } }

    val touchExploration = rememberTouchExploration(activity)
    val chromeVisible = (chrome || touchExploration) && search == null

    fun jump(to: Int) {
        vm.onJump(vm.position)
        jumps++
        view?.moveToPage(to)
    }

    // ---- Dimming ------------------------------------------------------------------------------

    var level by remember { mutableStateOf<Float?>(null) }
    var dimming by remember { mutableStateOf(false) }
    var indicator by remember { mutableStateOf(false) }
    var shownLevel by remember { mutableFloatStateOf(1f) }
    val storedLevel = settings.dimLevels[mode]
    LaunchedEffect(mode, storedLevel) {
        if (!dimming) {
            level = storedLevel
            activity.setReaderBrightness(storedLevel)
        }
    }
    DisposableEffect(activity) { onDispose { activity.setReaderBrightness(null) } }
    LaunchedEffect(dimming) {
        if (dimming) indicator = true else { delay(INDICATOR_MS); indicator = false }
    }

    // ---- Window -------------------------------------------------------------------------------

    ReaderSystemBars(
        activity,
        hidden = mode == PageMode.Calm || (!chromeVisible && search == null),
        darkPages = dark,
        darkTheme = darkTheme,
    )
    LockedRotation(activity, settings.lockRotation)
    DisposableEffect(settings.volumeKeys, view) {
        val host = activity as? MainActivity
        host?.onVolumeKey = if (settings.volumeKeys) { forward -> view?.turnPage(forward) } else null
        onDispose { host?.onVolumeKey = null }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.savePosition() }
    DisposableEffect(vm) { onDispose { vm.savePosition() } }

    // ---- Timers -------------------------------------------------------------------------------

    LaunchedEffect(chrome, interactions, menuOpen, scrubbing, sheet, link) {
        if (chrome && !menuOpen && scrubbing == null && sheet == null && link == null) {
            val manager = activity.getSystemService(AccessibilityManager::class.java)
            delay(manager.getRecommendedTimeoutMillis(CHROME_MS, AccessibilityManager.FLAG_CONTENT_CONTROLS).toLong())
            chrome = false
        }
    }
    LaunchedEffect(jumps) {
        if (jumps > 0) { showReturn = true; delay(RETURN_MS); showReturn = false }
    }
    LaunchedEffect(modeLabel) {
        if (modeLabel != null) { delay(LABEL_MS); modeLabel = null }
    }

    // ---- Search -------------------------------------------------------------------------------

    val match = search?.let { it.matches.getOrNull(it.current) }
    LaunchedEffect(view, search?.matches, match) {
        val v = view ?: return@LaunchedEffect
        v.setHighlights(search?.matches.orEmpty().flatMap { m ->
            m.areas.map { Highlight(PdfRect(m.page, it), if (m === match) MATCH_CURRENT else MATCH) }
        })
    }
    LaunchedEffect(match) {
        val area = match?.areas?.firstOrNull() ?: return@LaunchedEffect
        vm.onJump(vm.position)
        view?.reveal(match.page, area)
    }

    // ---- Actions ------------------------------------------------------------------------------

    val shareFailed = stringResource(R.string.share_failed)
    val printFailed = stringResource(R.string.print_failed)
    val printProtected = stringResource(R.string.print_protected)
    val linkBlocked = stringResource(R.string.link_blocked)
    val linkNoApp = stringResource(R.string.link_no_app)
    val copyDone = stringResource(R.string.save_copy_done)
    val copyFailed = stringResource(R.string.save_copy_failed)

    val saveCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { to ->
        if (to != null) scope.launch { say(if (vm.saveCopy(to)) copyDone else copyFailed) }
    }

    fun share() = scope.launch {
        try {
            activity.startActivity(vm.shareIntent() ?: throw IllegalStateException("No document"))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            say(shareFailed) // a source app may refuse to pass its file on
        }
    }

    fun printOriginal() {
        if (ready.protected) return say(printProtected)
        scope.launch {
            try {
                vm.entity()?.print(activity, printFailed) ?: say(printFailed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                say(printFailed)
            }
        }
    }

    val actions = buildList {
        if (outline.isNotEmpty()) add(MenuAction(R.string.contents) { sheet = Sheet.Contents })
        if (document.pageCount > 1) add(MenuAction(R.string.pages) { sheet = Sheet.Pages })
        add(MenuAction(R.string.search) { chrome = false; vm.openSearch() })
        add(MenuAction(R.string.share) { share() })
        add(MenuAction(R.string.save_copy) {
            try {
                saveCopy.launch("${ready.title}.pdf")
            } catch (_: ActivityNotFoundException) {
                say(copyFailed)
            }
        })
        add(MenuAction(R.string.print) { printOriginal() })
        add(MenuAction(R.string.settings, onSettings))
    }

    // ---- Page ---------------------------------------------------------------------------------

    val currentMode by rememberUpdatedState(mode)
    val listener = remember(document) {
        object : ReaderPdfView.Listener {
            override fun onMoved(position: ReadingPosition) {
                vm.onMoved(position)
                page = position.page
                if (scrubbing == null && position.page == vm.returnTo.value?.page) vm.clearReturn()
            }

            override fun onReady() { covered = false }

            override fun onTap(point: PdfPoint?, before: ReadingPosition) {
                scope.launch {
                    val links = try {
                        point?.let { document.getPageLinks(it.pageNum) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    val own = point?.let { vm.linkAt(it.pageNum, it.x, it.y) }
                    when {
                        point != null && links?.gotoLinks.orEmpty().any { l -> l.bounds.any { it.contains(point.x, point.y) } } -> {
                            vm.onJump(before)
                            jumps++
                        }
                        point != null && links?.externalLinks.orEmpty().any { l -> l.bounds.any { it.contains(point.x, point.y) } } -> Unit
                        own != null -> {
                            vm.onJump(before)
                            jumps++
                            view?.moveTo(ReadingPosition(own.target, x = before.x, y = own.targetY))
                        }
                        vm.search.value == null -> chrome = !chrome
                    }
                }
            }

            override fun onDimStart() {
                dimming = true
                shownLevel = level ?: activity.systemDimLevel()
            }

            override fun onDim(delta: Float) {
                shownLevel = (shownLevel + delta).coerceIn(0f, 1f)
                level = shownLevel
                activity.setReaderBrightness(shownLevel)
            }

            override fun onDimEnd() {
                dimming = false
                val (saveMode, saveLevel) = currentMode to shownLevel
                app.scope.launch { app.settings.setDimLevel(saveMode, saveLevel) }
            }
        }
    }

    val insets = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
    val density = LocalDensity.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val perRow = if (settings.twoPages && landscape && document.pageCount > 1) 2 else 1

    // Bars and dialogs follow the page: dark over dark pages, light over light ones.
    ReaderTheme(darkTheme = dark) {
        val background = mode.background?.let { Color(it) } ?: MaterialTheme.colorScheme.surfaceContainer
        Box(Modifier.fillMaxSize().background(background)) {
            key(document, perRow) {
                AndroidView(
                    factory = { context ->
                        ReaderPdfView(
                            context, document, ready.firstPageWidth, perRow,
                            topPadding = insets.getTop(density),
                            bottomPadding = insets.getBottom(density),
                            start = vm.position,
                            listener = listener,
                        ).also { v ->
                            v.setLinkClickListener(object : PdfView.LinkClickListener {
                                override fun onLinkClicked(externalLink: ExternalLink): Boolean {
                                    link = externalLink.uri
                                    return true // never let the library open it unasked
                                }
                            })
                            view = v
                        }
                    },
                    update = { v ->
                        v.setBars(insets.getTop(density), insets.getBottom(density))
                        v.setRenderEffect(mode.renderEffect())
                        v.dimGesture = settings.dimGesture
                        v.keepScreenOn = settings.keepAwake
                    },
                    onRelease = { v ->
                        v.setLinkClickListener(null)
                        if (view === v) view = null
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
                )
                DisposableEffect(Unit) { onDispose { covered = true } }
            }
            // Hides the first page flashing by while the saved position is being laid out.
            AnimatedVisibility(covered, enter = EnterTransition.None, exit = fadeOut(tween(150))) {
                Box(Modifier.fillMaxSize().background(background), Alignment.Center) { QuietProgress() }
            }

            FadingBar(chromeVisible, Alignment.TopCenter, WindowInsetsSides.Top) {
                TopBar(
                    title = ready.title,
                    mode = mode,
                    actions = actions,
                    menuOpen = menuOpen,
                    onMenu = { menuOpen = it },
                    onBack = onExit,
                    onNextMode = {
                        interactions++
                        val next = mode.next()
                        modeLabel = next
                        vm.setPageMode(next)
                    },
                )
            }
            FadingBar(chromeVisible, Alignment.BottomCenter, WindowInsetsSides.Bottom) {
                Scrubber(
                    page = page,
                    pageCount = document.pageCount,
                    scrubbing = scrubbing,
                    onScrub = { to ->
                        if (scrubbing == null) vm.onJump(vm.position)
                        if (scrubbing != to) {
                            scrubbing = to
                            view?.moveToPage(to)
                        }
                    },
                    onScrubEnd = { scrubbing = null; jumps++ },
                    onGoTo = { sheet = Sheet.GoTo },
                )
            }
            FadingBar(search != null, Alignment.TopCenter, WindowInsetsSides.Top) {
                SearchBar(search ?: SearchState(), vm::search, vm::stepMatch, vm::closeSearch)
            }

            ReturnButton(
                page = returnTo?.page?.takeIf { showReturn || chromeVisible },
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                    .padding(bottom = 80.dp),
            ) {
                returnTo?.let { view?.moveTo(it) }
                vm.clearReturn()
            }
            Pill(scrubbing?.let { "${it + 1}" } ?: modeLabel?.let { stringResource(it.label) })
            DimIndicator(indicator) { shownLevel }
            SnackbarHost(
                snackbar,
                Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(bottom = 72.dp),
            )
            Spacer(Modifier.fillMaxSize().dimOverlay { level })
        }

        when (sheet) {
            Sheet.Contents -> ContentsSheet(outline, page, onOpen = { sheet = null; jump(it) }, onDismiss = { sheet = null })
            Sheet.Pages -> PagesSheet(document, mode, page, onOpen = { sheet = null; jump(it) }, onDismiss = { sheet = null })
            Sheet.GoTo -> GoToPageDialog(document.pageCount, onOpen = { sheet = null; jump(it) }, onDismiss = { sheet = null })
            null -> Unit
        }
        link?.let { uri ->
            LinkDialog(
                address = uri.toString(),
                host = uri.host,
                onOpen = {
                    link = null
                    when {
                        uri.scheme?.lowercase() !in SAFE_SCHEMES -> say(linkBlocked)
                        !activity.open(uri) -> say(linkNoApp)
                    }
                },
                onDismiss = { link = null },
            )
        }
    }
    BackHandler(enabled = search != null) { vm.closeSearch() }
}

private const val CHROME_MS = 3_000
private const val RETURN_MS = 8_000L
private const val LABEL_MS = 900L
private const val INDICATOR_MS = 800L

/** Multiplied onto the paper; page modes invert the page but keep the hue, so both stay amber. */
private const val MATCH = 0xFFFFDC9A.toInt()
private const val MATCH_CURRENT = 0xFFF0A030.toInt()

private val SAFE_SCHEMES = setOf("http", "https", "mailto", "tel")

private fun Activity.open(uri: Uri): Boolean = try {
    startActivity(Intent(Intent.ACTION_VIEW, uri))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

/** With TalkBack on, controls stay visible: finding them must not depend on a timed tap. */
@Composable
private fun rememberTouchExploration(activity: Activity): Boolean {
    val manager = remember { activity.getSystemService(AccessibilityManager::class.java) }
    var on by remember { mutableStateOf(manager.isTouchExplorationEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { on = it }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    return on
}

/** Appears only when waiting takes noticeable time, so quick openings do not flash. */
@Composable
private fun QuietProgress() {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(300); visible = true }
    if (visible) {
        val label = stringResource(R.string.loading)
        CircularProgressIndicator(Modifier.semantics { contentDescription = label }, strokeWidth = 2.dp)
    }
}

@Composable
fun OpeningScreen() {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), Alignment.Center) { QuietProgress() }
}

@Composable
fun OpenFailedScreen(onBack: () -> Unit) = CalmMessage(
    title = stringResource(R.string.error_title),
    body = stringResource(R.string.error_body),
) {
    OutlinedButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.error_back))
    }
}

@Composable
private fun PasswordScreen(attempt: Int, onUnlock: (String) -> Unit, onBack: () -> Unit) {
    // Plain remember on purpose: a password must not end up in saved instance state.
    val password = remember { TextFieldState() }
    val focus = remember { FocusRequester() }
    val wrong = attempt > 0
    LaunchedEffect(attempt) { password.clearText() }
    fun unlock() { if (password.text.isNotEmpty()) onUnlock(password.text.toString()) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    CalmMessage(stringResource(R.string.password_title), stringResource(R.string.password_body)) {
        OutlinedSecureTextField(
            state = password,
            label = { Text(stringResource(R.string.password_label)) },
            isError = wrong && password.text.isEmpty(),
            supportingText = if (wrong) ({ Text(stringResource(R.string.password_wrong)) }) else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            onKeyboardAction = { unlock() },
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
        Spacer(Modifier.height(16.dp))
        Button(::unlock, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = password.text.isNotEmpty()) {
            Text(stringResource(R.string.password_open))
        }
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.error_back))
        }
    }
}

@Composable
private fun CalmMessage(title: String, body: String, content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing) // includes the keyboard
            .padding(horizontal = 32.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            // Scrolls when a small screen, large text or the keyboard leaves too little room.
            modifier = Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(32.dp))
            content()
        }
    }
}
