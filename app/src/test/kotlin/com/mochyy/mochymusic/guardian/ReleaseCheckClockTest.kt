package com.mochyy.mochymusic.guardian

import org.junit.Assert.*
import org.junit.Test

class ReleaseCheckClockTest {
    @Test fun conservativeRounding() {
        assertEquals(100L, ReleaseCheckClock.trustedNow(100, 500, 500))
        assertEquals(101L, ReleaseCheckClock.trustedNow(100, 500, 501))
    }

    @Test fun ageBoundary() {
        assertEquals(220L, ReleaseCheckClock.trustedNow(100, 500, 120500))
        assertTrue(runCatching { ReleaseCheckClock.trustedNow(100, 500, 120501) }.isFailure)
    }

    @Test fun rejectsBackwardOrNegativeClock() {
        assertTrue(runCatching { ReleaseCheckClock.trustedNow(100, 500, 499) }.isFailure)
        assertTrue(runCatching { ReleaseCheckClock.trustedNow(100, -1, 0) }.isFailure)
    }

    @Test fun rejectsInvalidAndOverflowedEpoch() {
        assertTrue(runCatching { ReleaseCheckClock.trustedNow(0, 0, 0) }.isFailure)
        assertTrue(runCatching { ReleaseCheckClock.trustedNow(253402300799L, 0, 1) }.isFailure)
        assertTrue(runCatching { ReleaseCheckClock.trustedNow(Long.MAX_VALUE, 0, 1) }.isFailure)
    }

    @Test fun rejectsExpiryAtInstallerBoundary() {
        ReleaseCheckClock.requireUnexpired(101, 100)
        assertTrue(runCatching { ReleaseCheckClock.requireUnexpired(101, 101) }.isFailure)
        assertTrue(runCatching { ReleaseCheckClock.requireUnexpired(101, 102) }.isFailure)
    }
}
