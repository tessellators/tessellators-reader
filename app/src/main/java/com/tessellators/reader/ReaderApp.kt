package com.tessellators.reader

import android.app.Application
import android.os.Process
import androidx.pdf.PdfLoader
import androidx.pdf.PdfSandboxHandle
import androidx.pdf.SandboxedPdfLoader
import com.tessellators.reader.data.ReaderDatabase
import com.tessellators.reader.doc.DocumentOpener
import com.tessellators.reader.doc.OpeningMark
import com.tessellators.reader.doc.SharedPages
import com.tessellators.reader.doc.ThumbnailStore
import com.tessellators.reader.outline.OutlineLoader
import com.tessellators.reader.settings.SettingsStore
import com.tessellators.reader.update.UpdateChecker
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Manual dependency container. The app is small enough that a DI framework would not earn its place. */
class ReaderApp : Application() {
    /** For work that must finish even when its screen is gone, such as saving the position. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var database: ReaderDatabase
        private set
    lateinit var opener: DocumentOpener
        private set
    lateinit var thumbnails: ThumbnailStore
        private set
    lateinit var sharedPages: SharedPages
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var updates: UpdateChecker
        private set
    lateinit var outlines: OutlineLoader
        private set
    val openingMark by lazy { OpeningMark(File(filesDir, "opening")) }
    val pdfLoader: PdfLoader by lazy { SandboxedPdfLoader(this) }

    private var sandbox: PdfSandboxHandle? = null

    override fun onCreate() {
        super.onCreate()
        // Documents are parsed in isolated processes that also run this Application.
        // Isolated processes may not bind services or touch app storage, so do nothing there.
        if (Process.isIsolated()) return
        database = ReaderDatabase.create(this)
        thumbnails = ThumbnailStore(this, database.documents())
        sharedPages = SharedPages(this, database.documents())
        opener = DocumentOpener(this, database.documents(), scope, thumbnails, sharedPages)
        settings = SettingsStore(this)
        updates = UpdateChecker(settings)
        outlines = OutlineLoader(this)
        // Warm up the PDF rendering sandbox so the first page appears sooner.
        sandbox = SandboxedPdfLoader.startInitialization(this)
        scope.launch { updates.checkIfDue() }
        scope.launch { opener.forgetAllRemoved() }
    }
}
