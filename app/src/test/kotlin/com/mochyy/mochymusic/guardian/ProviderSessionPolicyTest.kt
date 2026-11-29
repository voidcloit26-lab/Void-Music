package com.mochyy.mochymusic.guardian

import org.junit.Assert.*
import org.junit.Test

class ProviderSessionPolicyTest {
    @Test fun lockedSessionCannotReceiveStoredProviderCredentials() {
        assertNull(ProviderSessionPolicy.select(false, "visitor", "sync", "cookie", true))
    }

    @Test fun verifiedOwnerRecoversExistingCredentials() {
        assertEquals(
            ProviderSessionPolicy.Snapshot("visitor", "sync", "cookie", true),
            ProviderSessionPolicy.select(true, "visitor", "prefix||sync", "cookie", true)
        )
        assertEquals("sync", ProviderSessionPolicy.select(true, null, "sync||", null, null)?.dataSyncId)
    }

    @Test fun emptyCredentialFieldsAreNotAttached() {
        assertEquals(
            ProviderSessionPolicy.Snapshot(null, null, null, null),
            ProviderSessionPolicy.select(true, "null", null, " ", null)
        )
    }
}
