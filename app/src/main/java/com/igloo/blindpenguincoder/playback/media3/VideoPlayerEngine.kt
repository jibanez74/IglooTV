package com.igloo.blindpenguincoder.playback.media3

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.igloo.blindpenguincoder.playback.model.VideoPlayerEvent
import kotlinx.coroutines.flow.SharedFlow

/**
 * Cut exactly at ExoPlayer so the reducer, chrome, focus, and Back run against fakes. Main-thread
 * only;
 * positions cross in absolute movie seconds in every mode (the engine owns the HLS offset).
 */
interface VideoPlayerEngine {
    val events: SharedFlow<VideoPlayerEvent>

    /** Null keeps the container's default audio. */
    val currentAudioTypeIndex: Int?

    /**
     * Null = off. May name a stream the current HLS source can't serve: nothing renders, choice
     * kept.
     */
    val currentSubtitleTypeIndex: Int?

    @Composable
    fun VideoSurface(modifier: Modifier = Modifier)

    /**
     * Called exactly once per engine. [rewindOnResume] only for a backend resume point: an engine
     * rebuilt at its own playhead must not rewind, or repeated background trips walk the movie
     * back.
     */
    fun startPlayback(
        startPositionSec: Double?,
        initialPlayWhenReady: Boolean,
        rewindOnResume: Boolean,
    )

    fun play()
    fun pause()

    fun seekTo(seconds: Double)

    fun selectAudioTrack(optionId: String)

    /** Null = "None". */
    fun selectSubtitleTrack(optionId: String?)

    /** The room's choice, null = off, changed without a pause in the picture. */
    fun selectRoomSubtitle(typeIndex: Int?)

    /** A [com.igloo.blindpenguincoder.data.model.PlaybackMode] name. */
    fun selectPlaybackMode(optionId: String)

    fun onHostPaused()

    /** Playback stays paused for the user to resume. */
    fun onHostResumed()

    /** Idempotent; the engine is unusable afterwards. */
    fun release()
}
