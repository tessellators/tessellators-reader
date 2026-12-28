package com.tessellators.reader.outline

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import java.io.IOException

/** Positional reads, so the file never has to be copied or read as a whole. */
class FileSource(private val fd: ParcelFileDescriptor) : ByteSource {
    override val size = fd.statSize

    override fun read(offset: Long, into: ByteArray): Int {
        var done = 0
        try {
            while (done < into.size) {
                val n = Os.pread(fd.fileDescriptor, into, done, into.size - done, offset + done)
                if (n <= 0) break
                done += n
            }
        } catch (e: ErrnoException) {
            throw IOException(e)
        }
        return done
    }
}
