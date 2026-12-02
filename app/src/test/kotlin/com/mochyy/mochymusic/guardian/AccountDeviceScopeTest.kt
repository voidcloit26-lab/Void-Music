package com.mochyy.mochymusic.guardian

import org.junit.Test

class AccountDeviceScopeTest {
    private val a = "a".repeat(32)
    private val b = "b".repeat(32)
    private val c = "c".repeat(32)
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
        check(s.keyAlias == "void_guardian_device_v2_$b" && s.leaseNamespace == "gate_$b")
        check(s.keyAlias != t.keyAlias && s.leaseNamespace != t.leaseNamespace)
    }

    @Test fun deniesInvalidSelections() {
        check(runCatching { scope(secondary, a) }.isFailure)
        check(runCatching { scope(secondary.copy(legacy = true)) }.isFailure)
        check(runCatching { scope(secondary, owner = null) }.isFailure)
        check(runCatching { scope(secondary, subject = "../user") }.isFailure)
    }

    @Test fun deniesMismatchedSubjectAndAccount() {
        val s = scope(secondary)
        s.requireSubject("user_B")
        s.requireAccount(b)
        check(runCatching { s.requireSubject("user_A") }.isFailure)
        check(runCatching { s.requireAccount(a) }.isFailure)
    }
}
