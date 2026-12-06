package com.igloo.blindpenguincoder.playback.media3

import com.igloo.blindpenguincoder.playback.model.MusicPlayTrack
import com.igloo.blindpenguincoder.playback.model.MusicPlayerEvent
import kotlinx.coroutines.flow.SharedFlow

/**
 * Main-thread only. The engine owns the queue as one playlist; positions are plain track seconds.
 */
interface MusicPlayerEngine {
    val events: SharedFlow<MusicPlayerEvent>

    /** Called once per engine. */
    fun startPlayback(
        startTrackIndex: Int,
        startPositionSec: Double,
        initialPlayWhenReady: Boolean,
    )

    /**
     * Never moves existing entries, so held indices stay valid. Ignored after a terminal failure.
     */
    fun appendTracks(tracks: List<MusicPlayTrack>)

    fun play()
    fun pause()

    fun seekTo(seconds: Double)

    fun skipToNext()

    fun skipToPrevious()

    fun onHostPaused()

    /** Playback stays paused for the user to resume. */
    fun onHostResumed()

    /** Idempotent; the engine is unusable afterwards. */
    fun release()
}
