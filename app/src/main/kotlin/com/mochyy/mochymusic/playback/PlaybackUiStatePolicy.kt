package com.mochyy.mochymusic.playback

import androidx.media3.common.Player

/** A requested play is only active once the engine is buffering or ready. */
internal object PlaybackUiStatePolicy {
    fun active(state: Int, playRequested: Boolean): Boolean =
        playRequested && (state == Player.STATE_BUFFERING || state == Player.STATE_READY)
}
