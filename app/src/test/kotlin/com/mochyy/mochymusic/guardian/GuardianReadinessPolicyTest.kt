package com.mochyy.mochymusic.guardian

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuardianReadinessPolicyTest {
    @Test fun onlyTransientGatewayStatusesAreEligible() {
        for (status in 100..599) {
            val transient = status in setOf(502, 503, 504)
            assertEquals(if (transient) 1500L else null, GuardianReadinessPolicy.retryDelayMillis(status, 0))
            assertEquals(if (transient) 3000L else null, GuardianReadinessPolicy.retryDelayMillis(status, 1))
        }
    }

    @Test fun retriesAreBounded() {
        for (status in 100..599) {
            assertNull(GuardianReadinessPolicy.retryDelayMillis(status, 2))
            assertNull(GuardianReadinessPolicy.retryDelayMillis(status, -1))
        }
    }

    @Test fun subsequentAttemptsHaveShorterTimeouts() {
        assertEquals(75000, GuardianReadinessPolicy.readTimeoutMillis(0))
        assertEquals(10000, GuardianReadinessPolicy.readTimeoutMillis(1))
        assertEquals(10000, GuardianReadinessPolicy.readTimeoutMillis(2))
    }
}
