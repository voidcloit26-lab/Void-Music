package com.mochyy.mochymusic.guardian

/** Identity-bound work ticket. Refreshing the same binding keeps its ticket;
 * revocation or any different binding invalidates all previously queued work. */
internal class AuthorizedWorkEpoch<T : Any> {
    private var identity: T? = null
    private var ticket: Any? = null

    @Synchronized
    fun publish(value: T) {
        if (identity != value || ticket == null) {
            identity = value
            ticket = Any()
        }
    }

    @Synchronized
    fun revoke() {
        identity = null
        ticket = null
    }

    @Synchronized
    fun current(): Any? = ticket
}
