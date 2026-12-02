package com.mochyy.mochymusic.guardian

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Test

class AccountSettingsPlanTest {
    private val a = "a".repeat(32)
    private val b = "b".repeat(32)
    private val c = "c".repeat(32)
    private val legacy = AccountStorageNamespace.select(a, a)
    private val secondary = AccountStorageNamespace.select(b, a)

    @Test fun preservesLegacySettingsAndVault() {
        val plan = AccountSettingsPlan.verified(legacy, a, a)
        check(plan.settingsName == "settings" && plan.vaultRelativeRoot == null)
        check(plan.wrappingAliasPrefix == "mochy_k_" && plan.allowLegacyCiphertext)
    }

    @Test fun secondaryPlansDoNotShareNames() {
        val p = AccountSettingsPlan.verified(secondary, b, a)
        val q = AccountSettingsPlan.verified(AccountStorageNamespace.select(c, a), c, a)
        check(p.settingsName == "void_${b}_settings" && p.vaultRelativeRoot == "void_accounts/$b")
        check(p.wrappingAliasPrefix == "void_vault_${b}_" && !p.allowLegacyCiphertext)
        check(p.settingsName != q.settingsName && p.vaultRelativeRoot != q.vaultRelativeRoot &&
            p.wrappingAliasPrefix != q.wrappingAliasPrefix)
    }

    @Test fun rejectsUnverifiedSelections() {
        check(runCatching { AccountSettingsPlan.verified(secondary.copy(legacy = true), b, a) }.isFailure)
        check(runCatching { AccountSettingsPlan.verified(secondary, a, a) }.isFailure)
        check(runCatching { AccountSettingsPlan.verified(secondary, b, null) }.isFailure)
    }

    @Test fun rejectsRebindingToDifferentStore() {
        val binding = ProcessStorageBinding<Any> { x, y -> x === y }
        val s = Any()
        check(binding.bind(s) === s && binding.bind(s) === s)
        check(runCatching { binding.bind(Any()) }.isFailure)
        check(binding.bind(s) === s)
    }

    @Test fun rejectsDifferentVaultRoot() {
        val binding = ProcessStorageBinding<File> { x, y -> x == y }
        val path = File("/data/legacy")
        check(binding.bind(path) === path)
        check(binding.bind(File("/data/legacy")) === path)
        check(runCatching { binding.bind(File("/data/secondary")) }.isFailure)
        check(binding.bind(path) === path)
    }

    @Test fun concurrentBindingChoosesOnlyOne() {
        val binding = ProcessStorageBinding<Any> { x, y -> x === y }
        val start = CountDownLatch(1)
        val successes = AtomicInteger()
        val threads = List(12) {
            thread {
                start.await()
                if (runCatching { binding.bind(Any()) }.isSuccess) successes.incrementAndGet()
            }
        }
        start.countDown()
        threads.forEach { it.join() }
        check(successes.get() == 1)
    }
}
