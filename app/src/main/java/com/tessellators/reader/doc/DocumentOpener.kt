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
import com.tessellators.reader.data.DocumentKind
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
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
            val type = context.contentResolver.getType(uri)
            val size = pfd.statSize
            if (size < 0) {
                // A pipe can be read only once, so it has to be copied before anything else.
                openStream(pfd, name, type)
            } else {
                val (kind, fingerprint) = pfd.use {
                    val kind = DocumentKind.detect(startOf(it), name, type) ?: return@withContext Result.Failed
                    kind to fingerprint(it)
                }
                adoptOldEntry(fingerprint) {
                    context.contentResolver.openFileDescriptor(uri, "r")?.use { oldFingerprint(it, size) }
                }
                val cached = entryLock.withLock {
                    val known = dao.get(fingerprint)
                    val file = known?.cachedPath?.let(::File)?.takeIf { it.length() == size }
                    save(known, fingerprint, name, kind, file?.toUri() ?: uri, size, file)
                    file
                }
                if (!persisted && cached == null) appScope.launch(Dispatchers.IO) { keepCopy(fingerprint, kind, uri, size) }
                Result.Opened(fingerprint)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            Result.NoPermission
        } catch (_: Exception) {
            // Providers of other apps can throw anything through the resolver.
            Result.Failed
        } catch (_: OutOfMemoryError) {
            Result.Failed
        }
    }

    private suspend fun openStream(pfd: ParcelFileDescriptor, name: String, type: String?): Result = copyLock.withLock {
        val temp = newTemp()
        try {
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { copy(it, temp) }
            val size = temp.length()
            val (kind, fingerprint) = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).use {
                DocumentKind.detect(startOf(it), name, type) to fingerprint(it)
            }
            if (kind == null) return@withLock Result.Failed
            adoptOldEntry(fingerprint) {
                ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).use { oldFingerprint(it, size) }
            }
            entryLock.withLock {
                val file = adopt(temp, fingerprint, kind, size)
                save(dao.get(fingerprint), fingerprint, name, kind, file.toUri(), size, file)
            }
            Result.Opened(fingerprint)
        } finally {
            temp.delete()
        }
    }

    private suspend fun keepCopy(fingerprint: String, kind: DocumentKind, uri: Uri, size: Long) = copyLock.withLock {
        if (size > CachePolicy.CAP_BYTES) return@withLock
        val temp = newTemp()
        try {
            context.contentResolver.openInputStream(uri)?.use { copy(it, temp) }
            // Skip a file that is not the same any more, or an entry removed in the meantime.
            val same = temp.length() == size && fingerprint(temp) == fingerprint
            entryLock.withLock {
                if (same && dao.isListed(fingerprint)) {
                    val file = adopt(temp, fingerprint, kind, size)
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

    private fun copy(input: InputStream, to: File) {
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

    private suspend fun adopt(temp: File, fingerprint: String, kind: DocumentKind, size: Long): File {
        val others = dao.cached().filter { it.fingerprint != fingerprint && !it.pinned }
        val evict = CachePolicy.toEvict(
            others.map { CachePolicy.Entry(it.fingerprint, it.sizeBytes, it.lastOpenedAt, started = it.started) }, size,
        )
        for (e in evict) {
            deleteCopy(e.fingerprint)
            dao.forgetCachedCopy(e.fingerprint)
        }
        val file = copyOf(fingerprint, kind)
        if (!temp.renameTo(file)) throw IOException("Cannot store the copy")
        return file
    }

    private fun copyOf(fingerprint: String, kind: DocumentKind) = File(dir, "$fingerprint.${kind.extensions[0]}")

    private fun deleteCopy(fingerprint: String) = DocumentKind.entries.forEach { copyOf(fingerprint, it).delete() }

    private suspend fun save(
        known: DocumentEntity?, fingerprint: String, name: String, kind: DocumentKind, uri: Uri, size: Long, cached: File?,
    ) {
        val base = known ?: DocumentEntity(fingerprint, name, uri.toString(), size, lastOpenedAt = 0)
        dao.upsert(
            base.copy(
                displayName = name,
                kind = kind.name,
                uri = uri.toString(),
                sizeBytes = size,
                cachedPath = cached?.path,
                lastOpenedAt = System.currentTimeMillis(),
                hidden = false,
            )
        )
    }

    /** Deletes what is stored about a document removed from Recents, except its position. Does nothing after an undo. */
    suspend fun forgetRemoved(fingerprint: String) = withContext(Dispatchers.IO) {
        copyLock.withLock {
            entryLock.withLock {
                if (dao.isListed(fingerprint)) return@withLock
                dao.forgetCachedCopy(fingerprint)
                deleteCopy(fingerprint)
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

    /** Files of versions before 0.8.0 get their new identity when they are opened again. Returns the one to use. */
    suspend fun renew(fingerprint: String): String = withContext(Dispatchers.IO) {
        if (!Fingerprint.isOld(fingerprint)) return@withContext fingerprint
        try {
            entryLock.withLock {
                val old = dao.get(fingerprint) ?: return@withLock fingerprint
                val renewed = context.contentResolver.openInputStream(old.uri.toUri())?.use(Fingerprint::of)
                    ?: return@withLock fingerprint
                // Of two entries for one file, the one that was opened last has the better position.
                val other = dao.get(renewed)
                if (other == null || other.lastOpenedAt < old.lastOpenedAt) {
                    val copy = old.cachedPath?.let(::File)?.let { from ->
                        copyOf(renewed, old.type).also { if (!from.renameTo(it)) throw IOException("Cannot rename the copy") }
                    }
                    dao.upsert(old.copy(fingerprint = renewed, uri = copy?.toUri()?.toString() ?: old.uri, cachedPath = copy?.path))
                    thumbnails.rename(fingerprint, renewed)
                }
                forget(fingerprint)
                renewed
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            fingerprint // cannot be read now, which the reader will say
        }
    }

    /** Takes over the reading position that an earlier version stored for this file. */
    private suspend fun adoptOldEntry(fingerprint: String, oldName: () -> String?) = entryLock.withLock {
        if (dao.get(fingerprint) != null) return@withLock
        val name = oldName() ?: return@withLock
        val old = dao.get(name) ?: return@withLock
        // The old identity can belong to another file. A private copy shows whether it does.
        val copy = old.cachedPath?.let(::File)?.takeIf { it.exists() }
        if (copy != null && fingerprint(copy) != fingerprint) return@withLock
        dao.upsert(old.copy(fingerprint = fingerprint, cachedPath = null))
        thumbnails.rename(name, fingerprint)
        forget(name)
    }

    private suspend fun forget(fingerprint: String) {
        dao.delete(fingerprint)
        deleteCopy(fingerprint)
        thumbnails.delete(fingerprint)
    }

    private fun fingerprint(file: File): String = file.inputStream().use(Fingerprint::of)

    private fun fingerprint(pfd: ParcelFileDescriptor): String {
        val channel = FileInputStream(pfd.fileDescriptor).channel
        var at = 0L
        return Fingerprint.of(object : InputStream() {
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(into: ByteArray, offset: Int, length: Int): Int =
                channel.read(ByteBuffer.wrap(into, offset, length), at).also { if (it > 0) at += it }
        })
    }

    private fun oldFingerprint(pfd: ParcelFileDescriptor, size: Long): String {
        val channel = FileInputStream(pfd.fileDescriptor).channel
        return Fingerprint.old(size) { offset, length ->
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

    /** Enough to tell the format. */
    private fun startOf(pfd: ParcelFileDescriptor): ByteArray {
        val buf = ByteBuffer.allocate(1024)
        val channel = FileInputStream(pfd.fileDescriptor).channel
        while (buf.hasRemaining()) if (channel.read(buf, buf.position().toLong()) < 0) break
        return buf.array().copyOf(buf.position())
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
            .let(::cleanName)
            .take(200)
            .ifBlank { "Untitled" }
    }
}
