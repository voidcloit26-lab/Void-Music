package com.mochyy.mochymusic.guardian

/** Conservative monotonic time for a short-lived authenticated release check. */
internal object ReleaseCheckClock {
    private const val MaxEpoch = 253402300799L
    private const val MaxAgeMs = 120_000L

    fun trustedNow(serverEpoch: Long, requestStartMs: Long, elapsedMs: Long): Long {
        require(serverEpoch in 1..MaxEpoch && requestStartMs >= 0L && elapsedMs >= requestStartMs)
        val age = elapsedMs - requestStartMs
        require(age <= MaxAgeMs) { "Release policy check expired; refresh first" }
        val now = serverEpoch + (age + 999L) / 1000L
        require(now in 1..MaxEpoch)
        return now
    }

    fun requireUnexpired(expiresAt: Long, now: Long) {
        require(now in 1..MaxEpoch && expiresAt in 1..MaxEpoch && now < expiresAt) {
            "Release policy expired; refresh first"
        }
    }
}
