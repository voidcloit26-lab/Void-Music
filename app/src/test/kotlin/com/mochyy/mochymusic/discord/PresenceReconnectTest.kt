package com.mochyy.mochymusic.discord

import org.junit.Assert.*
import org.junit.Test

class PresenceReconnectTest {
    @Test fun failedCallbacksRetryAndRecover() {
        val retry = PresenceRetry()
        assertTrue(retry.due(0, true))
        retry.begin(0, 3)
        retry.observe(100, 3)
        assertFalse(retry.shouldRecreate(100))
        assertFalse(retry.due(5099, true))
        assertTrue(retry.due(5100, true))
        retry.begin(5100, 3)
        retry.observe(5200, 3)
        assertTrue(retry.shouldRecreate(15200))
        retry.recreated(15200)
        assertFalse(retry.shouldRecreate(15200))
        retry.begin(15200, 3)
        retry.observe(15300, 2)
        assertEquals(PresenceRetry.Phase.Accepted, retry.phase)
        assertTrue(retry.due(75200, false))
    }

    @Test fun timeoutAndRecreationCooldownSurvivePause() {
        val retry = PresenceRetry()
        retry.begin(0, 3)
        retry.observe(14999, 1)
        assertEquals(PresenceRetry.Phase.Pending, retry.phase)
        retry.observe(15000, 1)
        assertEquals(PresenceRetry.Phase.Retry, retry.phase)
        retry.begin(20000, 3)
        retry.observe(21000, 3)
        retry.recreated(31000)
        retry.reset()
        retry.begin(32000, 3)
        retry.observe(32100, 3)
        retry.begin(37100, 3)
        retry.observe(37200, 3)
        assertFalse(retry.shouldRecreate(90999))
        assertTrue(retry.shouldRecreate(91000))
    }
}
