package com.igloo.blindpenguincoder.playback

import com.igloo.blindpenguincoder.playback.media3.ENGINE_EVENT_REPLAY
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

abstract class RecordingFakeEngine<E : Any> {

    private val _events = MutableSharedFlow<E>(replay = ENGINE_EVENT_REPLAY)
    val events: SharedFlow<E> = _events

    val commands = mutableListOf<String>()

    // Lifecycle notifications are excluded: registering an observer replays the current state,
    // so every mount logs a "hostResumed".
    val playbackCommands: List<String>
        get() = commands.filterNot { it == "hostPaused" || it == "hostResumed" }

    var released = false
        private set
    var releaseCount = 0
        private set
    protected var hostActive = true

    fun release() {
        if (released) return
        releaseCount++
        released = true
    }

    fun emit(event: E) {
        check(_events.tryEmit(event)) { "event buffer full" }
    }
}
