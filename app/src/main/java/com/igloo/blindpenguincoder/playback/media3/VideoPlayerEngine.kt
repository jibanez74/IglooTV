package com.igloo.blindpenguincoder.playback.media3

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.playback.model.RoomPlayback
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

    /** The [RoomPlayback.settingsVersion] that the last source was started with, whatever started it. */
    val sourceSettingsVersion: Long

    @Composable
    fun VideoSurface(modifier: Modifier = Modifier)

    /**
     * Called exactly once per engine. [rewindOnResume] only for a backend resume point: an engine
     * rebuilt at its own playhead must not rewind, or repeated background trips walk the movie
     * back. [room] is what a watch room plays now.
     */
    fun startPlayback(
        startPositionSec: Double?,
        initialPlayWhenReady: Boolean,
        rewindOnResume: Boolean,
        room: RoomPlayback? = null,
    )

    fun play()
    fun pause()

    /**
     * [awaitsRoom]: the viewer's own seek in a watch room. Outside the loaded stream it holds the
     * target until [followRoom] brings the room's answer.
     */
    fun seekTo(seconds: Double, awaitsRoom: Boolean = false)

    /**
     * The watch room plays [room] now. Another mode or stream starts at [positionSec], [paused] or
     * not, with the subtitles of [room]; other subtitles alone leave the picture as it is.
     */
    fun followRoom(room: RoomPlayback, positionSec: Double, paused: Boolean)

    fun selectAudioTrack(optionId: String)

    /** Null = "None". */
    fun selectSubtitleTrack(optionId: String?)

    /** A [PlaybackMode] name. */
    fun selectPlaybackMode(optionId: String)

    fun onHostPaused()

    /** Playback stays paused for the user to resume. */
    fun onHostResumed()

    /** Idempotent; the engine is unusable afterwards. */
    fun release()
}
