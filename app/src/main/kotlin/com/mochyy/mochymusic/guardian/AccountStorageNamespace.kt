package com.mochyy.mochymusic.guardian

/**
 * Future multi-account storage naming contract. Pure and intentionally not wired
 * to Hilt or playback: all consumers must move together before switching is enabled.
 * Existing owner's paths and device key remain unchanged. An unknown or damaged
 * owner marker must never silently select another account's library.
 */
internal object AccountStorageNamespace {
    private val id = Regex("[a-f0-9]{32}")

    data class Layout internal constructor(val account: String, val legacy: Boolean) {
        init { require(id.matches(account)) }
        val databaseName: String get() = if (legacy) "mochy.db" else "void_${account}.db"
        val settingsName: String get() = if (legacy) "settings" else "void_${account}_settings"
        val filesRoot: String? get() = if (legacy) null else "void_accounts/$account"
        val vaultRoot: String? get() = filesRoot
        val deviceKeyAlias: String get() = if (legacy) "void_guardian_device_v1"
            else "void_guardian_device_v2_$account"
        val leaseNamespace: String get() = if (legacy) "gate" else "gate_$account"
        val externalStorageAllowed: Boolean get() = legacy
    }

    /** Call only with a server-verified account and a verified existing owner.
     * A first installation must explicitly claim the legacy namespace before use. */
    fun select(verifiedAccount: String, legacyOwner: String?, confirmedFirstClaim: Boolean = false): Layout {
        require(id.matches(verifiedAccount))
        require(legacyOwner == null || id.matches(legacyOwner)) { "Invalid owner marker" }
        if (legacyOwner == null) {
            require(confirmedFirstClaim) { "Legacy ownership must be explicitly confirmed" }
            return Layout(verifiedAccount, true)
        }
        return Layout(verifiedAccount, legacyOwner == verifiedAccount)
    }

    /** A pending selection is not authorization. Recompute the entire layout from
     * the verified account and persisted owner, including the legacy flag. A first
     * claim must be persisted and read back before any library is opened. */
    fun matchesAuthenticatedSelection(layout: Layout, verifiedAccount: String, legacyOwner: String?): Boolean =
        legacyOwner != null && runCatching { select(verifiedAccount, legacyOwner) == layout }.getOrDefault(false)
}
