package com.mochyy.mochymusic.guardian

/** Paths for future verified account-scoped settings and vault construction.
 * No authorization or account switch is performed by this plan. */
internal class AccountSettingsPlan private constructor(
    val settingsName: String,
    val vaultRelativeRoot: String?,
    val wrappingAliasPrefix: String,
    val allowLegacyCiphertext: Boolean,
) {
    companion object {
        const val LegacySettingsName = "settings"
        const val LegacyWrappingAliasPrefix = "mochy_k_"

        fun verified(layout: AccountStorageNamespace.Layout, account: String,
                     persistedOwner: String?): AccountSettingsPlan {
            require(AccountStorageNamespace.matchesAuthenticatedSelection(layout, account, persistedOwner))
            return if (layout.legacy) AccountSettingsPlan(LegacySettingsName, null, LegacyWrappingAliasPrefix, true)
            else AccountSettingsPlan(layout.settingsName, requireNotNull(layout.vaultRoot), "void_vault_${account}_", false)
        }
    }
}
