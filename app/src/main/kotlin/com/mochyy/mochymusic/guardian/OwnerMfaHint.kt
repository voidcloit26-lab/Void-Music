package com.mochyy.mochymusic.guardian

/**
 * Advisory only. Never authenticates a user or permits an owner operation.
 * The backend alone validates the signed token and owner identity.
 */
internal enum class OwnerMfaHint {
    UNKNOWN, MISSING_SECOND_FACTOR, STALE_FACTORS, RECENT_FACTORS;

    companion object {
        private val readOnlyActions = setOf("summary", "member", "audit", "codes/list", "codes/history")

        fun forAction(action: String, first: Any?, second: Any?): OwnerMfaHint =
            fromAges(first, second, if (action in readOnlyActions) 30 else 5)

        fun fromAges(first: Any?, second: Any?, windowMinutes: Int = 5): OwnerMfaHint {
            require(windowMinutes == 5 || windowMinutes == 30)
            if (first !is Int || second !is Int || first < -1 || second < -1) return UNKNOWN
            if (second == -1) return MISSING_SECOND_FACTOR
            if (first !in 0 until windowMinutes || second !in 0 until windowMinutes) return STALE_FACTORS
            return RECENT_FACTORS
        }
    }
}
