package com.mochyy.mochymusic.guardian

import org.junit.Assert.*
import org.junit.Test

class GuardianRefreshPolicyTest {
    @Test fun retryOnlyReadLikeAuthDenials() {
        assertTrue(GuardianRefreshPolicy.retryOnce(401))
        assertTrue(GuardianRefreshPolicy.retryOnce(403))
        for (status in listOf(400, 409, 426, 429, 500, 502, 503, 504))
            assertFalse(GuardianRefreshPolicy.retryOnce(status))
    }

    @Test fun tokenAndServiceFailuresDoNotRevokeExistingLease() {
        for (status in listOf(400, 401, 408, 409, 429, 500, 502, 503, 504))
            assertFalse(GuardianRefreshPolicy.invalidateLease(status))
    }

    @Test fun confirmedDenialAndRequiredUpdateLock() {
        assertTrue(GuardianRefreshPolicy.invalidateLease(403))
        assertTrue(GuardianRefreshPolicy.invalidateLease(426))
    }
}
