package com.mochyy.mochymusic.guardian

import java.security.MessageDigest

/** A device identity may be selected before registration, but enrollment is
 * limited to the authenticated Clerk session and cannot authorize local storage. */
internal sealed interface AccountDeviceIdentity {
    val keyAlias: String
    fun requireSubject(current: String)
    fun requireSession(current: String)
    fun requireAction(action: String)
}

private val subjectPattern = Regex("user_[A-Za-z0-9]{1,120}")
private val sessionPattern = Regex("sess_[A-Za-z0-9]{1,120}")

private fun secondaryAlias(subject: String): String {
    require(subjectPattern.matches(subject))
    val digest = MessageDigest.getInstance("SHA-256")
        .digest("VOID-secondary-device-v2:$subject".toByteArray(Charsets.US_ASCII))
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    return "void_guardian_device_v2_subject_$digest"
}

/** Explicit secondary onboarding only. The caller must have verified both the
 * current Clerk session and the installation's legacy owner subject. Never use
 * this identity as a fallback after a failed legacy login or a device conflict. */
internal class SecondaryEnrollmentScope private constructor(
    private val subject: String,
    private val session: String,
    override val keyAlias: String,
) : AccountDeviceIdentity {
    override fun requireSubject(current: String) { require(current == subject) }
    override fun requireSession(current: String) { require(current == session) }
    override fun requireAction(action: String) {
        require(action in setOf("identity_role", "register_with_code", "recover", "status"))
    }

    companion object {
        fun forVerifiedSecondary(verifiedSubject: String, verifiedSession: String,
                                 verifiedLegacySubject: String): SecondaryEnrollmentScope {
            require(subjectPattern.matches(verifiedLegacySubject) && verifiedSubject != verifiedLegacySubject)
            require(sessionPattern.matches(verifiedSession))
            return SecondaryEnrollmentScope(verifiedSubject, verifiedSession, secondaryAlias(verifiedSubject))
        }
    }
}

/** Account-bound identity for an already verified storage layout. The same
 * subject-derived key used before registration remains usable after the server
 * assigns the internal account ID. This is not authorization or enrollment. */
internal class AccountDeviceScope private constructor(
    val account: String,
    val subject: String,
    override val keyAlias: String,
    val leaseNamespace: String,
) : AccountDeviceIdentity {
    override fun requireSubject(current: String) { require(current == subject) }
    override fun requireSession(current: String) { require(sessionPattern.matches(current)) }
    override fun requireAction(action: String) {
        // Bound identities must not be repurposed to enroll or recover another account.
        require(action !in setOf("register", "register_with_code", "register_owner", "recover"))
    }
    fun requireAccount(current: String) { require(current == account) }

    companion object {
        const val LegacyKeyAlias = "void_guardian_device_v1"

        fun fromVerifiedLayout(layout: AccountStorageNamespace.Layout, verifiedAccount: String,
                               verifiedSubject: String, persistedLegacyOwner: String?): AccountDeviceScope {
            require(subjectPattern.matches(verifiedSubject))
            require(AccountStorageNamespace.matchesAuthenticatedSelection(layout, verifiedAccount, persistedLegacyOwner))
            return AccountDeviceScope(verifiedAccount, verifiedSubject,
                if (layout.legacy) LegacyKeyAlias else secondaryAlias(verifiedSubject), layout.leaseNamespace)
        }
    }
}
