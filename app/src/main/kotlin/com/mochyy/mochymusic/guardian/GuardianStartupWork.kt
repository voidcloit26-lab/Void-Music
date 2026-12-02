package com.mochyy.mochymusic.guardian

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Wait for verified local-library ownership before optional startup I/O.
 * The caller must check ownership again before each operation or queued write.
 * This is not an account switch or a new authorization mechanism.
 */
internal object GuardianStartupWork {
    suspend fun awaitOwner(changes: Flow<Long>, owner: () -> String?, awaitIntro: suspend () -> Unit): String =
        awaitCurrent(changes, owner, awaitIntro) { a, b -> a == b }

    /** A returning account with a new session must not inherit old queued work. */
    suspend fun awaitTicket(changes: Flow<Long>, ticket: () -> Any?, awaitIntro: suspend () -> Unit): Any =
        awaitCurrent(changes, ticket, awaitIntro) { a, b -> a === b }

    private suspend fun <T : Any> awaitCurrent(changes: Flow<Long>, current: () -> T?,
                                               awaitIntro: suspend () -> Unit, same: (T, T?) -> Boolean): T {
        while (true) {
            val selected = changes.map { current() }.filterNotNull().first()
            awaitIntro()
            if (same(selected, current())) return selected
        }
    }
}
