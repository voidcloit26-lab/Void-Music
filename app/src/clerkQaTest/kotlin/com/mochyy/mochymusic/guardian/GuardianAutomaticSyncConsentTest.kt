package com.mochyy.mochymusic.guardian

import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Test

class GuardianAutomaticSyncConsentTest {
    @Test fun staleWorkCannotRecreateConsent() = runBlocking {
        withTimeout(15000) {
            val sync = GuardianAutomaticSync
            val account = "a".repeat(32)
            val baseline = CloudSyncPolicy.Baseline(account, 1L, "b".repeat(64))
            val preparations = AtomicInteger()
            val writes = AtomicInteger()
            val port = object : GuardianAutomaticSync.Port {
                override suspend fun prepareAutomatic(account: String): CloudSyncPolicy.Baseline {
                    preparations.incrementAndGet()
                    return baseline
                }
                override suspend fun automaticPass(account: String, baseline: CloudSyncPolicy.Baseline) = baseline
            }
            sync.disable()
            try {
                val old = sync.ticket()
                sync.disable()
                check(!sync.enable(account, port, { true }, onBaseline = { writes.incrementAndGet() }, expectedGeneration = old))
                check(preparations.get() == 0 && writes.get() == 0)
                check(!sync.enable(account, port, { true }, resume = baseline, onBaseline = { writes.incrementAndGet() }, expectedGeneration = old))
                check(writes.get() == 0)
                val entered = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                val blocked = object : GuardianAutomaticSync.Port {
                    override suspend fun prepareAutomatic(account: String): CloudSyncPolicy.Baseline {
                        entered.complete(Unit)
                        release.await()
                        return baseline
                    }
                    override suspend fun automaticPass(account: String, baseline: CloudSyncPolicy.Baseline) = baseline
                }
                val ticket = sync.ticket()
                val inFlight = async { sync.enable(account, blocked, { true }, onBaseline = { writes.incrementAndGet() }, expectedGeneration = ticket) }
                try {
                    withTimeout(5000) { entered.await() }
                    // Both explicit enable and automatic resume must refuse
                    // while the first preparation is still in progress.
                    check(!sync.enable(account, port, { true }, expectedGeneration = ticket))
                    check(!sync.enable(account, port, { true }, resume = baseline, expectedGeneration = ticket))
                    check(preparations.get() == 0 && writes.get() == 0)
                    sync.disable { writes.set(0) }
                    // Revoking consent must not release an in-flight reservation.
                    check(!sync.enable(account, port, { true }, expectedGeneration = sync.ticket()))
                    check(preparations.get() == 0 && writes.get() == 0)
                } finally { release.complete(Unit) }
                check(!withTimeout(5000) { inFlight.await() })
                check(writes.get() == 0 && sync.status.value == GuardianAutomaticSync.Status.DISABLED)
                check(sync.enable(account, port, { true }, onBaseline = { writes.incrementAndGet() }, expectedGeneration = sync.ticket()))
                check(writes.get() == 1 && preparations.get() == 1)
                check(!sync.enable(account, port, { true }, expectedGeneration = sync.ticket()))
                check(preparations.get() == 1)
                sync.disable { writes.set(0) }
                check(writes.get() == 0 && sync.status.value == GuardianAutomaticSync.Status.DISABLED)
            } finally { sync.disable() }
        }
    }
}
