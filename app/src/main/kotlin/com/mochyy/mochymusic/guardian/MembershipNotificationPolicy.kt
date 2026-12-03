package com.mochyy.mochymusic.guardian

/** Notification-only policy. No entitlement grants or device-clock decisions. */
internal object MembershipNotificationPolicy {
    /** A missing settings snapshot is not permission to start background network work. */
    fun networkAllowed(savedOffline: Boolean?, inMemoryOffline: Boolean): Boolean =
        savedOffline == false && !inMemoryOffline

    fun milestone(expiry: Long?, now: Long, status: String): Int {
        if (expiry == null || expiry !in 1..253402300799L || now !in 1..253402300799L) return 0
        if (status == "expired") return if (now >= expiry) 16 else 0
        if (status != "active" || now >= expiry) return 0
        return when (MembershipReminder.level(expiry, now, true)) {
            MembershipReminder.Level.MONTH -> 1
            MembershipReminder.Level.WEEK -> 2
            MembershipReminder.Level.THREE_DAYS -> 4
            MembershipReminder.Level.LAST_DAY -> 8
            else -> 0
        }
    }

    fun message(bit: Int): String? = when (bit) {
        1 -> "Your membership expires within 30 days. Contact Support to renew."
        2 -> "Your membership expires within 7 days. Contact Support to renew."
        4 -> "Your membership expires within 3 days. Contact Support to renew."
        8 -> "Your membership expires within 24 hours. Contact Support to renew."
        16 -> "Your membership has expired. Contact Support to reactivate."
        else -> null
    }

    /** Only the newest due milestone is delivered; never replay missed earlier alerts. */
    fun pending(previous: Int, bit: Int): Boolean =
        bit in setOf(1, 2, 4, 8, 16) && previous < bit
}
