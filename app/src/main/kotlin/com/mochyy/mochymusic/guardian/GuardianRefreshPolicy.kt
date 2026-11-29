package com.mochyy.mochymusic.guardian

/** A failed token exchange is not by itself a membership revocation.
 * Never extend an existing lease after failure; local expiry, session identity,
 * device signature and ownership checks remain mandatory. */
internal object GuardianRefreshPolicy {
    fun retryOnce(status: Int): Boolean = status == 401 || status == 403

    // Only apply after the bounded lease retry. A required update is immediate.
    fun invalidateLease(status: Int): Boolean = status == 403 || status == 426
}
