package com.tessellators.reader.doc

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.core.net.toUri
import com.tessellators.reader.data.DocumentDao
import com.tessellators.reader.data.DocumentEntity
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Turns an incoming URI into a known document: permission, metadata, fingerprint, database row.
 *
 * When the permission is temporary (mail and chat attachments) the document opens at once from its
 * original URI while a private copy is made in the background, so it stays reopenable from Recents.
 * Copies are named by fingerprint only; an incoming file name never becomes a path.
 */
class DocumentOpener(
    private val context: Context,
    private val dao: DocumentDao,
    /** Outlives screens, so leaving the reader does not abort a copy. */
    private val appScope: CoroutineScope,
    private val thumbnails: ThumbnailStore,
    private val sharedPages: SharedPages,
) {
    sealed interface Result {
        data class Opened(val fingerprint: String) : Result
        /** The other app no longer lets this one read the file, or never did. */
        data object NoPermission : Result
        data object Failed : Result
    }

    private val dir = File(context.filesDir, "documents")
    private val copyLock = Mutex()
    /** A private copy and its entry change together. Held briefly, and only inside [copyLock] if both are needed. */
    private val entryLock = Mutex()

    suspend fun open(uri: Uri): Result = withContext(Dispatchers.IO) {
        // Only other apps' content. A file:// path could point into our own storage.
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return@withContext Result.Failed
        try {
            val persisted = persistPermission(uri)
            val name = displayName(uri)
            val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("No file")
            val size = pfd.statSize
            if (size < 0) {
                // A pipe can be read only once, so it has to be copied before anything else.
                openStream(pfd, name)
            } else {
                val fingerprint = pfd.use { fingerprint(it, size) }
                val cached = entryLock.withLock {
                    val known = dao.get(fingerprint)
                    val file = known?.cachedPath?.let(::File)?.takeIf { it.length() == size }
                    save(known, fingerprint, name, file?.toUri() ?: uri, size, file)
                    file
                }
                if (!persisted && cached == null) appScope.launch(Dispatchers.IO) { keepCopy(fingerprint, uri, size) }
                Result.Opened(fingerprint)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            Result.NoPermission
        } catch (_: Exception) {
            // Providers of other apps can throw anything through the resolver.
            Result.Failed
        }
    }

    private suspend fun openStream(pfd: ParcelFileDescriptor, name: String): Result = copyLock.withLock {
        val temp = newTemp()
        try {
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { copy(it, temp) }
            val size = temp.length()
            val fingerprint = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY)
                .use { fingerprint(it, size) }
            entryLock.withLock {
                val file = adopt(temp, fingerprint, size)
                save(dao.get(fingerprint), fingerprint, name, file.toUri(), size, file)
            }
            Result.Opened(fingerprint)
        } finally {
            temp.delete()
        }
    }

    private suspend fun keepCopy(fingerprint: String, uri: Uri, size: Long) = copyLock.withLock {
        if (size > CachePolicy.CAP_BYTES) return@withLock
        val temp = newTemp()
        try {
            context.contentResolver.openInputStream(uri)?.use { copy(it, temp) }
            // Skip a file that changed while it was copied, or an entry removed in the meantime.
            entryLock.withLock {
                if (temp.length() == size && dao.isListed(fingerprint)) {
                    val file = adopt(temp, fingerprint, size)
                    dao.setCachedCopy(fingerprint, file.toUri().toString(), file.path)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The document stays open; it just cannot be reopened from Recents later.
        } finally {
            temp.delete()
        }
    }

    private fun newTemp(): File {
        dir.mkdirs()
        // Leftovers of a copy that was interrupted by the process ending. Copies hold the lock.
        dir.listFiles { f -> f.extension == "tmp" }?.forEach { it.delete() }
        return File.createTempFile("copy", ".tmp", dir)
    }

    private fun copy(input: java.io.InputStream, to: File) {
        to.outputStream().use { out ->
            val buffer = ByteArray(256 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > CachePolicy.CAP_BYTES) throw IOException("Too large to copy")
                out.write(buffer, 0, n)
            }
        }
    }

    private suspend fun adopt(temp: File, fingerprint: String, size: Long): File {
        val others = dao.cached().filter { it.fingerprint != fingerprint && !it.pinned }
        val evict = CachePolicy.toEvict(
            others.map { CachePolicy.Entry(it.fingerprint, it.sizeBytes, it.lastOpenedAt) }, size,
        )
        for (e in evict) {
            File(dir, "${e.fingerprint}.pdf").delete()
            dao.forgetCachedCopy(e.fingerprint)
        }
        val file = File(dir, "$fingerprint.pdf")
        if (!temp.renameTo(file)) throw IOException("Cannot store the copy")
        return file
    }

    private suspend fun save(
        known: DocumentEntity?, fingerprint: String, name: String, uri: Uri, size: Long, cached: File?,
    ) {
        val base = known ?: DocumentEntity(fingerprint, name, uri.toString(), size, lastOpenedAt = 0)
        dao.upsert(
            base.copy(
                displayName = name,
                uri = uri.toString(),
                sizeBytes = size,
                cachedPath = cached?.path,
                lastOpenedAt = System.currentTimeMillis(),
                hidden = false,
            )
        )
    }

    /** Deletes what is stored about a PDF removed from Recents, except its position. Does nothing after an undo. */
    suspend fun forgetRemoved(fingerprint: String) = withContext(Dispatchers.IO) {
        copyLock.withLock {
            entryLock.withLock {
                if (dao.isListed(fingerprint)) return@withLock
                dao.forgetCachedCopy(fingerprint)
                File(dir, "$fingerprint.pdf").delete()
                thumbnails.delete(fingerprint)
            }
        }
    }

    /** For entries whose undo time ended with the process. */
    suspend fun forgetAllRemoved() = dao.hidden().forEach { forgetRemoved(it) }

    /** Deletes Recents, positions, thumbnails, private copies, shared pages and saved file permissions. */
    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        copyLock.withLock {
            entryLock.withLock {
                dao.deleteAll()
                dir.deleteRecursively()
            }
            // After the entries, so that one still being drawn finds nothing to belong to.
            thumbnails.clear()
            sharedPages.clear()
            val resolver = context.contentResolver
            resolver.persistedUriPermissions.forEach {
                try {
                    resolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: SecurityException) {
                    // Already revoked by its owner.
                }
            }
        }
    }

    private fun persistPermission(uri: Uri): Boolean = try {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        true
    } catch (_: SecurityException) {
        context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
    }

    private fun fingerprint(pfd: ParcelFileDescriptor, size: Long): String {
        val channel = FileInputStream(pfd.fileDescriptor).channel
        return Fingerprint.compute(size) { offset, length ->
            val buf = ByteBuffer.allocate(length)
            var pos = offset
            while (buf.hasRemaining()) {
                val n = channel.read(buf, pos)
                if (n < 0) break
                pos += n
            }
            buf.array().copyOf(buf.position())
        }
    }

    private fun displayName(uri: Uri): String {
        val name = try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
            }
        } catch (_: Exception) {
            null // Some providers throw on query; fall back to the path.
        }
        return (name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment.orEmpty())
            .substringAfterLast('/')
            .filterNot { it.isISOControl() }
            .take(200)
            .ifBlank { "Untitled.pdf" }
    }
}
