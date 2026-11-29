package com.mochyy.mochymusic.guardian

/** A refresh must retain the exact published binding, not merely an equal
 * account/session value. A newer successful authorization may use the same
 * identity but replace the binding object. Call under the runtime state lock. */
internal object GuardianRefreshFence {
    fun matches(expectedBinding: Any, expectedGeneration: Long,
                currentBinding: Any?, currentGeneration: Long): Boolean =
        expectedBinding === currentBinding && expectedGeneration == currentGeneration
}
