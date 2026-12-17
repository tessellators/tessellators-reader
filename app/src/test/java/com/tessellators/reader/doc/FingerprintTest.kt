package com.tessellators.reader.doc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FingerprintTest {

    private fun fp(data: ByteArray) = Fingerprint.compute(data.size.toLong()) { offset, length ->
        data.copyOfRange(offset.toInt(), offset.toInt() + length)
    }

    private fun sample(size: Int) = ByteArray(size) { (it % 251).toByte() }

    @Test
    fun matchesIndependentReference() {
        // Reference computed with Python hashlib over the same definition.
        assertEquals(
            "84e01709c427c78312b2469f33ae47bc3173a5fe9846d068a46e784c66bc9cd0",
            fp(sample(200_000)),
        )
    }

    @Test
    fun smallFileHashesHeadAndTailOverlap() {
        assertEquals(
            "6bbb1026316442d9ade2fc3c01e4907ed7b2469a1c3670b3f473b65a89a7e49a",
            fp("hello".toByteArray()),
        )
    }

    @Test
    fun emptyFileIsStable() {
        assertEquals(
            "af5570f5a1810b7af78caf4bc70a660f0df51e42baf91d4de5b2328de0e83dfc",
            fp(ByteArray(0)),
        )
    }

    @Test
    fun sameBytesFromDifferentSourcesMatch() {
        val a = sample(300_000)
        val b = a.copyOf()
        assertEquals(fp(a), fp(b))
    }

    @Test
    fun changeInHeadOrTailChangesFingerprint() {
        val base = sample(300_000)
        val head = base.copyOf().also { it[10] = 99 }
        val tail = base.copyOf().also { it[it.size - 10] = 99 }
        assertNotEquals(fp(base), fp(head))
        assertNotEquals(fp(base), fp(tail))
    }

    @Test
    fun sizeChangeChangesFingerprint() {
        val a = sample(300_000)
        val b = sample(300_001)
        assertNotEquals(fp(a), fp(b))
    }

    @Test
    fun middleIsNotHashedByDesign() {
        val base = sample(300_000)
        val middle = base.copyOf().also { it[150_000] = 99 }
        assertEquals(fp(base), fp(middle))
    }

    @Test
    fun readsOnlyTwoChunks() {
        val data = sample(10_000_000)
        var bytesRead = 0L
        Fingerprint.compute(data.size.toLong()) { offset, length ->
            bytesRead += length
            data.copyOfRange(offset.toInt(), offset.toInt() + length)
        }
        assertEquals(2L * Fingerprint.CHUNK, bytesRead)
    }
}
