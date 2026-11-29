package com.mochyy.mochymusic.guardian

import org.junit.Assert.*
import org.junit.Test

class GuardianRefreshFenceTest {
    private data class Binding(val account: String, val session: String)

    @Test fun exactPublishedBindingAndGenerationRequired() {
        val binding = Binding("account", "session")
        assertTrue(GuardianRefreshFence.matches(binding, 4, binding, 4))
        assertFalse(GuardianRefreshFence.matches(binding, 4, binding, 5))
        assertFalse(GuardianRefreshFence.matches(binding, 4, null, 4))
    }

    @Test fun equalIdentityDoesNotAuthorizeStaleRefresh() {
        val old = Binding("account", "session")
        val newer = old.copy()
        assertEquals(old, newer)
        assertFalse(GuardianRefreshFence.matches(old, 4, newer, 4))
        assertFalse(GuardianRefreshFence.matches(old, 4, newer.copy(session = "new"), 4))
    }
}
