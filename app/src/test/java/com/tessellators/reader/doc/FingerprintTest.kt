package com.tessellators.reader.doc

import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FingerprintTest {

    private fun fp(data: ByteArray) = Fingerprint.of(data.inputStream())
    private fun old(data: ByteArray) = Fingerprint.old(data.size.toLong()) { offset, length ->
        data.copyOfRange(offset.toInt(), offset.toInt() + length)
    }

    private fun sample(size: Int) = ByteArray(size) { (it % 251).toByte() }

    @Test fun isTheHashOfTheWholeContent() {
        val data = sample(700_000)
        val expected = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        assertEquals("c$expected", fp(data))
    }

    @Test fun everyByteCounts() {
        val base = sample(300_000)
        for (at in listOf(0, 10, 70_000, 150_000, 299_999)) {
            assertNotEquals("byte $at", fp(base), fp(base.copyOf().also { it[at] = 99 }))
        }
        assertNotEquals(fp(base), fp(sample(300_001)))
    }

    @Test fun oldAndNewIdentitiesAreToldApart() {
        assertTrue(Fingerprint.isOld(old(sample(1_000))))
        assertFalse(Fingerprint.isOld(fp(sample(1_000))))
    }

    /** Positions stored by earlier versions are found by these values. */
    @Test fun oldIdentityStaysTheSame() {
        assertEquals("84e01709c427c78312b2469f33ae47bc3173a5fe9846d068a46e784c66bc9cd0", old(sample(200_000)))
        assertEquals("6bbb1026316442d9ade2fc3c01e4907ed7b2469a1c3670b3f473b65a89a7e49a", old("hello".toByteArray()))
        assertEquals("af5570f5a1810b7af78caf4bc70a660f0df51e42baf91d4de5b2328de0e83dfc", old(ByteArray(0)))
    }
}
