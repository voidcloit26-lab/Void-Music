package com.mochyy.mochymusic.guardian

import androidx.datastore.preferences.core.mutablePreferencesOf
import com.mochyy.mochymusic.BuildConfig
import com.mochyy.mochymusic.constants.InnerTubeCookieKey
import com.mochyy.mochymusic.utils.SecretPreferences
import com.mochyy.mochymusic.utils.SecretVault
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ProtectedCredentialVaultTest {
    @After fun resetKey() { SecretVault.useTestKey(null) }

    @Test fun encryptedCredentialRoundTripsAndIsDomainBound() {
        SecretVault.useTestKey(ByteArray(32) { 7 })
        val ciphertext = SecretVault.seal("synthetic-qa-cookie", SecretVault.SettingsDomain)
        assertTrue(ciphertext.startsWith("enc2:"))
        assertFalse(ciphertext.contains("synthetic-qa-cookie"))
        assertEquals("synthetic-qa-cookie", SecretVault.open(ciphertext, SecretVault.SettingsDomain))
        assertNull(SecretVault.open(ciphertext, SecretVault.LinkDomain))
    }

    @Test fun unreadableCredentialSurvivesUnrelatedSettingsWrite() {
        if (!BuildConfig.VOID_GUARDIAN_V2_ENFORCED) return
        SecretVault.useTestKey(ByteArray(32) { 7 })
        val ciphertext = SecretVault.seal("synthetic-qa-cookie", SecretVault.SettingsDomain)
        val stored = mutablePreferencesOf(InnerTubeCookieKey to ciphertext)
        SecretVault.useTestKey(ByteArray(32) { 8 })
        assertNull(SecretVault.open(ciphertext, SecretVault.SettingsDomain))
        val result = SecretPreferences.seal(mutablePreferencesOf(), stored)
        assertEquals(ciphertext, result[InnerTubeCookieKey])
    }

    @Test fun protectedWritesRejectInvalidCiphertextAndEncryptionFailure() {
        if (!BuildConfig.VOID_GUARDIAN_V2_ENFORCED) return
        SecretVault.useTestKey(ByteArray(32) { 7 })
        assertTrue(runCatching { SecretVault.seal("enc2:invalid", SecretVault.SettingsDomain) }.isFailure)
        SecretVault.useTestKey(ByteArray(0))
        assertTrue(runCatching { SecretVault.seal("synthetic-qa-cookie", SecretVault.SettingsDomain) }.isFailure)
    }
}
