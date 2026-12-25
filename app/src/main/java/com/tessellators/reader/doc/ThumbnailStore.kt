package com.tessellators.reader.doc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.pdf.PdfDocument
import com.tessellators.reader.data.DocumentDao
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Small first-page thumbnails for Recents, stored as WebP in app-private storage. */
class ThumbnailStore(context: Context, private val dao: DocumentDao) {
    private val dir = File(context.filesDir, "thumbs")
    private val lock = Mutex()

    fun file(fingerprint: String) = File(dir, "$fingerprint.webp")

    suspend fun load(fingerprint: String): Bitmap? = withContext(Dispatchers.IO) {
        val f = file(fingerprint)
        if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    }

    suspend fun ensure(fingerprint: String, document: PdfDocument) {
        val f = file(fingerprint)
        if (f.exists() || document.pageCount == 0) return
        val flat = document.renderPage(0, THUMB_WIDTH_PX) ?: return
        withContext(Dispatchers.IO) {
            lock.withLock {
                // Removed or cleared while the page was drawn.
                if (!dao.isListed(fingerprint)) return@withLock
                dir.mkdirs()
                val tmp = File(dir, "$fingerprint.tmp")
                tmp.outputStream().use { flat.compress(Bitmap.CompressFormat.WEBP_LOSSY, 85, it) }
                tmp.renameTo(f)
            }
        }
    }

    suspend fun delete(fingerprint: String): Unit = lock.withLock { file(fingerprint).delete() }

    suspend fun clear(): Unit = lock.withLock { dir.deleteRecursively() }

    private companion object {
        const val THUMB_WIDTH_PX = 288
    }
}
