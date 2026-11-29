package com.mochyy.mochymusic.playback

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackUiStatePolicyTest {
    @Test fun idleAndEndedAreNotPlayingEvenWhenRequested() {
        assertFalse(PlaybackUiStatePolicy.active(Player.STATE_IDLE, true))
        assertFalse(PlaybackUiStatePolicy.active(Player.STATE_ENDED, true))
    }

    @Test fun activeRequestIsVisibleWhileBufferingOrReady() {
        assertTrue(PlaybackUiStatePolicy.active(Player.STATE_BUFFERING, true))
        assertTrue(PlaybackUiStatePolicy.active(Player.STATE_READY, true))
    }

    @Test fun pausedOrUnknownStatesAreNeverActive() {
        for (state in listOf(Player.STATE_IDLE, Player.STATE_BUFFERING, Player.STATE_READY, Player.STATE_ENDED))
            assertFalse(PlaybackUiStatePolicy.active(state, false))
        assertFalse(PlaybackUiStatePolicy.active(-1, true))
    }
}
