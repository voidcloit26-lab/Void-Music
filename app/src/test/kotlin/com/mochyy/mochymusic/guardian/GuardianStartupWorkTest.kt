package com.mochyy.mochymusic.guardian

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test

class GuardianStartupWorkTest {
    @Test fun waitsForOwnerAndRechecksAfterIntro() = runBlocking {
        withTimeout(10000) {
            val changes = MutableStateFlow(0L)
            var owner: String? = null
            var intros = 0
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                GuardianStartupWork.awaitOwner(changes, { owner }) { intros++ }
            }
            check(!pending.isCompleted && intros == 0)
            owner = "a"; changes.value++
            check(pending.await() == "a" && intros == 1)
            check(GuardianStartupWork.awaitOwner(changes, { owner }) {} == "a")
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            var attempts = 0
            val switched = async(start = CoroutineStart.UNDISPATCHED) {
                GuardianStartupWork.awaitOwner(changes, { owner }) {
                    if (++attempts == 1) { entered.complete(Unit); release.await() }
                }
            }
            entered.await(); owner = null; changes.value++; release.complete(Unit)
            yield()
            check(!switched.isCompleted)
            owner = "b"; changes.value++
            check(switched.await() == "b" && attempts == 2)
            owner = null; changes.value++
            val canceled = async(start = CoroutineStart.UNDISPATCHED) {
                GuardianStartupWork.awaitOwner(changes, { owner }) {}
            }
            canceled.cancelAndJoin()
            check(canceled.isCancelled)
        }
    }
}
