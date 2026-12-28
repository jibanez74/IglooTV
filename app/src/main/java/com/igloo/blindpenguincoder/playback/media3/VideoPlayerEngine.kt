package com.igloo.blindpenguincoder.playback.media3

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.model.WatchRoomStream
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
     * back. [roomStream] is what a watch room plays now, null when its server names none.
     */
    fun startPlayback(
        startPositionSec: Double?,
        initialPlayWhenReady: Boolean,
        rewindOnResume: Boolean,
        roomStream: WatchRoomStream? = null,
    )

    fun play()
    fun pause()

    /**
     * [awaitsRoom]: the viewer's own seek in a watch room. Outside the loaded stream it holds the
     * target until [followRoomStream] brings the room's answer.
     */
    fun seekTo(seconds: Double, awaitsRoom: Boolean = false)

    /**
     * The watch room answered or moved: it plays [stream] in [mode], and is at [positionSec]. A
     * direct room has no stream; an HLS room without one has not named it yet, or never will. True
     * when that starts another source.
     */
    fun followRoomStream(mode: PlaybackMode, stream: WatchRoomStream?, positionSec: Double): Boolean

    fun selectAudioTrack(optionId: String)

    /** Null = "None". */
    fun selectSubtitleTrack(optionId: String?)

    /**
     * The room's choice, null = off, changed without a pause in the picture. In HLS the track it
     * already shows is loaded again: new settings can mean another one by the same number.
     */
    fun selectRoomSubtitle(typeIndex: Int?, isBitmap: Boolean)

    /** A [PlaybackMode] name. */
    fun selectPlaybackMode(optionId: String)

    fun onHostPaused()

    /** Playback stays paused for the user to resume. */
    fun onHostResumed()

    /** Idempotent; the engine is unusable afterwards. */
    fun release()
}
