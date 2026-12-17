package com.tessellators.reader

import android.app.Application
import android.os.Process
import androidx.pdf.PdfLoader
import androidx.pdf.PdfSandboxHandle
import androidx.pdf.SandboxedPdfLoader
import com.tessellators.reader.data.ReaderDatabase
import com.tessellators.reader.doc.DocumentOpener
import com.tessellators.reader.doc.ThumbnailStore

/** Manual dependency container. The app is small enough that a DI framework would not earn its place. */
class ReaderApp : Application() {
    lateinit var database: ReaderDatabase
        private set
    lateinit var opener: DocumentOpener
        private set
    lateinit var thumbnails: ThumbnailStore
        private set
    val pdfLoader: PdfLoader by lazy { SandboxedPdfLoader(this) }

    private var sandbox: PdfSandboxHandle? = null

    override fun onCreate() {
        super.onCreate()
        // androidx.pdf renders in an isolated sandbox process that also runs this Application.
        // Isolated processes may not bind services or touch app storage, so do nothing there.
        if (Process.isIsolated()) return
        database = ReaderDatabase.create(this)
        opener = DocumentOpener(this, database.documents())
        thumbnails = ThumbnailStore(this)
        // Warm up the PDF rendering sandbox so the first page appears sooner.
        sandbox = SandboxedPdfLoader.startInitialization(this)
    }
}
