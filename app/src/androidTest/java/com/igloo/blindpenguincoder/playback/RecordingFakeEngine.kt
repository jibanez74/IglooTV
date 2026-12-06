package com.igloo.blindpenguincoder.playback

import com.igloo.blindpenguincoder.playback.media3.ENGINE_EVENT_REPLAY
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * What every test-side player engine shares: the replayed event stream a test emits into, the
 * command log the chrome writes, and the release bookkeeping. Subclasses decide which commands
 * a released or backgrounded engine still records.
 */
abstract class RecordingFakeEngine<E : Any> {

    private val _events = MutableSharedFlow<E>(replay = ENGINE_EVENT_REPLAY)
    val events: SharedFlow<E> = _events

    val commands = mutableListOf<String>()

    /**
     * The transport traffic alone. Lifecycle notifications are excluded because registering a
     * lifecycle observer replays the current state — every screen mount logs a "hostResumed"
     * that transport assertions have no business being coupled to.
     */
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
