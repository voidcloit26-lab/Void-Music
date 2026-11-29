package com.mochyy.mochymusic.guardian

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

class VerifiedUpdateSessionTest {
    private val bytes = ByteArray(70_000) { (it % 251).toByte() }
    private val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 255) }

    @Test fun acceptsOnlyExactCompleteApk() {
        val output = ByteArrayOutputStream()
        VerifiedApkBytes.copy(ByteArrayInputStream(bytes), output, bytes.size.toLong(), digest)
        assertArrayEquals(bytes, output.toByteArray())
        for (bad in listOf(bytes.copyOf(bytes.size - 1), bytes + byteArrayOf(1),
            bytes.copyOf().apply { this[0] = 42 })) {
            assertTrue(runCatching {
                VerifiedApkBytes.copy(ByteArrayInputStream(bad), ByteArrayOutputStream(), bytes.size.toLong(), digest)
            }.isFailure)
        }
    }

    @Test fun cancelledBlockingReadCannotPublishItsChunk() {
        var current = true
        val input = object : ByteArrayInputStream(bytes) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = super.read(b, off, len)
                current = false
                return n
            }
        }
        val output = ByteArrayOutputStream()
        assertTrue(runCatching {
            VerifiedApkBytes.copy(input, output, bytes.size.toLong(), digest) { check(current) }
        }.isFailure)
        assertEquals(0, output.size())
    }

    @Test fun sessionLossAtEofCannotCompleteVerification() {
        var current = true
        val input = object : ByteArrayInputStream(bytes) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = super.read(b, off, len)
                if (n == -1) current = false
                return n
            }
        }
        assertTrue(runCatching {
            VerifiedApkBytes.copy(input, ByteArrayOutputStream(), bytes.size.toLong(), digest) { check(current) }
        }.isFailure)
    }
}
