package com.mochyy.mochymusic.guardian

import org.junit.Assert.assertEquals
import org.junit.Test

class OwnerMfaHintTest {
    @Test fun missingSecondFactor() {
        assertEquals(OwnerMfaHint.MISSING_SECOND_FACTOR, OwnerMfaHint.fromAges(0, -1))
    }

    @Test fun staleFactors() {
        assertEquals(OwnerMfaHint.STALE_FACTORS, OwnerMfaHint.fromAges(5, 0))
        assertEquals(OwnerMfaHint.STALE_FACTORS, OwnerMfaHint.fromAges(0, 5))
    }

    @Test fun recentFactors() {
        assertEquals(OwnerMfaHint.RECENT_FACTORS, OwnerMfaHint.fromAges(0, 0))
        assertEquals(OwnerMfaHint.RECENT_FACTORS, OwnerMfaHint.fromAges(4, 4))
        for (action in listOf("summary", "member", "audit", "codes/list", "codes/history")) {
            assertEquals(OwnerMfaHint.RECENT_FACTORS, OwnerMfaHint.forAction(action, 29, 29))
            assertEquals(OwnerMfaHint.STALE_FACTORS, OwnerMfaHint.forAction(action, 30, 0))
            assertEquals(OwnerMfaHint.MISSING_SECOND_FACTOR, OwnerMfaHint.forAction(action, 0, -1))
        }
        for (action in listOf("price", "state", "codes/create", "codes/cancel", "codes/cancel_many", "unknown")) {
            assertEquals(OwnerMfaHint.RECENT_FACTORS, OwnerMfaHint.forAction(action, 4, 4))
            assertEquals(OwnerMfaHint.STALE_FACTORS, OwnerMfaHint.forAction(action, 5, 0))
        }
    }

    @Test fun malformedClaimsRemainUnknown() {
        assertEquals(OwnerMfaHint.UNKNOWN, OwnerMfaHint.fromAges("0", 0))
        assertEquals(OwnerMfaHint.UNKNOWN, OwnerMfaHint.fromAges(null, -1))
        assertEquals(OwnerMfaHint.UNKNOWN, OwnerMfaHint.fromAges(0, -2))
    }
}
