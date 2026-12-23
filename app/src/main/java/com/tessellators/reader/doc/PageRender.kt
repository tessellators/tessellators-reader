package com.tessellators.reader.doc

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.Size
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.pdf.PdfDocument
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One page as a picture on white paper, [width] pixels wide. Null if the page cannot be drawn. */
suspend fun PdfDocument.renderPage(page: Int, width: Int): Bitmap? = try {
    val info = getPageInfo(page)
    val height = (width.toFloat() * info.height / info.width.coerceAtLeast(1)).toInt().coerceIn(1, width * 3)
    val drawn = getPageBitmapSource(page).use { it.getBitmap(Size(width, height)) }
    withContext(Dispatchers.Default) {
        // Pages can be transparent.
        createBitmap(drawn.width, drawn.height).also {
            Canvas(it).run { drawColor(Color.WHITE); drawBitmap(drawn, 0f, 0f, null) }
        }
    }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null // The reader itself reports real errors.
}

/** Share sheet with one page as a PNG in its original colours. */
suspend fun PdfDocument.pageImageIntent(context: Context, title: String, page: Int): Intent? {
    val bitmap = renderPage(page, SHARED_WIDTH) ?: return null
    val name = "${title.take(80)} - ${page + 1}.png"
    val file = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        // Another app may still be reading a picture shared a moment ago.
        val old = System.currentTimeMillis() - 60 * 60 * 1000
        dir.listFiles { f -> f.lastModified() < old }?.forEach { it.delete() }
        File.createTempFile("page", ".png", dir).also { f ->
            f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file, name)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TITLE, name)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(name, uri)
    return Intent.createChooser(send, null)
}

/** Sharp enough to zoom into on the other side, small enough for a chat. */
private const val SHARED_WIDTH = 1800
