package com.mochyy.mochymusic.playback

/** Pure playback recovery decision, independent of connectivity callbacks. */
internal object NetworkRecoveryPolicy {
    fun sameRequestedTrack(expected: String?, current: String?, authorized: Boolean, requested: Boolean): Boolean =
        expected != null && expected == current && authorized && requested

    fun waitForNetwork(onPhone: Boolean, networkError: Boolean, connected: Boolean): Boolean =
        !onPhone && (networkError || !connected)
}
