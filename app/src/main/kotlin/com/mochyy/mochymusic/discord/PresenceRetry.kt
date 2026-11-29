package com.mochyy.mochymusic.discord

/** Main-thread request state; native callback status is meaningful only for a pending send. */
internal class PresenceRetry {
    enum class Phase { Idle, Pending, Accepted, Retry }
    var phase = Phase.Idle
        private set
    private var started = 0L
    private var next = 0L
    private var backoff = 5_000L
    private var refresh = false
    private var consecutiveFailures = 0
    private var lastRecreateAt: Long? = null

    fun requestRefresh() { refresh = true }

    /** Recreate a possibly stale native client only after repeated failed sends.
     * A separate cooldown prevents activity/connection events from thrashing it. */
    fun shouldRecreate(now: Long): Boolean = phase == Phase.Retry &&
        consecutiveFailures >= 2 && (lastRecreateAt?.let { now - it >= 60_000L } ?: true)

    fun recreated(now: Long) {
        check(phase == Phase.Retry)
        lastRecreateAt = now
        consecutiveFailures = 0
        refresh = true
    }

    fun observe(now: Long, status: Int) {
        if (phase != Phase.Pending) return
        when {
            status == 2 -> { phase = Phase.Accepted; backoff = 5_000L; consecutiveFailures = 0 }
            status == 3 || now - started >= 15_000L -> failed(now)
        }
    }

    fun due(now: Long, changed: Boolean): Boolean =
        phase != Phase.Pending && now >= next &&
            (phase == Phase.Idle || phase == Phase.Retry || changed || refresh ||
                (phase == Phase.Accepted && now - started >= 60_000L))

    fun begin(now: Long, intervalSeconds: Int) {
        check(phase != Phase.Pending)
        started = now
        next = now + maxOf(5_000L, intervalSeconds.coerceIn(1, 10) * 1_000L)
        refresh = false
        phase = Phase.Pending
    }

    fun failed(now: Long) {
        phase = Phase.Retry
        consecutiveFailures = (consecutiveFailures + 1).coerceAtMost(2)
        next = maxOf(next, now + backoff)
        backoff = (backoff * 2).coerceAtMost(60_000L)
    }

    fun reset() {
        phase = Phase.Idle
        started = 0L; next = 0L; backoff = 5_000L; refresh = false
        consecutiveFailures = 0
    }
}
