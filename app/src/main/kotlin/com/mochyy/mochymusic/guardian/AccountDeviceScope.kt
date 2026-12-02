package com.mochyy.mochymusic.guardian

/** Account-bound device identity for an already verified storage layout.
 * This is not enrollment or authorization. Callers must supply a trusted
 * subject/account mapping and revalidate the live session before using it.
 * The existing installation's legacy alias is never rotated by this helper.
 */
internal class AccountDeviceScope private constructor(
    val account: String,
    val subject: String,
    val keyAlias: String,
    val leaseNamespace: String,
) {
    fun requireSubject(current: String) { require(current == subject) }
    fun requireAccount(current: String) { require(current == account) }

    companion object {
        const val LegacyKeyAlias = "void_guardian_device_v1"
        private val subjectPattern = Regex("user_[A-Za-z0-9]{1,120}")

        fun fromVerifiedLayout(layout: AccountStorageNamespace.Layout, verifiedAccount: String,
                               verifiedSubject: String, persistedLegacyOwner: String?): AccountDeviceScope {
            require(subjectPattern.matches(verifiedSubject))
            require(AccountStorageNamespace.matchesAuthenticatedSelection(layout, verifiedAccount, persistedLegacyOwner))
            return AccountDeviceScope(verifiedAccount, verifiedSubject, layout.deviceKeyAlias, layout.leaseNamespace)
        }
    }
}
