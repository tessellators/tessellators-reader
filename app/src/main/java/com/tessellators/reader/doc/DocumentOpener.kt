package com.tessellators.reader.doc

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.tessellators.reader.data.DocumentDao
import com.tessellators.reader.data.DocumentEntity
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Turns an incoming URI into a known document: permission, metadata, fingerprint, database row. */
class DocumentOpener(
    private val context: Context,
    private val dao: DocumentDao,
) {
    sealed interface Result {
        data class Opened(val fingerprint: String) : Result
        data object Failed : Result
    }

    suspend fun open(uri: Uri): Result = withContext(Dispatchers.IO) {
        try {
            persistPermissionIfPossible(uri)
            val name = displayName(uri)
            val (size, fingerprint) = openFd(uri).use { pfd ->
                val total = pfd.statSize
                // A negative size means a pipe or stream; caching handles that in milestone 2.
                if (total < 0) return@withContext Result.Failed
                val fp = FileInputStream(pfd.fileDescriptor).channel.use { ch ->
                    Fingerprint.compute(total) { offset, length ->
                        val buf = ByteBuffer.allocate(length)
                        var pos = offset
                        while (buf.hasRemaining()) {
                            val n = ch.read(buf, pos)
                            if (n < 0) break
                            pos += n
                        }
                        buf.array().copyOf(buf.position())
                    }
                }
                total to fp
            }
            val now = System.currentTimeMillis()
            val existing = dao.get(fingerprint)
            dao.upsert(
                existing?.copy(
                    displayName = name,
                    uri = uri.toString(),
                    sizeBytes = size,
                    lastOpenedAt = now,
                    hidden = false,
                ) ?: DocumentEntity(
                    fingerprint = fingerprint,
                    displayName = name,
                    uri = uri.toString(),
                    sizeBytes = size,
                    lastOpenedAt = now,
                )
            )
            Result.Opened(fingerprint)
        } catch (e: IOException) {
            Result.Failed
        } catch (e: SecurityException) {
            Result.Failed
        } catch (e: IllegalArgumentException) {
            Result.Failed
        }
    }

    private fun persistPermissionIfPossible(uri: Uri) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return
        try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            // Temporary grant (e.g. mail attachments). Milestone 2 copies these to the cache.
        }
    }

    private fun openFd(uri: Uri): ParcelFileDescriptor = when (uri.scheme) {
        ContentResolver.SCHEME_FILE ->
            ParcelFileDescriptor.open(File(requireNotNull(uri.path)), ParcelFileDescriptor.MODE_READ_ONLY)
        else -> context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IOException("No file descriptor for $uri")
    }

    private fun displayName(uri: Uri): String {
        if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c ->
                        if (c.moveToFirst()) {
                            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (i >= 0) c.getString(i)?.takeIf { it.isNotBlank() }?.let { return it }
                        }
                    }
            } catch (e: Exception) {
                // Some providers throw on query; fall back to the path segment.
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Untitled.pdf"
    }
}
