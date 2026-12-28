package com.tessellators.reader.text

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.core.os.BundleCompat
import com.tessellators.reader.outline.FileSource
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Reads Markdown and EPUB files, including their pictures, in an isolated process: no permissions, no network, no app
 * storage. Every open document has a process of its own, so one file cannot affect the next.
 *
 * Answers go through a pipe as plain numbers and text, which the app checks again.
 */
class TextService : Service() {
    private val thread = HandlerThread("text")

    override fun onBind(intent: Intent): IBinder {
        thread.start()
        return Messenger(Handler(thread.looper, ::handle)).binder
    }

    /** Also ends a file that keeps the parser busy. */
    override fun onDestroy() = Process.killProcess(Process.myPid())

    private fun handle(message: Message): Boolean {
        val file = BundleCompat.getParcelable(message.data, KEY_FILE, ParcelFileDescriptor::class.java) ?: return true
        val pipe = BundleCompat.getParcelable(message.data, KEY_OUT, ParcelFileDescriptor::class.java) ?: return true
        file.use {
            try {
                DataOutputStream(ParcelFileDescriptor.AutoCloseOutputStream(pipe).buffered(64 * 1024)).use { out ->
                    if (message.what == WHAT_PICTURE) picture(file, message.data.getString(KEY_NAME).orEmpty(), message.arg1, out)
                    else document(file, message.what == WHAT_EPUB, out)
                }
            } catch (_: IOException) {
                // The reader was closed in the meantime.
            }
        }
        return true
    }

    private fun document(file: ParcelFileDescriptor, epub: Boolean, out: DataOutputStream) {
        val document = try {
            if (epub) Epub(FileSource(file), ::sizeOf).parse() else markdown(file)
        } catch (_: ProtectedBookException) {
            return out.writeByte(PROTECTED)
        } catch (_: Exception) {
            return out.writeByte(FAILED)
        } catch (_: StackOverflowError) {
            return out.writeByte(FAILED)
        } catch (_: OutOfMemoryError) {
            return out.writeByte(FAILED)
        }
        out.writeByte(OK)
        TextCodec.write(document, out)
    }

    private fun markdown(file: ParcelFileDescriptor): TextDocument {
        val source = FileSource(file)
        if (source.size !in 0..MAX_MARKDOWN) throw IOException("Too long")
        val bytes = ByteArray(source.size.toInt())
        if (source.read(0, bytes) != bytes.size) throw IOException("Cut off")
        return Markdown.parse(Markdown.decode(bytes) ?: throw IOException("Not a text"))
    }

    private fun sizeOf(start: ByteArray): Pair<Int, Int>? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(start, 0, start.size, options)
        return if (options.outWidth > 0 && options.outHeight > 0) options.outWidth to options.outHeight else null
    }

    private fun picture(file: ParcelFileDescriptor, name: String, width: Int, out: DataOutputStream) {
        val bitmap = try {
            Zip(FileSource(file)).read(name, Epub.MAX_PICTURE)?.let { decode(it, width) }
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
        if (bitmap == null) return out.writeByte(FAILED)
        out.writeByte(OK)
        out.writeInt(bitmap.width)
        out.writeInt(bitmap.height)
        out.writeBoolean(bitmap.hasAlpha())
        val pixels = ByteBuffer.allocate(bitmap.width * bitmap.height * 4)
        bitmap.copyPixelsToBuffer(pixels)
        out.write(pixels.array())
    }

    private fun decode(bytes: ByteArray, wanted: Int): Bitmap? {
        val (w, h) = sizeOf(bytes) ?: return null
        val target = wanted.coerceIn(16, MAX_WIDTH)
        var sample = 1
        while (w / (sample * 2) >= target || w.toLong() / sample * (h / sample) > MAX_PIXELS) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        return if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)
    }

    companion object {
        const val KEY_FILE = "file"
        const val KEY_OUT = "out"
        const val KEY_NAME = "name"
        const val WHAT_MARKDOWN = 1
        const val WHAT_EPUB = 2
        const val WHAT_PICTURE = 3
        const val OK = 0
        const val FAILED = 1
        const val PROTECTED = 2
        const val MAX_PIXELS = 6_000_000L
        private const val MAX_WIDTH = 2_000
        private const val MAX_MARKDOWN = 8_000_000L
    }
}
