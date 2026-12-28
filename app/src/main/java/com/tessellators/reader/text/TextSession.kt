package com.tessellators.reader.text

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.os.Bundle
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import androidx.core.graphics.createBitmap
import com.tessellators.reader.data.DocumentKind
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.Executor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The app's side of one open Markdown or EPUB file: keeps its isolated [TextService] running until [close].
 * [openFile] gives a new handle to the file each time.
 */
class TextSession(private val context: Context, private val openFile: suspend () -> ParcelFileDescriptor?) {
    private val service = MutableStateFlow<Messenger?>(null)
    private val one = Mutex()
    private var bound = false
    @Volatile private var closed = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) { service.value = Messenger(binder) }
        override fun onServiceDisconnected(name: ComponentName) { service.value = null }
    }

    /** Throws [ProtectedBookException] for a book with copy protection, [IOException] for everything else that fails. */
    suspend fun document(kind: DocumentKind): TextDocument {
        val what = if (kind == DocumentKind.Epub) TextService.WHAT_EPUB else TextService.WHAT_MARKDOWN
        return ask(what, TIMEOUT_MS) { TextCodec.read(it) }
    }

    /** About as wide as asked, or null if it cannot be shown. */
    suspend fun picture(name: String, width: Int): Bitmap? = try {
        ask(TextService.WHAT_PICTURE, PICTURE_TIMEOUT_MS, name, width) { input ->
            val w = input.readInt()
            val h = input.readInt()
            val alpha = input.readBoolean()
            if (w !in 1..20_000 || h !in 1..20_000 || w.toLong() * h > TextService.MAX_PIXELS) throw IOException("Bad size")
            val pixels = ByteArray(w * h * 4).also(input::readFully)
            createBitmap(w, h).apply {
                copyPixelsFromBuffer(ByteBuffer.wrap(pixels))
                setHasAlpha(alpha)
            }
        }
    } catch (_: IOException) {
        null
    }

    private suspend fun <T> ask(
        what: Int, timeout: Long, name: String? = null, width: Int = 0, read: (DataInputStream) -> T,
    ): T = one.withLock {
        if (closed) throw IOException("Closed")
        if (!bound) {
            // A name of its own gives every document its own process.
            bound = context.bindIsolatedService(
                Intent(context, TextService::class.java), Context.BIND_AUTO_CREATE, "d" + UUID.randomUUID().toString().replace("-", ""),
                Executor(Runnable::run), connection,
            )
            if (!bound) throw IOException("No service")
        }
        val messenger = withTimeoutOrNull(START_MS) { service.filterNotNull().first() } ?: throw IOException("No service")
        withContext(Dispatchers.IO) {
            val file = openFile() ?: throw IOException("No file")
            val (from, to) = ParcelFileDescriptor.createPipe()
            from.use {
                try {
                    messenger.send(Message.obtain(null, what, width, 0).apply {
                        data = Bundle().apply {
                            putParcelable(TextService.KEY_FILE, file)
                            putParcelable(TextService.KEY_OUT, to)
                            putString(TextService.KEY_NAME, name)
                        }
                    })
                } catch (e: RemoteException) {
                    throw IOException(e)
                } finally {
                    // The service has its own handles now. Ours would keep the pipe open if it died.
                    file.close()
                    to.close()
                }
                val input = DataInputStream(PipeInput(from, SystemClock.elapsedRealtime() + timeout).buffered(64 * 1024))
                when (input.readByte().toInt()) {
                    TextService.OK -> read(input)
                    TextService.PROTECTED -> throw ProtectedBookException()
                    else -> throw IOException("Cannot be read")
                }
            }
        }
    }

    fun close() {
        closed = true
        if (bound) context.unbindService(connection)
        bound = false
        service.value = null
    }

    /** Reads with a deadline, because the other side may never answer. */
    private class PipeInput(private val pipe: ParcelFileDescriptor, private val deadline: Long) : InputStream() {
        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }

        override fun read(into: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            try {
                val left = deadline - SystemClock.elapsedRealtime()
                val poll = StructPollfd().apply { fd = pipe.fileDescriptor; events = OsConstants.POLLIN.toShort() }
                if (left <= 0 || Os.poll(arrayOf(poll), left.toInt()) == 0) throw IOException("No answer in time")
                val n = Os.read(pipe.fileDescriptor, into, offset, length)
                return if (n == 0) -1 else n
            } catch (e: ErrnoException) {
                throw IOException(e)
            }
        }
    }

    private companion object {
        const val START_MS = 15_000L
        const val TIMEOUT_MS = 60_000L
        const val PICTURE_TIMEOUT_MS = 20_000L
    }
}
