package com.mochyy.mochymusic.guardian

import org.junit.Test

class AccountDeviceScopeTest {
    private val a = "a".repeat(32)
    private val b = "b".repeat(32)
    private val c = "c".repeat(32)
    private val owner = LegacyOwnerIdentity.fromVerified(a, "user_A")
    private val legacy = AccountStorageNamespace.select(a, a)
    private val secondary = AccountStorageNamespace.select(b, a)

    private fun scope(layout: AccountStorageNamespace.Layout, account: String = b,
                      subject: String = "user_B", owner: String? = a) =
        AccountDeviceScope.fromVerifiedLayout(layout, account, subject, owner)

    @Test fun keepsLegacyIdentity() {
        val s = scope(legacy, a, "user_A")
        check(s.keyAlias == "void_guardian_device_v1" && s.leaseNamespace == "gate")
    }

    @Test fun isolatesSecondaryIdentity() {
        val s = scope(secondary)
        val t = scope(AccountStorageNamespace.select(c, a), c, "user_C")
        val enrollment = SecondaryEnrollmentScope.forVerifiedSecondary("user_B", "sess_X", owner)
        check(s.keyAlias == enrollment.keyAlias && s.leaseNamespace == "gate_$b")
        check(s.keyAlias.matches(Regex("void_guardian_device_v2_subject_[a-f0-9]{64}")))
        check(s.keyAlias != t.keyAlias && s.leaseNamespace != t.leaseNamespace)
        check(SecondaryEnrollmentScope.forVerifiedSecondary("user_B", "sess_Y", owner).keyAlias == s.keyAlias)
    }

    @Test fun deniesInvalidSelections() {
        check(runCatching { scope(secondary, a) }.isFailure)
        check(runCatching { scope(secondary.copy(legacy = true)) }.isFailure)
        check(runCatching { scope(secondary, owner = null) }.isFailure)
        check(runCatching { scope(secondary, subject = "../user") }.isFailure)
        check(runCatching { SecondaryEnrollmentScope.forVerifiedSecondary("user_A", "sess_X", owner) }.isFailure)
        check(runCatching { SecondaryEnrollmentScope.forVerifiedSecondary("user_B", "bad", owner) }.isFailure)
        check(runCatching { SecondaryEnrollmentScope.forVerifiedSecondary("../user", "sess_X", owner) }.isFailure)
        check(runCatching { LegacyOwnerIdentity.fromVerified(a, "bad") }.isFailure)
        val raw = owner.encode()
        check(raw.length == LegacyOwnerIdentity.EncodedSize && !raw.contains("user_A"))
        check(LegacyOwnerIdentity.decode(raw, a).matchesSubject("user_A"))
        check(!LegacyOwnerIdentity.decode(raw, a).matchesSubject("user_B"))
        for (bad in listOf(raw.dropLast(1), raw + "\n", raw.replaceFirst("v1", "v2"), raw.dropLast(1) + "z")) {
            check(runCatching { LegacyOwnerIdentity.decode(bad, a) }.isFailure)
        }
        check(runCatching { LegacyOwnerIdentity.decode(raw, b) }.isFailure)
    }

    @Test fun deniesMismatchedSubjectAndAccount() {
        val s = scope(secondary)
        s.requireSubject("user_B")
        s.requireAccount(b)
        check(runCatching { s.requireSubject("user_A") }.isFailure)
        check(runCatching { s.requireAccount(a) }.isFailure)
        val enrollment = SecondaryEnrollmentScope.forVerifiedSecondary("user_B", "sess_X", owner)
        enrollment.requireSubject("user_B")
        enrollment.requireSession("sess_X")
        check(runCatching { enrollment.requireSubject("user_C") }.isFailure)
        check(runCatching { enrollment.requireSession("sess_Y") }.isFailure)
        for (action in listOf("identity_role", "register_with_code", "recover", "status")) enrollment.requireAction(action)
        for (action in listOf("lease", "cloud_write", "cloud_read", "rotate_recovery", "register_owner", "release_download")) {
            check(runCatching { enrollment.requireAction(action) }.isFailure)
        }
        s.requireAction("lease")
        s.requireAction("cloud_read")
        for (action in listOf("register", "register_with_code", "register_owner", "recover")) {
            check(runCatching { s.requireAction(action) }.isFailure)
        }
    }
}
