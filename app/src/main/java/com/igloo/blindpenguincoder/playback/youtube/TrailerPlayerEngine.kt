package com.igloo.blindpenguincoder.playback.youtube

import android.view.View
import kotlinx.coroutines.flow.SharedFlow

sealed interface TrailerPlayerEvent {
    data class Ready(val durationSec: Double) : TrailerPlayerEvent
    data class StateChange(val code: Int) : TrailerPlayerEvent
    data class Error(val code: Int) : TrailerPlayerEvent
    data class Time(val currentSec: Double, val durationSec: Double) : TrailerPlayerEvent
}

fun TrailerPlayerState.onEvent(event: TrailerPlayerEvent): TrailerPlayerState = when (event) {
    is TrailerPlayerEvent.Ready -> onReady(event.durationSec)
    is TrailerPlayerEvent.StateChange -> onYtStateChange(event.code)
    is TrailerPlayerEvent.Error -> onError(event.code)
    is TrailerPlayerEvent.Time -> onTime(event.currentSec, event.durationSec)
}

/** Cut exactly at the JS bridge so everything above runs against fakes. Main-thread only. */
interface TrailerPlayerEngine {
    val events: SharedFlow<TrailerPlayerEvent>

    /** Null when the engine draws nothing (fakes). */
    fun surface(): View?

    fun play()
    fun pause()

    fun seekTo(seconds: Double)

    /** A TV in standby must be silent. */
    fun onHostPaused()

    /** Playback stays paused for the user to resume. */
    fun onHostResumed()

    fun release()
}
