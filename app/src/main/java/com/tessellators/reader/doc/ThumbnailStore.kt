package com.tessellators.reader.doc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Size
import androidx.core.graphics.createBitmap
import androidx.pdf.PdfDocument
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Small first-page thumbnails for Recents, stored as WebP in app-private storage. */
class ThumbnailStore(context: Context) {
    private val dir = File(context.filesDir, "thumbs")

    fun file(fingerprint: String) = File(dir, "$fingerprint.webp")

    suspend fun load(fingerprint: String): Bitmap? = withContext(Dispatchers.IO) {
        val f = file(fingerprint)
        if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    }

    suspend fun ensure(fingerprint: String, document: PdfDocument) {
        val f = file(fingerprint)
        if (f.exists() || document.pageCount == 0) return
        val info = document.getPageInfo(0)
        if (info.width <= 0 || info.height <= 0) return
        val width = THUMB_WIDTH_PX
        val height = (info.height.toFloat() / info.width * width).toInt().coerceIn(1, width * 3)
        val source = document.getPageBitmapSource(0)
        val rendered = try {
            source.getBitmap(Size(width, height))
        } finally {
            source.close()
        }
        withContext(Dispatchers.IO) {
            // Pages can be transparent; flatten onto white so the thumbnail reads like paper.
            val flat = createBitmap(rendered.width, rendered.height)
            android.graphics.Canvas(flat).apply {
                drawColor(Color.WHITE)
                drawBitmap(rendered, 0f, 0f, null)
            }
            dir.mkdirs()
            val tmp = File(dir, "$fingerprint.tmp")
            tmp.outputStream().use { flat.compress(Bitmap.CompressFormat.WEBP_LOSSY, 85, it) }
            tmp.renameTo(f)
            flat.recycle()
        }
    }

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    private companion object {
        const val THUMB_WIDTH_PX = 192
    }
}
