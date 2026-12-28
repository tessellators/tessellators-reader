package com.tessellators.reader.doc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.tessellators.reader.data.DocumentDao
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Small pictures of first pages and book covers for Recents, stored as WebP in app-private storage. */
class ThumbnailStore(context: Context, private val dao: DocumentDao) {
    private val dir = File(context.filesDir, "thumbs")
    private val lock = Mutex()

    fun file(fingerprint: String) = File(dir, "$fingerprint.webp")

    suspend fun load(fingerprint: String): Bitmap? = withContext(Dispatchers.IO) {
        val f = file(fingerprint)
        if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    }

    suspend fun ensure(fingerprint: String, picture: suspend (width: Int) -> Bitmap?) {
        val f = file(fingerprint)
        if (f.exists()) return
        val flat = picture(THUMB_WIDTH_PX) ?: return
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

    suspend fun rename(from: String, to: String): Unit = lock.withLock { file(from).renameTo(file(to)) }

    suspend fun delete(fingerprint: String): Unit = lock.withLock { file(fingerprint).delete() }

    suspend fun clear(): Unit = lock.withLock { dir.deleteRecursively() }

    private companion object {
        const val THUMB_WIDTH_PX = 288
    }
}
