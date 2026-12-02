package com.mochyy.mochymusic.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test

class ProgressWakeupTest {
    @Test fun signalBeforeWaitIsNotLost() = runBlocking {
        val wakeup = ProgressWakeup()
        val visible = MutableStateFlow(true)
        val observed = wakeup.snapshot()
        wakeup.signal()
        withTimeout(1000L) { wakeup.awaitChange(observed, visible) }
    }

    @Test fun hiddenUiDoesNotKeepPollerWaitingForPlayerEvent() = runBlocking {
        val wakeup = ProgressWakeup()
        val visible = MutableStateFlow(true)
        val observed = wakeup.snapshot()
        visible.value = false
        withTimeout(1000L) { wakeup.awaitChange(observed, visible) }
    }
}
