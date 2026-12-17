package com.tessellators.reader.doc

import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Content fingerprint: SHA-256 over (file size as 8 big-endian bytes, first 64 KB, last 64 KB).
 * Cheap on huge files and independent of the URI the file arrived through.
 */
object Fingerprint {
    const val CHUNK = 64 * 1024

    /**
     * @param size total file size in bytes.
     * @param readAt reads up to `length` bytes at `offset`; must return exactly `length` bytes
     *   unless the end of the file is reached.
     */
    fun compute(size: Long, readAt: (offset: Long, length: Int) -> ByteArray): String {
        require(size >= 0) { "size must be >= 0" }
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(ByteBuffer.allocate(Long.SIZE_BYTES).putLong(size).array())
        val headLen = minOf(size, CHUNK.toLong()).toInt()
        if (headLen > 0) digest.update(readAt(0, headLen))
        // Tail chunk; overlaps the head for files under 128 KB, which is fine and deterministic.
        val tailLen = minOf(size, CHUNK.toLong()).toInt()
        if (tailLen > 0) digest.update(readAt(size - tailLen, tailLen))
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
