package com.mochyy.mochymusic.guardian

/**
 * Advisory only. Never authenticates a user or permits an owner operation.
 * The backend alone validates the signed token and owner identity.
 */
internal enum class OwnerMfaHint {
    UNKNOWN, MISSING_SECOND_FACTOR, STALE_FACTORS, RECENT_FACTORS;

    companion object {
        fun fromAges(first: Any?, second: Any?): OwnerMfaHint {
            if (first !is Int || second !is Int || first < -1 || second < -1) return UNKNOWN
            if (second == -1) return MISSING_SECOND_FACTOR
            if (first !in 0..4 || second !in 0..4) return STALE_FACTORS
            return RECENT_FACTORS
        }
    }
}
