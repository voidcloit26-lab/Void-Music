// SecretPreferences.kt

package com.mochyy.mochymusic.utils

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.mochyy.mochymusic.constants.DataSyncIdKey
import com.mochyy.mochymusic.constants.DeeplApiKey
import com.mochyy.mochymusic.constants.DiscordAccessTokenKey
import com.mochyy.mochymusic.constants.DiscordRefreshTokenKey
import com.mochyy.mochymusic.constants.InnerTubeCookieKey
import com.mochyy.mochymusic.constants.LastFMSessionKey
import com.mochyy.mochymusic.constants.LibreFmSessionKey
import com.mochyy.mochymusic.constants.MonochromePlaybackApiTokenKey
import com.mochyy.mochymusic.constants.OpenRouterApiKey
import com.mochyy.mochymusic.constants.ProxyPasswordKey
import com.mochyy.mochymusic.constants.TurnstileBypassTokenKey
import com.mochyy.mochymusic.constants.VisitorDataKey
import com.mochyy.mochymusic.guardian.SettingsSessionFence
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

// the settings store with its secrets sealed on disk and plain in memory, so every reader and writer in the app sees them as before
class SecretPreferences(
    private val raw: DataStore<Preferences>,
    private val accessTicket: (() -> Any?)? = null,
    authorizationChanges: Flow<Long>? = null,
) : DataStore<Preferences> {
    internal fun captureSession() = SettingsSessionFence(accessTicket)

    private fun visible(stored: Preferences): Preferences =
        captureSession().read(stored, ::unseal, ::redact)

    // The ordinary UI cache may still hold the previous owner's view until
    // the collector sees the gate revision; never return secrets while locked.
    internal fun visibleCached(prefs: Preferences): Preferences =
        if (accessTicket != null && accessTicket.invoke() == null) redact(prefs) else prefs

    override val data: Flow<Preferences> = if (accessTicket == null) raw.data.map(::unseal)
        else combine(raw.data, requireNotNull(authorizationChanges)) { stored, _ -> visible(stored) }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        if (accessTicket == null) {
            val stored = raw.updateData { stored -> seal(transform(unseal(stored)), stored) }
            return unseal(stored)
        }
        val fence = captureSession()
        val stored = raw.updateData { before ->
            if (!fence.unchanged()) throw CancellationException("Settings session changed")
            val proposed = transform(fence.read(before, ::unseal, ::redact))
            if (!fence.unchanged()) throw CancellationException("Settings session changed")
            val result = if (fence.canReadSecrets) seal(proposed, before) else {
                // Permit ordinary configuration changes before login, without
                // exposing, replacing or erasing any original credential.
                if (SecretKeys.any { proposed[it] != null }) throw CancellationException("Settings credentials are locked")
                proposed.toMutablePreferences().apply {
                    for (key in SecretKeys) before[key]?.let { this[key] = it }
                }
            }
            if (!fence.unchanged()) throw CancellationException("Settings session changed")
            result
        }
        return fence.read(stored, ::unseal, ::redact)
    }

    // upgrade plain or old enc1 secrets to the new random-key vault on boot
    suspend fun sealLeftovers() {
        val fence = captureSession()
        if (!fence.canReadSecrets || !fence.unchanged()) return
        val stored = raw.data.first()
        if (SecretKeys.none { key -> stored[key]?.let { SecretVault.needsUpgrade(it) } == true }) return
        raw.updateData {
            if (!fence.unchanged()) it
            else {
                val upgraded = seal(fence.read(it, ::unseal, ::redact), it)
                if (fence.unchanged()) upgraded else it
            }
        }
    }

    companion object {
        // yt cookies, tokens, api keys — stuff nobody else should ever see
        val SecretKeys: List<Preferences.Key<String>> = listOf(
            InnerTubeCookieKey,
            VisitorDataKey,
            DataSyncIdKey,
            DiscordAccessTokenKey,
            DiscordRefreshTokenKey,
            LastFMSessionKey,
            LibreFmSessionKey,
            OpenRouterApiKey,
            DeeplApiKey,
            MonochromePlaybackApiTokenKey,
            TurnstileBypassTokenKey,
            ProxyPasswordKey,
        )

        private fun redact(stored: Preferences): Preferences = stored.toMutablePreferences().apply {
            for (key in SecretKeys) remove(key)
        }

        // open secrets for the app and keep SecretGuard updated so modules can't smuggle them out
        fun unseal(stored: Preferences): Preferences {
            val out = stored.toMutablePreferences()
            val active = ArrayList<String>(SecretKeys.size)
            for (key in SecretKeys) {
                val value = stored[key] ?: continue
                val plain = SecretVault.open(value, SecretVault.SettingsDomain)
                if (plain == null) {
                    out.remove(key)
                } else {
                    if (plain != value) out[key] = plain
                    if (key != VisitorDataKey && plain.isNotBlank()) active += plain
                }
            }
            com.mochyy.mochymusic.modules.security.SecretGuard.register("settings", *active.toTypedArray())
            return out
        }

        fun seal(plain: Preferences, stored: Preferences): Preferences {
            val out = plain.toMutablePreferences()
            for (key in SecretKeys) {
                val before = stored[key]
                val value = plain[key]
                // An unreadable credential is hidden from the in-memory view.
                // Do not mistake that for an explicit deletion during unrelated
                // preference updates, including boot-time encryption migration.
                if (value == null) {
                    if (com.mochyy.mochymusic.BuildConfig.VOID_GUARDIAN_V2_ENFORCED &&
                        before != null && SecretVault.isSealed(before) &&
                        SecretVault.open(before, SecretVault.SettingsDomain) == null) {
                        out[key] = before
                    }
                    continue
                }
                out[key] = if (before != null && !SecretVault.needsUpgrade(before) && SecretVault.open(before, SecretVault.SettingsDomain) == value) {
                    before
                } else {
                    SecretVault.seal(value, SecretVault.SettingsDomain)
                }
            }
            return out
        }
    }
}
