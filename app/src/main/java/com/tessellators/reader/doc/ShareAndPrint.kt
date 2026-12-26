package com.tessellators.reader.doc

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.tessellators.reader.data.DocumentEntity
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.concurrent.thread

private const val PDF = "application/pdf"

private val DocumentEntity.fileName get() = if (displayName.endsWith(".pdf", ignoreCase = true)) displayName else "$displayName.pdf"

/** Share sheet with the original file and its original name. */
fun DocumentEntity.shareIntent(context: Context): Intent {
    val stream: Uri = cachedPath
        ?.let { FileProvider.getUriForFile(context, "${context.packageName}.files", File(it), fileName) }
        ?: uri.toUri()
    val send = Intent(Intent.ACTION_SEND)
        .setType(PDF)
        .putExtra(Intent.EXTRA_STREAM, stream)
        .putExtra(Intent.EXTRA_TITLE, fileName)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(fileName, stream)
    return Intent.createChooser(send, null)
}

/** Prints the original bytes; nothing is rendered again. [context] must be an activity. */
fun DocumentEntity.print(context: Context, failedMessage: String) {
    val source = uri.toUri()
    val resolver = context.applicationContext.contentResolver
    context.getSystemService(PrintManager::class.java)
        .print(
            fileName,
            OriginalFileAdapter(fileName, pageCount, failedMessage) { resolver.openInputStream(source) },
            // Only a suggestion: a printer without A4 and the person printing can still change it.
            PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build(),
        )
}

private class OriginalFileAdapter(
    private val name: String,
    private val pageCount: Int,
    private val failedMessage: String,
    private val open: () -> InputStream?,
) : PrintDocumentAdapter() {

    override fun onLayout(
        old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal,
        callback: LayoutResultCallback, extras: Bundle?,
    ) {
        if (cancel.isCanceled) return callback.onLayoutCancelled()
        val info = PrintDocumentInfo.Builder(name)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(if (pageCount > 0) pageCount else PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
            .build()
        // The file never changes with paper size or colour, so only the first layout is a change.
        callback.onLayoutFinished(info, old == null)
    }

    override fun onWrite(
        pages: Array<out PageRange>, destination: ParcelFileDescriptor, cancel: CancellationSignal,
        callback: WriteResultCallback,
    ) {
        thread(name = "print") {
            try {
                val input = open() ?: throw IOException("No file")
                input.use { from ->
                    ParcelFileDescriptor.AutoCloseOutputStream(destination).use { to ->
                        val buffer = ByteArray(64 * 1024)
                        while (!cancel.isCanceled) {
                            val n = from.read(buffer)
                            if (n < 0) break
                            to.write(buffer, 0, n)
                        }
                    }
                }
                if (cancel.isCanceled) callback.onWriteCancelled()
                else callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (_: IOException) {
                callback.onWriteFailed(failedMessage)
            } catch (_: SecurityException) {
                callback.onWriteFailed(failedMessage)
            }
        }
    }
}
