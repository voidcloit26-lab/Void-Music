package com.mochyy.mochymusic.guardian

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test

class GuardianWorkFenceTest {
    @Test fun sessionRevocationInvalidatesQueuedWork() {
        val epoch = AuthorizedWorkEpoch<String>()
        val locked = GuardianWorkFence.capture(true, epoch::current)
        check(!locked.isCurrent())
        check(GuardianWorkFence.capture(false) { error("unexpected") }.isCurrent())
        epoch.publish("owner/session")
        val fence = GuardianWorkFence.capture(true, epoch::current)
        check(fence.isCurrent())
        epoch.publish("owner/session")
        check(fence.isCurrent())
        epoch.revoke()
        check(!fence.isCurrent())
        epoch.publish("owner/session")
        check(!fence.isCurrent() && !locked.isCurrent())
        val next = GuardianWorkFence.capture(true, epoch::current)
        epoch.publish("owner/session2")
        check(!next.isCurrent())
    }

    @Test fun startupRechecksTicketEvenForSameAccount() = runBlocking {
        withTimeout(10000) {
            val epoch = AuthorizedWorkEpoch<String>()
            val changes = MutableStateFlow(0L)
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            var attempts = 0
            val waiting = async(start = CoroutineStart.UNDISPATCHED) {
                GuardianStartupWork.awaitTicket(changes, epoch::current) {
                    if (++attempts == 1) { entered.complete(Unit); release.await() }
                }
            }
            check(!waiting.isCompleted && attempts == 0)
            epoch.publish("owner/session"); changes.value++
            entered.await()
            val previous = epoch.current()
            epoch.revoke()
            epoch.publish("owner/session"); changes.value++
            release.complete(Unit)
            check(waiting.await() === epoch.current() && epoch.current() !== previous && attempts == 2)
            epoch.revoke(); changes.value++
            val canceled = async(start = CoroutineStart.UNDISPATCHED) {
                GuardianStartupWork.awaitTicket(changes, epoch::current) {}
            }
            canceled.cancelAndJoin()
            check(canceled.isCancelled)
        }
    }
}
