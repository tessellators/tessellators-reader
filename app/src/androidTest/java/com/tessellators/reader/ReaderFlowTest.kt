package com.tessellators.reader

import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inspector.WindowInspector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.pdf.PdfPoint
import androidx.pdf.SandboxedPdfLoader
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.tessellators.reader.data.DocumentEntity
import com.tessellators.reader.data.ReaderDatabase
import com.tessellators.reader.doc.DefaultPdfApp
import com.tessellators.reader.doc.DocumentOpener
import com.tessellators.reader.doc.Fingerprint
import com.tessellators.reader.outline.PageLink
import com.tessellators.reader.settings.AppTheme
import com.tessellators.reader.ui.reader.DefaultPageMode
import com.tessellators.reader.ui.reader.PageMode
import com.tessellators.reader.ui.reader.ReaderPdfView
import com.tessellators.reader.ui.settings.ProjectLink
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

/** Drives the real app with bundled files: a PDF of 60 pages with outline and links, a locked copy, a Markdown file and a book. */
@RunWith(AndroidJUnit4::class)
class ReaderFlowTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val name = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as ReaderApp
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before fun reset(): Unit = runBlocking {
        app.opener.clearHistory()
        mark.delete()
        app.settings.setUpdateChecks(false)
        app.settings.setDefaultOffered(true)
        shell("cmd package clear-package-preferred-activities ${app.packageName}")
        Unit
    }

    @After fun close() {
        // How the screen looked at the end, or at the moment of a failure.
        runCatching { shoot("end-${name.methodName}") }
        scenario?.close()
    }

    private fun uri(asset: String): Uri {
        val file = File(app.filesDir, "documents/test-$asset").apply { parentFile?.mkdirs() }
        instrumentation.context.assets.open(asset).use { i -> file.outputStream().use { i.copyTo(it) } }
        return FileProvider.getUriForFile(app, "${app.packageName}.files", file)
    }

    private fun open(asset: String) = launch(
        Intent(Intent.ACTION_VIEW, uri(asset), app, MainActivity::class.java)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    )

    private fun launch(intent: Intent) {
        scenario?.close()
        scenario = ActivityScenario.launch(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun <T> onView(block: (ReaderPdfView?) -> T): T {
        var result: Result<T>? = null
        scenario!!.onActivity { a -> result = runCatching { block(find(a.window.decorView)) } }
        return result!!.getOrThrow()
    }

    private fun find(v: View): ReaderPdfView? = when (v) {
        is ReaderPdfView -> v
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
        else -> null
    }

    private fun waitForPage(page: Int) = compose.waitUntil("page $page", WAIT) { onView { v -> v?.takeIf { it.ready }?.position?.page } == page }

    private fun waitForText(text: String, part: Boolean = false) =
        compose.waitUntil("text $text", WAIT) { compose.onAllNodesWithText(text, substring = part).fetchSemanticsNodes().isNotEmpty() }

    private fun showControls() {
        if (compose.onAllNodesWithText("/ 60", substring = true).fetchSemanticsNodes().isNotEmpty()) return
        // Middle of the lower half: plain text, away from links and from the dimming edge.
        val (x, y) = onView { v -> val at = IntArray(2); v!!.getLocationOnScreen(at); at[0] + v.width * 0.6f to at[1] + v.height * 0.6f }
        waitForFrame()
        tapAt(x, y)
        compose.waitUntil("controls", WAIT) {
            compose.onAllNodesWithText("/ 60", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /**
     * "input tap" lifts the finger only after the app has dealt with the touch. On a slow emulator that can take
     * so long that the tap counts as a long press, so here the finger is lifted without waiting.
     */
    private fun tapAt(x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            assertTrue("the touch was refused", instrumentation.uiAutomation.injectInputEvent(event, false))
            event.recycle()
        }
    }

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }

    /** One of the words on the card at the bottom. */
    private fun tool(item: String) {
        showControls()
        waitForText(item)
        compose.onNodeWithText(item).performClick()
    }

    private fun menu(item: String) {
        showControls()
        compose.onNodeWithContentDescription("More options").performClick()
        waitForText(item)
        shoot("menu")
        compose.onNodeWithText(item).performClick()
    }

    /**
     * Compose is idle as soon as it knows what to draw. A slow emulator can show the frame before that for
     * seconds, so this waits until the display has taken over a frame drawn from now on, in every window.
     */
    private fun waitForFrame() {
        val drawn = instrumentation.run {
            val latches = mutableListOf<CountDownLatch>()
            runOnMainSync {
                for (view in WindowInspector.getGlobalWindowViews()) {
                    val surface = view.rootSurfaceControl
                    if (surface == null || !view.isShown || view.windowVisibility != View.VISIBLE) continue
                    val latch = CountDownLatch(1).also { latches += it }
                    val frame = SurfaceControl.Transaction().apply { addTransactionCommittedListener(Runnable::run) { latch.countDown() } }
                    if (surface.applyTransactionOnDraw(frame)) view.invalidate() else latch.countDown()
                }
            }
            latches
        }
        for (latch in drawn) assertTrue("no new frame on the screen", latch.await(WAIT, TimeUnit.MILLISECONDS))
    }

    private fun shoot(name: String): Bitmap {
        compose.waitForIdle()
        Thread.sleep(1_000) // PDF pages are drawn by another process, which Compose does not know about
        waitForFrame()
        val shot = instrumentation.uiAutomation.takeScreenshot()
        File(app.getExternalFilesDir(null), "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 90, it) }
        return shot
    }

    @Test fun resumesWhereReadingStopped() {
        open("guide.pdf")
        waitForPage(0)
        shoot("reader")
        showControls()
        shoot("controls")
        compose.onNodeWithText("1 / 60").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("37")
        compose.onNodeWithText("Go").performClick()
        waitForPage(36)
        waitForText("Back to 1")
        shoot("return")
        onView { it!!.scrollBy(0, 300) }
        val before = onView { it!!.position }

        // From the home screen: same document, same spot, although the attachment had no lasting permission.
        launch(Intent(Intent.ACTION_MAIN).setClass(app, MainActivity::class.java))
        waitForPage(before.page)
        assertEquals(before.y, onView { it!!.position.y }, 2f)
        assertEquals(before.zoom, onView { it!!.position.zoom }, 0.02f)

        scenario!!.recreate()
        waitForPage(before.page)
        assertEquals(before.y, onView { it!!.position.y }, 2f)

        shell("input keyevent KEYCODE_BACK")
        waitForText("Page ${before.page + 1} of 60")
        shoot("recents")
    }

    @Test fun contentsSearchAndModes() {
        open("guide.pdf")
        waitForPage(0)
        compose.waitUntil("outline", WAIT) {
            showControls()
            compose.onAllNodesWithText("Contents").fetchSemanticsNodes().isNotEmpty()
        }
        tool("Contents")
        compose.waitUntil("contents", WAIT) {
            compose.onAllNodesWithContentDescription("Chapter 1, page 1").fetchSemanticsNodes().isNotEmpty()
        }
        shoot("contents")
        compose.onNodeWithContentDescription("Chapter 3, page 13").performClick()
        waitForPage(12)

        tool("Search")
        compose.onNode(hasSetTextAction()).performTextInput("heron")
        waitForText("2 of 2") // the next match after page 13 is on page 45
        waitForPage(44)
        shoot("search")
        compose.onNodeWithContentDescription("Next match").performClick()
        waitForPage(4)
        compose.onNodeWithContentDescription("Close").performClick()

        val corners = HashMap<PageMode, Int>()
        for (mode in PageMode.entries) {
            tool("Page mode")
            waitForText("Calm")
            compose.onNodeWithText(mode.name).performClick()
            shoot("mode-$mode")
            compose.waitUntil("controls gone", WAIT) { compose.onAllNodesWithText("Calm").fetchSemanticsNodes().isEmpty() }
            corners[mode] = shoot("page-$mode").let { it.getPixel(it.width / 40, it.height / 2) }
        }
        assertEquals(Color.WHITE, corners[PageMode.Original])
        assertEquals(0xFFF4ECD8.toInt(), corners[PageMode.Paper])
        assertEquals(0xFF121212.toInt(), corners[PageMode.Dark])
        assertEquals(Color.BLACK, corners[PageMode.Calm])
        assertEquals("Calm", runBlocking { app.database.documents().mostRecent()!!.pageMode })

        tool("Pages")
        compose.waitUntil("overview", WAIT) {
            runCatching { compose.onNodeWithContentDescription("Page 5").assertIsDisplayed() }.isSuccess
        }
        Thread.sleep(2000)
        shoot("pages")
    }

    @Test fun linksAskFirstAndJumpsCanBeUndone() {
        open("guide.pdf")
        waitForPage(0)
        shoot("page-one")
        assertTrue("the page starts below the status bar", onView { it!!.paddingTop } > 0)
        val (width, top) = onView { it!!.width to it.paddingTop }
        fun tap(xShare: Float, yShare: Float) = tapAt(width * xShare, top + width * yShare)
        tap(0.2f, 0.66f) // "Visit example.com"
        waitForText("Open this link?")
        shoot("link")
        compose.onNodeWithText("Cancel").performClick()
        // Compose only removes the dialog when the test lets its clock run; until then it takes the next tap.
        compose.waitUntil("dialog gone", WAIT) { compose.onAllNodesWithText("Open this link?").fetchSemanticsNodes().isEmpty() }
        Thread.sleep(1_000)
        tap(0.2f, 0.602f) // "Jump to page 40"
        waitForPage(39)
        shoot("jumped")
        waitForText("Back to 1")
        compose.onNodeWithText("Back to 1").performClick()
        waitForPage(0)
    }

    @Test fun landscapeShowsTwoPagesAndVolumeKeysTurnThem() {
        runBlocking { app.settings.setVolumeKeys(true) }
        try {
            instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_90)
            open("guide.pdf")
            waitForPage(0)
            menu("Two pages in landscape")
            compose.waitUntil("two pages", WAIT) { runBlocking { app.settings.settings.first().twoPages } }
            waitForPage(0)
            shoot("two-pages")
            showControls()
            compose.onNodeWithContentDescription("More options").performClick()
            waitForText("Two pages in landscape")
            compose.onNodeWithText("Two pages in landscape").assertIsOn()
            shoot("two-pages-menu")
            shell("input keyevent KEYCODE_BACK")
            // Two presses at most per row: the first finishes a row that is taller than the screen.
            compose.waitUntil("next row", WAIT) {
                shell("input keyevent KEYCODE_VOLUME_DOWN")
                Thread.sleep(500)
                (onView { it?.position?.page } ?: 0) >= 2
            }
        } finally {
            instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
            runBlocking { app.settings.setTwoPages(false); app.settings.setVolumeKeys(false) }
        }
    }

    @Test fun lockedFileAsksForItsPassword() {
        open("locked.pdf")
        waitForText("Password required")
        shoot("password")
        compose.onNode(hasSetTextAction()).performTextInput("wrong")
        compose.onNodeWithText("Open").performScrollTo().performClick()
        waitForText("That password doesn't match.")
        compose.onNode(hasSetTextAction()).performTextInput("secret")
        compose.onNodeWithText("Open").performScrollTo().performClick()
        waitForPage(0)
        runBlocking {
            val fingerprint = app.database.documents().mostRecent()!!.fingerprint
            assertTrue("no thumbnail of a locked file", !app.thumbnails.file(fingerprint).exists())
        }
    }

    @Test fun swipeOnTheLeftEdgeDims() {
        open("guide.pdf")
        waitForPage(0)
        val (w, h) = onView { it!!.width to it.height }
        val y = onView { it!!.position.y }
        shell("input swipe ${w / 20} ${h / 4} ${w / 20} ${h * 3 / 4} 600")
        Thread.sleep(300)
        shoot("dimmed")
        assertEquals("the page must not scroll", y, onView { it!!.position.y }, 0.5f)
        val level = runBlocking { withTimeout(WAIT) { app.settings.settings.first { it.dimLevels.isNotEmpty() } } }.dimLevels.values.first()
        assertTrue("level $level", level < 0.6f)
        runBlocking { app.settings.clearDimLevels() }
    }

    @Test fun settingsAndFirstLaunchQuestion() {
        runBlocking { app.database.documents().deleteAll() }
        launch(Intent(Intent.ACTION_MAIN).setClass(app, MainActivity::class.java))
        waitForText("Files you open appear here.")
        shoot("empty")
        compose.onNodeWithContentDescription("Settings").performClick()
        waitForText("App theme")
        shoot("settings")
        for (gone in listOf("Clear history", "Two pages in landscape")) compose.onNodeWithText(gone).assertDoesNotExist()
    }

    /** The result of the last check stays stored when the app is updated. */
    @Test fun offersOnlyAVersionNewerThanThisOne() {
        fun found(version: String) = runBlocking { app.settings.setUpdateResult(System.currentTimeMillis(), version) }
        val installed = BuildConfig.VERSION_NAME.removeSuffix("-debug")
        runBlocking { app.settings.setUpdateChecks(true) }
        found("99.0.0")
        launch(Intent(Intent.ACTION_MAIN).setClass(app, MainActivity::class.java))
        waitForText("Version 99.0.0 is available")
        compose.onNodeWithText("Files you open appear here.").assertIsDisplayed()
        shoot("update-empty")
        found(installed)
        compose.waitUntil("no offer in Recents", WAIT) {
            compose.onAllNodesWithText("is available", substring = true).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithContentDescription("Settings").performClick()
        waitForText("Check now")
        compose.onNodeWithText("Version $installed is available").assertDoesNotExist()
        found("99.0.0")
        waitForText("Version 99.0.0 is available")
    }

    @Test fun clearHistoryIsOnlyThereWithAHistory() {
        launch(Intent(Intent.ACTION_MAIN).setClass(app, MainActivity::class.java))
        waitForText("Files you open appear here.")
        for (text in listOf("Clear history", "Clear kept reading positions")) compose.onNodeWithText(text).assertDoesNotExist()
        open("guide.pdf")
        waitForPage(0)
        shell("input keyevent KEYCODE_BACK")
        waitForText("Clear history")
        shoot("clear-button")
        runBlocking { app.database.documents().run { setHidden(mostRecent()!!.fingerprint, true) } }
        waitForText("Clear kept reading positions")
        shoot("clear-positions")
        compose.onNodeWithText("Clear kept reading positions").performClick()
        waitForText("Clear history?")
        shoot("clear-question")
        compose.onNodeWithText("Clear").performClick()
        compose.waitUntil("nothing left to clear", WAIT) {
            compose.onAllNodesWithText("Clear kept reading positions").fetchSemanticsNodes().isEmpty()
        }
        assertEquals(false, runBlocking { app.database.documents().hasHistory().first() })
    }

    /** There as long as a file is being opened. Written by a test, it is what a crash while opening leaves. */
    private val mark get() = File(app.filesDir, "opening")
    private val startIntent get() = Intent(Intent.ACTION_MAIN).setClass(app, MainActivity::class.java)
    private val lastFailed = "The last file didn't open properly."

    @Test fun startsWithRecentsAfterAFileEndedTheApp() {
        open("guide.pdf")
        waitForPage(0)
        waitForCopyAndThumbnail()
        compose.waitUntil("no mark once the page is shown", WAIT) { !mark.exists() }
        val fingerprint = runBlocking { app.database.documents().mostRecent()!!.fingerprint }
        scenario!!.close()
        mark.writeText(fingerprint)
        for (theme in listOf(AppTheme.Light, AppTheme.Dark)) {
            runBlocking { app.settings.setTheme(theme) }
            launch(startIntent)
            waitForText(lastFailed)
            // The list comes from the database, a moment after the sentence above it.
            compose.waitUntil("the file", WAIT) { runCatching { compose.onNodeWithText("Continue reading").assertIsDisplayed() }.isSuccess }
            shoot("last-failed-$theme")
        }
        runBlocking { app.settings.setTheme(AppTheme.System) }
        compose.onNodeWithText("Continue reading").performClick()
        waitForPage(0)
        compose.waitUntil("no mark after another try", WAIT) { !mark.exists() }
        launch(startIntent)
        waitForPage(0)
        shell("input keyevent KEYCODE_BACK")
        waitForText("Clear history")
        compose.onNodeWithText(lastFailed).assertDoesNotExist()
    }

    @Test fun aRemovedFileThatEndedTheAppIsForgotten() {
        open("sample.md")
        waitForText("The Garden Notebook")
        compose.waitUntil("no mark once the text is shown", WAIT) { !mark.exists() }
        scenario!!.close()
        mark.writeText("removed in the meantime")
        launch(startIntent)
        waitForText("The Garden Notebook")
        compose.waitUntil("no mark", WAIT) { !mark.exists() }
    }

    /** What Android does after an app update: the request that opened the file comes again, without its permission. */
    @Test fun startsWithTheLastPageWhenAnOldRequestHasNoPermission() {
        open("guide.pdf")
        waitForPage(0)
        waitForCopyAndThumbnail()
        onView { it!!.moveToPage(20) }
        waitForPage(20)
        launch(Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.contacts/contacts/1"), app, MainActivity::class.java))
        waitForPage(20)
    }

    // ---- Deleting -----------------------------------------------------------------------------

    /** What is stored about documents. The files that this test lends to the app are not. */
    private fun stored() = listOf(File(app.filesDir, "documents"), File(app.filesDir, "thumbs"), File(app.cacheDir, "shared"))
        .flatMap { it.listFiles().orEmpty().toList() }.map { it.name }.filterNot { it.startsWith("test-") }.sorted()

    private fun waitForCopyAndThumbnail(): String {
        compose.waitUntil("copy and thumbnail", WAIT) { stored().let { all -> all.size == 2 && all.none { it.endsWith(".tmp") } } }
        return runBlocking { app.database.documents().mostRecent()!!.fingerprint }
    }

    @Test fun clearHistoryLeavesNothingAndNothingComesBack() {
        open("guide.pdf")
        waitForPage(0)
        val fingerprint = waitForCopyAndThumbnail()
        val picture = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
        runBlocking {
            assertTrue("a shared page", app.sharedPages.add(fingerprint, picture) != null)
            assertEquals(3, stored().size)
            app.opener.clearHistory()
            assertEquals(emptyList<String>(), stored())
            // Work that began before and only now gets to writing.
            app.thumbnails.ensure(fingerprint) { picture }
            assertEquals(null, app.sharedPages.add(fingerprint, picture))
            assertEquals(emptyList<String>(), stored())
            // The private copy is still being made when the history is cleared.
            app.opener.open(uri("guide.pdf"))
            app.opener.clearHistory()
            Thread.sleep(3_000)
            assertEquals(emptyList<String>(), stored())
        }
    }

    @Test fun removingDeletesTheCopyOnceUndoIsGone() {
        open("guide.pdf")
        waitForPage(0)
        val fingerprint = waitForCopyAndThumbnail()
        onView { it!!.moveToPage(20) }
        waitForPage(20)
        shell("input keyevent KEYCODE_BACK")
        waitForText("Page 21 of 60")
        fun remove() {
            compose.onNodeWithContentDescription("Options for test-guide").performClick()
            waitForText("Remove from recents")
            compose.onNodeWithText("Remove from recents").performClick()
            waitForText("Removed. The reading position is kept.")
        }
        remove()
        shoot("removed")
        compose.onNodeWithText("Undo").performClick()
        waitForText("Page 21 of 60")
        Thread.sleep(2_000)
        assertEquals("kept after an undo", 2, stored().size)

        remove()
        compose.waitUntil("copy and thumbnail deleted", WAIT) { stored().isEmpty() }
        val entry = runBlocking { app.database.documents().get(fingerprint)!! }
        assertEquals(listOf(true, null, 20), listOf(entry.hidden, entry.cachedPath, entry.lastPage))
        open("guide.pdf")
        waitForPage(20)
        waitForCopyAndThumbnail()
    }

    @Test fun removingAlsoDeletesWhenTheListIsLeft() {
        open("guide.pdf")
        waitForPage(0)
        waitForCopyAndThumbnail()
        shell("input keyevent KEYCODE_BACK")
        waitForText("Page 1 of 60")
        compose.onNodeWithContentDescription("Options for test-guide").performClick()
        waitForText("Remove from recents")
        compose.onNodeWithText("Remove from recents").performClick()
        waitForText("Undo")
        compose.onNodeWithContentDescription("Settings").performClick()
        waitForText("App theme")
        compose.waitUntil("copy and thumbnail deleted", WAIT) { stored().isEmpty() }
    }

    @Test fun aboutLinksOpenOnlyFixedAddresses() {
        val opened = mutableListOf<String?>()
        // Catches what would open the browser, before it does.
        val browser = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_VIEW) return null
                opened += intent.dataString
                return Instrumentation.ActivityResult(Activity.RESULT_OK, null)
            }
        }
        try {
            for (theme in listOf(AppTheme.Dark, AppTheme.Light)) {
                runBlocking { app.settings.setTheme(theme) }
                launch(Intent(Intent.ACTION_MAIN).setClass(app, MainActivity::class.java))
                waitForText("Files you open appear here.")
                compose.onNodeWithContentDescription("Settings").performClick()
                waitForText("App theme")
                compose.onNodeWithText("Built with agentic AI. No guarantee.").performScrollTo().assertIsDisplayed()
                compose.onNodeWithText("Open source. Free for everyone.").assertIsDisplayed()
                shoot("about-$theme")
            }
            assertEquals("nothing opens by itself", emptyList<String>(), opened)
            instrumentation.addMonitor(browser)
            for (link in ProjectLink.entries) {
                compose.onNodeWithText(app.getString(link.label)).performScrollTo()
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                    .assertHeightIsAtLeast(48.dp)
                    .performClick()
            }
            assertEquals(ProjectLink.entries.map { it.address }, opened)
            compose.onNodeWithText("Open source licences").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
            waitForText("Apache License 2.0")
            shoot("licences")
            for (part in listOf("END OF TERMS AND CONDITIONS", "Copyright 2008 Google Inc.", "The Inter Project Authors")) {
                compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(part, substring = true))
            }
            shell("input keyevent KEYCODE_BACK")
            waitForText("Open source. Free for everyone.")
        } finally {
            instrumentation.removeMonitor(browser)
            runBlocking { app.settings.setTheme(AppTheme.System) }
        }
    }

    @Test fun darkThemeIsReadable() {
        runBlocking { app.settings.setTheme(AppTheme.Dark); app.settings.setDefaultOffered(false) }
        try {
            open("guide.pdf")
            waitForPage(0)
            open("photos.pdf")
            compose.waitUntil("second file", WAIT) { runBlocking { app.database.documents().mostRecent()?.pageCount } == 2 }
            shell("input keyevent KEYCODE_BACK")
            waitForText("Earlier")
            val home = shoot("dark-recents")
            for (text in listOf("Recent", "test-photos", "test-guide", "Make this your PDF app")) assertBright(home, text)
            compose.onNodeWithContentDescription("Options for test-guide").performClick()
            waitForText("Pin to top")
            assertBright(shoot("dark-menu"), "Pin to top")
            compose.onNodeWithText("Pin to top").performClick()
            waitForText("Pinned")
            assertEquals("test-guide.pdf", runBlocking { app.database.documents().recents().first() }.first().displayName)
            compose.onNodeWithContentDescription("Settings").performClick()
            waitForText("App theme")
            val top = shoot("dark-settings")
            for (text in listOf("Settings", "App theme", "Default page mode", "Natural photos")) assertBright(top, text)
            compose.onNodeWithText("Reader").performScrollTo()
            val bottom = shoot("dark-settings-end")
            for (text in listOf("Check for updates", "Reader")) assertBright(bottom, text)
        } finally {
            runBlocking { app.settings.setTheme(AppTheme.System) }
        }
    }

    /** Dark text on a dark background shipped once. */
    private fun assertBright(screen: Bitmap, text: String) {
        val at = compose.onNodeWithText(text).fetchSemanticsNode().boundsInWindow
        var brightest = 0f
        for (y in at.top.toInt() until at.bottom.toInt().coerceAtMost(screen.height)) {
            for (x in at.left.toInt() until at.right.toInt().coerceAtMost(screen.width)) {
                brightest = maxOf(brightest, Color.luminance(screen.getPixel(x, y)))
            }
        }
        assertTrue("$text is hard to read: $brightest", brightest > 0.35f)
    }

    // ---- With other apps ----------------------------------------------------------------------

    /** Something on screen that is not ours, by its text. */
    private fun node(text: String): AccessibilityNodeInfo? {
        fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.text?.toString().equals(text, ignoreCase = true)) return n
            return (0 until n.childCount).firstNotNullOfOrNull { find(n.getChild(it)) }
        }
        return find(instrumentation.uiAutomation.rootInActiveWindow)
    }

    /** Our own screen only moves on while Compose is waited for, even behind another app. */
    private fun waitForOther(what: String, seen: () -> Boolean) {
        compose.waitUntil(what, WAIT, seen)
        Thread.sleep(1_000)
    }

    private fun tapOther(text: String) {
        waitForOther(text) { node(text) != null }
        val area = Rect().also { node(text)!!.getBoundsInScreen(it) }
        tapAt(area.exactCenterX(), area.exactCenterY())
    }

    /** Without Compose, which waits for our own screen. */
    private fun shootOther(name: String) {
        val shot = instrumentation.uiAutomation.takeScreenshot()
        File(app.getExternalFilesDir(null), "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun otherIsShown(part: String) =
        instrumentation.uiAutomation.rootInActiveWindow?.packageName?.contains(part) == true

    @Test fun becomesTheDefaultPdfApp() {
        assertEquals(DefaultPdfApp.NotChosen, DefaultPdfApp.of(app))
        launch(Intent(Intent.ACTION_MAIN).setClass(app, MainActivity::class.java))
        waitForText("Files you open appear here.")
        compose.onNodeWithContentDescription("Settings").performClick()
        waitForText("Make this your PDF app")
        compose.onNodeWithText("Make this your PDF app").performClick()
        waitForOther("the question") { node("Always") != null || node("Reader") != null }
        shootOther("default-question")
        // With only two apps Android may already suggest one of them.
        if (node("Always")?.isEnabled != true) tapOther("Reader")
        tapOther("Always")
        waitForOther("the default") { DefaultPdfApp.of(app) == DefaultPdfApp.Ours }
        waitForOther("the guide") { runBlocking { app.database.documents().mostRecent()?.displayName } == "Reader guide.pdf" }
        compose.waitUntil("settings closed", WAIT) { compose.onAllNodesWithText("App theme").fetchSemanticsNodes().isEmpty() }
        Thread.sleep(3_000)
        shootOther("default-guide")
        compose.waitUntil("the guide on screen", WAIT) { compose.onAllNodesWithText("App theme").fetchSemanticsNodes().isEmpty() }
        shell("input keyevent KEYCODE_BACK")
        waitForText("Recent")
        shoot("default-recents")
        compose.onNodeWithText("Make this your PDF app").assertDoesNotExist()
        compose.onNodeWithContentDescription("Settings").performClick()
        waitForText("App theme")
        shoot("default-settings")
        compose.onNodeWithText("Make this your PDF app").assertDoesNotExist()
        // The new document replaced the intent by which the scenario would know the activity.
        scenario = null
        instrumentation.runOnMainSync {
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).toList().forEach { it.finish() }
        }
    }

    @Test fun sharesThePdfAndAPageOfIt() {
        open("guide.pdf")
        waitForPage(0)
        menu("Share")
        waitForOther("the share sheet") { otherIsShown("resolver") || otherIsShown("android") && !otherIsShown("tessellators") }
        shootOther("share")
        shell("input keyevent KEYCODE_BACK")
        waitForOther("the reader") { otherIsShown("tessellators") }

        val dir = File(app.cacheDir, "shared").apply { deleteRecursively() }
        menu("Share page as image")
        waitForOther("the picture") { !otherIsShown("tessellators") && dir.listFiles().orEmpty().isNotEmpty() }
        shootOther("share-page")
        val picture = BitmapFactory.decodeFile(dir.listFiles()!!.single().path)
        assertEquals(1800, picture.width)
        assertEquals(Color.WHITE, picture.getPixel(5, 5))
        shell("input keyevent KEYCODE_BACK")
    }

    @Test fun printsTheOriginal() {
        open("guide.pdf")
        waitForPage(0)
        menu("Print")
        waitForOther("the print screen") { otherIsShown("printspooler") }
        Thread.sleep(5_000) // the preview is drawn from what we hand over
        shootOther("print")
        shell("input keyevent KEYCODE_BACK")
    }

    @Test fun savesACopy() {
        shell("rm -f /sdcard/Download/test-guide*.pdf")
        open("guide.pdf")
        waitForPage(0)
        menu("Save a copy")
        waitForOther("the file picker") { otherIsShown("documentsui") }
        shootOther("save")
        tapOther("Save")
        waitForText("Copy saved.")
        val original = instrumentation.context.assets.open("guide.pdf").use { it.readBytes().size }
        val saved = String(shell("find /sdcard/Download/ -name test-guide*.pdf -size ${original}c")).trim()
        assertTrue("nothing of $original bytes", saved.isNotEmpty())
    }

    // ---- Markdown and books -------------------------------------------------------------------

    private fun isShown(text: String, part: Boolean = false) =
        compose.onAllNodesWithText(text, substring = part).fetchSemanticsNodes().isNotEmpty()

    private fun waitUntilGone(text: String) = compose.waitUntil("$text gone", WAIT) { !isShown(text) }

    /** The controls over a text. "Page mode" is only there while they are shown. */
    private fun textTool(item: String) {
        if (!isShown("Page mode")) {
            waitForFrame()
            // The margin beside the text, away from links.
            val (w, h) = app.resources.displayMetrics.run { widthPixels to heightPixels }
            tapAt(w * 0.985f, h * 0.5f)
            waitForText("Page mode")
        }
        compose.onNodeWithText(item).performClick()
    }

    /** An entry of the contents, which are described as a whole for screen readers. */
    private fun waitForEntry(title: String) =
        compose.waitUntil("entry $title", WAIT) { compose.onAllNodesWithContentDescription(title).fetchSemanticsNodes().isNotEmpty() }

    /** Goes through the whole text and says what was on the way. */
    private fun readAll(last: String): Boolean {
        val list = compose.onAllNodes(hasScrollToNodeAction())[0]
        var seen = false
        val count = runBlocking { app.database.documents().mostRecent()!!.pageCount }
        for (i in 0 until count) {
            list.performScrollToIndex(i)
            seen = seen || isShown("must never appear", part = true) || isShown("Hidden settings", part = true)
        }
        waitForText(last, part = true)
        return seen
    }

    @Test fun markdownIsShownAsFormattedText() {
        open("sample.md")
        waitForText("The Garden Notebook")
        shoot("md-start")
        for (sign in listOf("**", "# ", "](", "~~", "[x]", "|--")) assertTrue("no $sign", !isShown(sign, part = true))
        compose.onNodeWithText("Jump to", substring = true).performFirstLinkClick { (it.item as? LinkAnnotation.Clickable)?.tag?.startsWith("https") == true }
        waitForText("Open this link?")
        shoot("md-link")
        compose.onNodeWithText("Cancel").performClick()
        waitUntilGone("Open this link?")

        textTool("Contents")
        waitForEntry("Long reading")
        shoot("md-contents")
        compose.onNodeWithContentDescription("Long reading").performClick()
        waitForText("The garden behind the house", part = true)
        shoot("md-jumped")

        textTool("Search")
        compose.onNode(hasSetTextAction()).performTextInput("frost")
        waitForText("of 3", part = true)
        shoot("md-search")
        compose.onNodeWithContentDescription("Close").performClick()

        for (mode in PageMode.entries) {
            textTool("Page mode")
            waitForText("Calm")
            compose.onNodeWithText(mode.name).performClick()
            shoot("md-controls-$mode")
            waitUntilGone("Calm")
            val paper = shoot("md-$mode").let { it.getPixel(it.width / 100, it.height / 2) }
            val wanted = mapOf(
                PageMode.Original to Color.WHITE, PageMode.Paper to 0xFFF4ECD8.toInt(),
                PageMode.Dark to 0xFF121212.toInt(), PageMode.Calm to Color.BLACK,
            )
            assertEquals("paper of $mode", wanted[mode], paper)
        }

        assertTrue("scripts and settings stay hidden", !readAll("In the Alps"))
    }

    @Test fun markdownKeepsItsPlaceAndTextSize() {
        try {
            open("sample.md")
            waitForText("The Garden Notebook")
            textTool("Text size")
            compose.onNodeWithContentDescription("Larger text").performClick()
            compose.onNodeWithContentDescription("Larger text").performClick()
            shoot("md-size")
            assertTrue(runBlocking { withTimeout(WAIT) { app.settings.settings.first { it.textScale > 1.1f } } }.textScale > 1.1f)
            waitUntilGone("Page mode")
            compose.onAllNodes(hasScrollToNodeAction())[0].performScrollToNode(hasText("Summer was work", substring = true))
            compose.waitUntil("position saved", WAIT) { runBlocking { app.database.documents().mostRecent()!!.lastPage } > 10 }
            Thread.sleep(1_000)
            val at = runBlocking { app.database.documents().mostRecent()!! }.lastPage
            launch(Intent(Intent.ACTION_MAIN).setClass(app, MainActivity::class.java))
            waitForText("Summer was work", part = true)
            scenario!!.recreate()
            waitForText("Summer was work", part = true)
            assertEquals(at, runBlocking { app.database.documents().mostRecent()!! }.lastPage)
            shell("input keyevent KEYCODE_BACK")
            waitForText("read", part = true)
            shoot("md-recents")
        } finally {
            runBlocking { app.settings.setTextScale(1f) }
        }
    }

    @Test fun readsABook() {
        open("sample.epub")
        compose.waitUntil("the book", WAIT) { runBlocking { app.database.documents().mostRecent()?.bookTitle } == "The Lamplighter" }
        waitForCopyAndThumbnail()
        shoot("epub-cover")
        textTool("Contents")
        waitForEntry("The wall")
        shoot("epub-contents")
        compose.onNodeWithContentDescription("The wall").performClick()
        waitForText("The harbour at the hour of the lamps")
        shoot("epub-picture")
        textTool("Page mode")
        waitForText("Calm")
        compose.onNodeWithText("Calm").performClick()
        waitUntilGone("Calm")
        shoot("epub-calm")
        assertTrue("scripts and hidden text stay out", !readAll("Forty-one, not counting"))
        shell("input keyevent KEYCODE_BACK")
        waitForText("The Lamplighter")
        shoot("epub-recents")
    }

    // ---- Identity -----------------------------------------------------------------------------

    /** Two files of the same name, size, start and end, that differ only in the middle. */
    private fun twins(): List<Uri> = listOf("One", "Two").map { word ->
        val folder = File(app.filesDir, "documents/test-$word").apply { mkdirs() }
        val file = File(folder, "twin.md")
        val filler = "The same line in both files.\n\n".repeat(4_000)
        file.writeText("# Twin\n\n$filler$word\n\n$filler")
        FileProvider.getUriForFile(app, "${app.packageName}.files", file)
    }

    private fun oldIdentity(uri: Uri): String {
        val all = app.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        return Fingerprint.old(all.size.toLong()) { at, length -> all.copyOfRange(at.toInt(), at.toInt() + length) }
    }

    @Test fun filesThatDifferOnlyInTheMiddleStayApart(): Unit = runBlocking {
        val dao = app.database.documents()
        val (one, two) = twins()
        assertEquals("what earlier versions could not tell apart", oldIdentity(one), oldIdentity(two))
        val opened = listOf(one, two).map { (app.opener.open(it) as DocumentOpener.Result.Opened).fingerprint }
        assertEquals(2, opened.toSet().size)
        compose.waitUntil("both copies", WAIT) { runBlocking { opened.all { dao.get(it)?.cachedPath != null } } }
        for ((fingerprint, word) in opened zip listOf("One", "Two")) {
            assertTrue(File(dao.get(fingerprint)!!.cachedPath!!).readText().contains("\n\n$word\n\n"))
        }
    }

    @Test fun positionsOfEarlierVersionsAreKeptForTheRightFile(): Unit = runBlocking {
        val dao = app.database.documents()
        val (one, two) = twins()
        val old = oldIdentity(one)
        val copy = File(app.filesDir, "documents/$old.pdf")
        app.contentResolver.openInputStream(one)!!.use { from -> copy.outputStream().use { from.copyTo(it) } }
        dao.upsert(
            DocumentEntity(
                old, "twin.md", Uri.fromFile(copy).toString(), copy.length(), lastPage = 7, cachedPath = copy.path,
                lastOpenedAt = 1, kind = "Markdown",
            )
        )
        val other = (app.opener.open(two) as DocumentOpener.Result.Opened).fingerprint
        assertEquals("another file does not get the position", 0, dao.get(other)!!.lastPage)
        assertTrue("the old entry is still there", dao.get(old) != null)
        val renewed = app.opener.renew(old)
        assertEquals(7, dao.get(renewed)!!.lastPage)
        assertEquals(null, dao.get(old))
        assertTrue(File(dao.get(renewed)!!.cachedPath!!).exists())
        assertEquals(renewed, (app.opener.open(one) as DocumentOpener.Result.Opened).fingerprint)
        assertEquals(7, dao.get(renewed)!!.lastPage)
    }

    // ---- Page looks ---------------------------------------------------------------------------

    @Test fun photosKeepTheirColoursInDarkMode() {
        runBlocking { app.settings.setDefaultPageMode(DefaultPageMode.Dark) }
        try {
            open("photos.pdf")
            compose.waitUntil("page", WAIT) { onView { it?.ready == true } }
            fun at(x: Float, y: Float): Int {
                val p = onView { v -> val o = IntArray(2); v!!.getLocationOnScreen(o); v.pdfToViewPoint(PdfPoint(0, x, y))!!.apply { offset(o[0].toFloat(), o[1].toFloat()) } }
                return instrumentation.uiAutomation.takeScreenshot().getPixel(p.x.toInt(), p.y.toInt())
            }
            waitForOther("the first drawing") { true }
            shoot("photos-first")
            // Sky blue (40, 110, 190), slightly darkened.
            compose.waitUntil("natural sky", WAIT) { Color.blue(at(120f, 100f)) in 150..185 && Color.red(at(120f, 100f)) < 60 }
            shoot("photos-dark")
            assertTrue("the chart is still dark", Color.luminance(at(90f, 320f)) < 0.05f)
            assertEquals("so is the page", 0xFF121212.toInt(), at(20f, 100f))
        } finally {
            runBlocking { app.settings.setDefaultPageMode(DefaultPageMode.MatchSystem) }
        }
    }

    @Test fun fitsTheTextToTheScreen() {
        open("guide.pdf")
        waitForPage(0)
        menu("Fit text to screen width")
        compose.waitUntil("zoomed", WAIT) { onView { it!!.position.zoom } > 1.05f }
        shoot("fit-text")
        assertTrue("moved past the margin", onView { it!!.position.x } > 5f)
        menu("Show whole page width")
        compose.waitUntil("whole page", WAIT) { onView { it!!.position.zoom } == 1f }
    }

    @Test fun keepsPositionsFromEarlierVersions() = runBlocking {
        val name = "migrate.db"
        app.deleteDatabase(name)
        app.openOrCreateDatabase(name, 0, null).use { db ->
            db.execSQL(
                "CREATE TABLE documents (fingerprint TEXT NOT NULL, display_name TEXT NOT NULL, uri TEXT NOT NULL, " +
                    "size_bytes INTEGER NOT NULL, page_count INTEGER NOT NULL, last_page INTEGER NOT NULL, page_x REAL NOT NULL, " +
                    "page_y REAL NOT NULL, zoom REAL NOT NULL, page_mode TEXT, cached_path TEXT, last_opened_at INTEGER NOT NULL, " +
                    "hidden INTEGER NOT NULL, PRIMARY KEY(fingerprint))"
            )
            db.execSQL("INSERT INTO documents VALUES ('a', 'Old.pdf', 'content://a', 1, 60, 41, 0, 12.5, 1, 'Calm', NULL, 5, 0)")
            db.version = 1
        }
        val database = Room.databaseBuilder(app, ReaderDatabase::class.java, name).build()
        try {
            val old = database.documents().mostRecent()!!
            assertEquals(listOf(41, 12.5f, "Calm", false), listOf(old.lastPage, old.pageY, old.pageMode, old.pinned))
        } finally {
            database.close()
            app.deleteDatabase(name)
        }
    }

    @Test fun damagedFileShowsTheErrorScreen() {
        val file = File(app.filesDir, "documents/test-broken.pdf").apply { parentFile?.mkdirs(); writeText("not a pdf") }
        launch(
            Intent(Intent.ACTION_VIEW, FileProvider.getUriForFile(app, "${app.packageName}.files", file), app, MainActivity::class.java)
        )
        waitForText("This file can't be opened")
    }

    @Test fun findsEveryKindOfInDocumentLink() = runBlocking {
        val file = app.contentResolver.openFileDescriptor(uri("guide.pdf"), "r")!!
        var chapters = 0
        val links = emptyList<PageLink>().toMutableList()
        app.outlines.load(file, { chapters = it.size }, { links += it })
        assertEquals(20, chapters)
        // Page 2 links to page 40 in six ways, of which the platform renderer reports two.
        assertEquals("$links", 6, links.count { it.page == 1 && it.target == 39 })
    }

    @Test fun rendersInTheSandbox() = runBlocking {
        val document = withTimeout(WAIT) { SandboxedPdfLoader(app).openDocument(uri("guide.pdf")) }
        try {
            assertEquals(60, document.pageCount)
        } finally {
            document.close()
        }
    }

    private companion object {
        /** Generous: CI and software emulators are slow. The app itself has no such waits. */
        val WAIT = InstrumentationRegistry.getArguments().getString("wait")?.toLong() ?: 60_000L
    }
}
