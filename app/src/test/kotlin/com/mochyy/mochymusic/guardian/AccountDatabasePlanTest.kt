package com.mochyy.mochymusic.guardian

import org.junit.Test

class AccountDatabasePlanTest {
    private val a = "a".repeat(32)
    private val b = "b".repeat(32)
    private val c = "c".repeat(32)

    @Test fun keepsCurrentConstructionParameters() {
        val hilt = AccountDatabasePlan.existing("tv.db", true, false)
        check(hilt.name == "mochy.db" && !hilt.allowDestructiveMigration && hilt.threads == 2 && hilt.cacheSizeKiB == 4000)
        val standalone = AccountDatabasePlan.existing("mochy.db", true, true)
        check(standalone.name == "mochy.db" && !standalone.allowDestructiveMigration && standalone.threads == 4 && standalone.cacheSizeKiB == 16000)
        val tv = AccountDatabasePlan.existing("tv.db", false, false)
        check(tv.name == "tv.db" && tv.allowDestructiveMigration)
        check(AccountDatabasePlan.existing("mochy.db", false, true).allowDestructiveMigration)
    }

    @Test fun verifiedAccountsUseDistinctNonDestructivePlans() {
        val legacy = AccountDatabasePlan.verified(AccountStorageNamespace.select(a, a), a, a)
        val bPlan = AccountDatabasePlan.verified(AccountStorageNamespace.select(b, a), b, a)
        val cPlan = AccountDatabasePlan.verified(AccountStorageNamespace.select(c, a), c, a)
        check(legacy.name == "mochy.db" && !legacy.allowDestructiveMigration)
        check(bPlan.name == "void_$b.db" && cPlan.name == "void_$c.db" && bPlan.name != cPlan.name)
        check(!bPlan.allowDestructiveMigration && !cPlan.allowDestructiveMigration)
    }

    @Test fun rejectsUnverifiedLayout() {
        val secondary = AccountStorageNamespace.select(b, a)
        check(runCatching { AccountDatabasePlan.verified(secondary, a, a) }.isFailure)
        check(runCatching { AccountDatabasePlan.verified(secondary.copy(legacy = true), b, a) }.isFailure)
        check(runCatching { AccountDatabasePlan.verified(secondary, b, null) }.isFailure)
        check(runCatching { AccountDatabasePlan.verified(secondary, b, "corrupt") }.isFailure)
    }
}
