package com.tessellators.reader.doc

import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Identity of a document: SHA-256 over its whole content, independent of the address it arrived through.
 * Nothing that is stored about one file can therefore ever be shown for another.
 */
object Fingerprint {
    /** Sets these apart from the identities of versions before 0.8.0, which are plain SHA-256 values. */
    private const val MARK = "c"

    fun of(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(256 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
        return MARK + digest.hex()
    }

    fun isOld(fingerprint: String) = !fingerprint.startsWith(MARK) || fingerprint.length != 65

    /**
     * The identity that versions before 0.8.0 used, from size, start and end of a file. Only for finding the
     * reading position they stored, never for deciding what to show.
     *
     * @param readAt reads up to `length` bytes at `offset`
     */
    fun old(size: Long, readAt: (offset: Long, length: Int) -> ByteArray): String {
        require(size >= 0) { "size must be >= 0" }
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(ByteBuffer.allocate(Long.SIZE_BYTES).putLong(size).array())
        val length = minOf(size, 64 * 1024L).toInt()
        if (length > 0) {
            digest.update(readAt(0, length))
            digest.update(readAt(size - length, length))
        }
        return digest.hex()
    }

    private fun MessageDigest.hex() = digest().joinToString("") { "%02x".format(it) }
}
