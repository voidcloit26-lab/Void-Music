package com.mochyy.mochymusic.guardian

/** Retry only the unauthenticated readiness GET; never an owner mutation. */
internal object GuardianReadinessPolicy {
    fun retryDelayMillis(status: Int, attempt: Int): Long? {
        if (status !in setOf(502, 503, 504)) return null
        return when (attempt) {
            0 -> 1500L
            1 -> 3000L
            else -> null
        }
    }

    fun readTimeoutMillis(attempt: Int): Int = if (attempt == 0) 75000 else 10000
}
