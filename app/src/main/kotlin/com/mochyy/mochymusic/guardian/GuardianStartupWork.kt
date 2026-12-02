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
    suspend fun awaitOwner(changes: Flow<Long>, owner: () -> String?, awaitIntro: suspend () -> Unit): String {
        while (true) {
            val selected = changes.map { owner() }.filterNotNull().first()
            awaitIntro()
            if (owner() == selected) return selected
        }
    }
}
