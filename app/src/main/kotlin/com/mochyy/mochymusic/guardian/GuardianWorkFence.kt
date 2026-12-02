package com.mochyy.mochymusic.guardian

/** Capture before dispatch and recheck at a side-effect boundary. No credentials
 * are retained; a protected operation with no ticket always fails closed. */
internal class GuardianWorkFence private constructor(
    private val protected: Boolean,
    private val captured: Any?,
    private val current: () -> Any?,
) {
    fun isCurrent(): Boolean = !protected || (captured != null && current() === captured)

    companion object {
        fun capture(protected: Boolean, current: () -> Any?): GuardianWorkFence =
            GuardianWorkFence(protected, if (protected) current() else null, current)
    }
}
