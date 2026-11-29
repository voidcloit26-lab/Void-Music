package com.mochyy.mochymusic.guardian

import org.junit.Assert.*
import org.junit.Test

class VerifiedLeaseWindowTest {
    private val epoch = 1_800_000_000L
    private val window = VerifiedLeaseWindow(epoch, 1000L, 10, epoch + 86_400L, 2000L)

    @Test fun memoMustBeReverifiedAfterFiveSeconds() {
        assertTrue(window.usable(2000L, 10))
        assertTrue(window.usable(6999L, 10))
        assertFalse(window.usable(7000L, 10))
    }

    @Test fun signedExpiryAlwaysOverridesMemoWindow() {
        val short = window.copy(expiresAt = epoch + 3L)
        assertTrue(short.usable(3000L, 10))
        assertFalse(short.usable(3001L, 10))
        assertFalse(short.usable(4000L, 10))
    }

    @Test fun invalidBootAndClockAnchorsFailClosed() {
        assertFalse(window.usable(1999L, 10))
        assertFalse(window.usable(2000L, 11))
        assertFalse(window.usable(2000L, -1))
        assertFalse(window.copy(boot = -1).usable(2000L, -1))
        assertFalse(window.copy(requestElapsedMs = -1L).usable(2000L, 10))
        assertFalse(window.copy(verifiedElapsedMs = 999L).usable(1000L, 10))
    }

    @Test fun noLeaseBeyondSignedMaximum() {
        assertFalse(window.copy(expiresAt = epoch).usable(2000L, 10))
        assertFalse(window.copy(expiresAt = epoch + 86_401L).usable(2000L, 10))
        val expired = window.copy(verifiedElapsedMs = 86_400_999L)
        assertFalse(expired.usable(86_401_000L, 10))
        assertFalse(expired.usable(86_401_001L, 10))
    }
}
