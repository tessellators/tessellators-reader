package com.tessellators.reader.text

import com.tessellators.reader.outline.ByteSource
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * Reads single files out of a ZIP archive by position. Nothing is ever unpacked to storage, and every file has a
 * limit that also holds when the archive lies about its size.
 */
class Zip(private val source: ByteSource) {
    private class Entry(val offset: Long, val packed: Long, val method: Int, val encrypted: Boolean)

    private val entries = HashMap<String, Entry>()
    private val lowerCase = HashMap<String, String>()

    val names: Set<String> get() = entries.keys

    init {
        val tail = bytes(maxOf(0, source.size - END_SEARCH), minOf(source.size, END_SEARCH).toInt())
        val end = (tail.size - END_SIZE downTo 0).firstOrNull { tail.int(it) == 0x06054b50 } ?: throw IOException("Not a ZIP file")
        val size = tail.uint(end + 12)
        val start = tail.uint(end + 16)
        if (size > MAX_DIRECTORY || start + size > source.size) throw IOException("Bad ZIP directory")
        val dir = bytes(start, size.toInt())
        var at = 0
        while (at + 46 <= dir.size && dir.int(at) == 0x02014b50 && entries.size < MAX_ENTRIES) {
            val nameSize = dir.short(at + 28)
            if (at + 46 + nameSize > dir.size) break
            val name = String(dir, at + 46, nameSize)
            entries[name] = Entry(dir.uint(at + 42), dir.uint(at + 20), dir.short(at + 10), dir.short(at + 8) and 1 != 0)
            lowerCase.putIfAbsent(name.lowercase(), name)
            at += 46 + nameSize + dir.short(at + 30) + dir.short(at + 32)
        }
    }

    /** Some books write the names of their files in different ways. */
    fun find(name: String): String? = if (name in entries) name else lowerCase[name.lowercase()]

    /** Null if there is no such file or it cannot be read. With [cut], a longer file is cut off instead of refused. */
    fun read(name: String, limit: Int, cut: Boolean = false): ByteArray? {
        val e = entries[find(name) ?: return null] ?: return null
        if (e.encrypted) return null
        val header = bytes(e.offset, 30)
        if (header.size < 30 || header.int(0) != 0x04034b50) return null
        val from = e.offset + 30 + header.short(26) + header.short(28)
        return when (e.method) {
            0 -> if (e.packed > limit && !cut) null else bytes(from, minOf(e.packed, limit.toLong()).toInt())
            8 -> inflate(from, e.packed, limit, cut)
            else -> null
        }
    }

    private fun inflate(from: Long, packed: Long, limit: Int, cut: Boolean): ByteArray? {
        val inflater = Inflater(true)
        try {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            var at = from
            val end = from + packed
            while (!inflater.finished()) {
                if (inflater.needsInput()) {
                    val chunk = bytes(at, minOf(CHUNK, end - at).toInt())
                    if (chunk.isEmpty()) return null
                    at += chunk.size
                    inflater.setInput(chunk)
                }
                val n = inflater.inflate(buffer)
                if (n == 0 && inflater.needsDictionary()) return null
                if (out.size() + n > limit) {
                    if (!cut) return null
                    out.write(buffer, 0, limit - out.size())
                    break
                }
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        } catch (_: DataFormatException) {
            return null
        } finally {
            inflater.end()
        }
    }

    private fun bytes(offset: Long, size: Int): ByteArray {
        if (size <= 0) return ByteArray(0)
        val room = (source.size - offset).coerceIn(0, size.toLong()).toInt()
        val all = ByteArray(room)
        val n = source.read(offset, all)
        return if (n == room) all else all.copyOf(maxOf(0, n))
    }

    private fun ByteArray.short(at: Int) = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)
    private fun ByteArray.int(at: Int) = short(at) or (short(at + 2) shl 16)
    private fun ByteArray.uint(at: Int) = int(at).toLong() and 0xFFFFFFFFL

    private companion object {
        const val END_SIZE = 22
        const val END_SEARCH = 66_000L
        const val MAX_DIRECTORY = 32_000_000L
        const val MAX_ENTRIES = 100_000
        const val CHUNK = 64 * 1024L
    }
}
