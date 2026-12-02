package com.mochyy.mochymusic.guardian

import org.junit.Assert.*
import org.junit.Test

class AccountStorageNamespaceTest {
    private val owner = "a".repeat(32)
    private val second = "b".repeat(32)
    private val third = "c".repeat(32)

    @Test fun existingOwnerRetainsLegacyStorageAndKey() {
        val layout = AccountStorageNamespace.select(owner, owner)
        assertTrue(layout.legacy)
        assertEquals("mochy.db", layout.databaseName)
        assertEquals("settings", layout.settingsName)
        assertNull(layout.filesRoot)
        assertNull(layout.vaultRoot)
        assertEquals("void_guardian_device_v1", layout.deviceKeyAlias)
        assertEquals("gate", layout.leaseNamespace)
        assertTrue(layout.externalStorageAllowed)
        assertEquals(layout, AccountStorageNamespace.select(owner, null, true))
    }

    @Test fun additionalAccountsGetDistinctPathsAndKeys() {
        val a = AccountStorageNamespace.select(second, owner, true)
        val b = AccountStorageNamespace.select(third, owner)
        assertFalse(a.legacy)
        assertFalse(a.externalStorageAllowed)
        assertNotEquals(a.databaseName, b.databaseName)
        assertNotEquals(a.settingsName, b.settingsName)
        assertNotEquals(a.filesRoot, b.filesRoot)
        assertNotEquals(a.vaultRoot, b.vaultRoot)
        assertNotEquals(AccountDeviceScope.fromVerifiedLayout(a, second, "user_B", owner).keyAlias,
            AccountDeviceScope.fromVerifiedLayout(b, third, "user_C", owner).keyAlias)
        assertNotEquals(a.leaseNamespace, b.leaseNamespace)
    }

    @Test fun damagedMarkerAndUnconfirmedClaimFailClosed() {
        assertTrue(runCatching { AccountStorageNamespace.select(owner, null) }.isFailure)
        for (invalid in listOf("", "../escape", "A".repeat(32), "x".repeat(32), "a".repeat(33))) {
            assertTrue(runCatching { AccountStorageNamespace.select(invalid, owner) }.isFailure)
            assertTrue(runCatching { AccountStorageNamespace.select(owner, invalid, true) }.isFailure)
        }
    }

    @Test fun selectionDoesNotAuthorizeDifferentAccount() {
        val selected = AccountStorageNamespace.select(second, owner)
        assertTrue(AccountStorageNamespace.matchesAuthenticatedSelection(selected, second, owner))
        assertFalse(AccountStorageNamespace.matchesAuthenticatedSelection(selected, owner, owner))
        assertFalse(AccountStorageNamespace.matchesAuthenticatedSelection(selected, "../escape", owner))
    }
    @Test fun persistedOwnerAndEntireLayoutMustMatch() {
        val selected = AccountStorageNamespace.select(second, owner)
        assertFalse(AccountStorageNamespace.matchesAuthenticatedSelection(selected.copy(legacy = true), second, owner))
        assertFalse(AccountStorageNamespace.matchesAuthenticatedSelection(selected, second, null))
        assertFalse(AccountStorageNamespace.matchesAuthenticatedSelection(selected, second, "corrupt"))
        assertFalse(AccountStorageNamespace.matchesAuthenticatedSelection(selected, second, second))
        assertFalse(AccountStorageNamespace.matchesAuthenticatedSelection(
            AccountStorageNamespace.select(owner, owner).copy(legacy = false), owner, owner))
    }

    @Test fun firstClaimMustBePersistedBeforeUse() {
        val selected = AccountStorageNamespace.select(owner, null, true)
        assertFalse(AccountStorageNamespace.matchesAuthenticatedSelection(selected, owner, null))
        assertTrue(AccountStorageNamespace.matchesAuthenticatedSelection(selected, owner, owner))
    }

    @Test fun directConstructionAndCopyValidateAccount() {
        val selected = AccountStorageNamespace.select(second, owner)
        assertTrue(runCatching { selected.copy(account = "../escape") }.isFailure)
        assertTrue(runCatching { AccountStorageNamespace.Layout("../escape", false) }.isFailure)
    }
}
