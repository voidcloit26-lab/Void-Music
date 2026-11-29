package com.mochyy.mochymusic.guardian

/**
 * Short-lived in-process memo of a fully verified lease. Never extends signed
 * validity, and never substitutes for the first disk/signature verification.
 * All fields originate from a successful signed proof and encrypted cache read.
 */
internal data class VerifiedLeaseWindow(
    val epoch: Long,
    val requestElapsedMs: Long,
    val boot: Int,
    val expiresAt: Long,
    val verifiedElapsedMs: Long
) {
    fun usable(elapsedMs: Long, currentBoot: Int): Boolean = runCatching {
        require(verifiedElapsedMs >= requestElapsedMs)
        require(elapsedMs >= verifiedElapsedMs && elapsedMs - verifiedElapsedMs < 5_000L)
        require(expiresAt > epoch && expiresAt - epoch <= 86_400L)
        LeaseClock.now(epoch, requestElapsedMs, boot, elapsedMs, currentBoot) < expiresAt
    }.getOrDefault(false)
}
