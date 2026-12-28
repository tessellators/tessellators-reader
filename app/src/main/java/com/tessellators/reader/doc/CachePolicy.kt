package com.tessellators.reader.doc

/**
 * Decides which private copies make room for a new one: least recently opened first. Files that were only opened
 * and never read go before all others, so that other apps handing over many files cannot push out a book in use.
 */
object CachePolicy {
    const val CAP_BYTES = 500L * 1024 * 1024

    data class Entry(val fingerprint: String, val sizeBytes: Long, val lastOpenedAt: Long, val started: Boolean = false)

    fun toEvict(entries: List<Entry>, incomingBytes: Long, cap: Long = CAP_BYTES): List<Entry> {
        var total = entries.sumOf { it.sizeBytes } + incomingBytes
        return entries.sortedWith(compareBy({ it.started }, { it.lastOpenedAt })).takeWhile { e ->
            (total > cap).also { if (it) total -= e.sizeBytes }
        }
    }
}
