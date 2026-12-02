package com.mochyy.mochymusic.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/** A versioned wakeup cannot lose an event between reading the player and waiting. */
internal class ProgressWakeup {
    private val revision = MutableStateFlow(0L)
    fun snapshot(): Long = revision.value
    @Synchronized fun signal() { revision.value = revision.value + 1L }
    suspend fun awaitChange(observed: Long, visible: StateFlow<Boolean>) {
        combine(revision, visible) { current, showing -> current != observed || !showing }.first { it }
    }
}
