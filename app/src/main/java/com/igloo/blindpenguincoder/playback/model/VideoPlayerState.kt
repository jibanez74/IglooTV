package com.igloo.blindpenguincoder.playback.model

import com.igloo.blindpenguincoder.data.model.PlaybackMode

enum class VideoPlayerPhase { AwaitingResume, Loading, Playing, Paused, Buffering, Ended, Error }

/** [id] is engine-opaque ("group:track" for ExoPlayer). */
data class TrackOption(
    val id: String,
    val label: String,
    val selected: Boolean,
)

/**
 * An Error is sticky (the first failure wins) and a known [durationSec] never shrinks back to zero:
 * a seek bar collapsing mid-play reads as a crash.
 */
data class VideoPlayerState(
    val phase: VideoPlayerPhase = VideoPlayerPhase.Loading,
    val playWhenReady: Boolean = false,
    val currentTimeSec: Double = 0.0,
    val durationSec: Double = 0.0,
    val errorMessage: String? = null,
    val audioOptions: List<TrackOption> = emptyList(),
    val subtitleOptions: List<TrackOption> = emptyList(),
    val qualityOptions: List<TrackOption> = emptyList(),
    val statusMessage: String? = null,
    /** A refusal is not a playback failure: the current source keeps playing untouched. */
    val modeRefusalMessage: String? = null,
) {
    /** A seek before the first tick (HLS can take seconds) adds to [startSec], not to zero. */
    fun onResumeChosen(startSec: Double): VideoPlayerState = when (phase) {
        VideoPlayerPhase.AwaitingResume -> copy(
            phase = VideoPlayerPhase.Loading,
            playWhenReady = true,
            currentTimeSec = clampToPlayable(startSec),
        )
        else -> this
    }

    /** Paused, not Playing: [onIsPlayingChanged] fires in the same batch when playback starts. */
    fun onReady(durationSec: Double): VideoPlayerState = when (phase) {
        VideoPlayerPhase.Error, VideoPlayerPhase.Ended -> this
        VideoPlayerPhase.Loading, VideoPlayerPhase.Buffering -> copy(
            phase = VideoPlayerPhase.Paused,
            durationSec = keptDuration(durationSec),
            statusMessage = null,
        )
        else -> copy(durationSec = keptDuration(durationSec), statusMessage = null)
    }

    fun onBuffering(): VideoPlayerState = when (phase) {
        VideoPlayerPhase.Error, VideoPlayerPhase.Ended, VideoPlayerPhase.AwaitingResume -> this
        else -> copy(phase = VideoPlayerPhase.Buffering)
    }

    /** ExoPlayer reports isPlaying=false for pause, buffering, and ended alike. */
    fun onIsPlayingChanged(playing: Boolean): VideoPlayerState = when {
        phase == VideoPlayerPhase.Error || phase == VideoPlayerPhase.Ended -> this
        playing -> copy(phase = VideoPlayerPhase.Playing)
        phase == VideoPlayerPhase.Playing -> copy(phase = VideoPlayerPhase.Paused)
        else -> this
    }

    fun onPlayWhenReadyChanged(playWhenReady: Boolean): VideoPlayerState = when (phase) {
        VideoPlayerPhase.Error, VideoPlayerPhase.Ended -> this
        else -> copy(playWhenReady = playWhenReady)
    }

    fun onEnded(): VideoPlayerState = when (phase) {
        VideoPlayerPhase.Error -> this
        else -> copy(
            phase = VideoPlayerPhase.Ended,
            playWhenReady = false,
            currentTimeSec = endedPositionSec(currentTimeSec, durationSec),
        )
    }

    fun onError(message: String): VideoPlayerState = when (phase) {
        VideoPlayerPhase.Error -> this
        else -> copy(phase = VideoPlayerPhase.Error, errorMessage = message)
    }

    fun onTime(currentSec: Double, durationSec: Double): VideoPlayerState = when (phase) {
        VideoPlayerPhase.Error, VideoPlayerPhase.Ended -> this
        else -> copy(
            currentTimeSec = currentSec.coerceAtLeast(0.0),
            durationSec = keptDuration(durationSec),
        )
    }

    fun onTracksChanged(
        audio: List<TrackOption>,
        subtitles: List<TrackOption>,
    ): VideoPlayerState = copy(audioOptions = audio, subtitleOptions = subtitles)

    /** An accepted switch re-emits the ladder, which is also what clears a stale refusal. */
    fun onQualityOptionsChanged(options: List<TrackOption>): VideoPlayerState =
        copy(qualityOptions = options, modeRefusalMessage = null)

    fun onModeRefused(message: String): VideoPlayerState = copy(modeRefusalMessage = message)

    fun onModeRefusalDismissed(): VideoPlayerState = when (modeRefusalMessage) {
        null -> this
        else -> copy(modeRefusalMessage = null)
    }

    fun onStatusMessage(message: String?): VideoPlayerState = when (phase) {
        VideoPlayerPhase.Error, VideoPlayerPhase.Ended -> this
        else -> copy(statusMessage = message)
    }

    fun seekTarget(deltaSec: Double): Double = clampToPlayable(currentTimeSec + deltaSec)

    fun onSeekApplied(targetSec: Double): VideoPlayerState = when (phase) {
        VideoPlayerPhase.Error, VideoPlayerPhase.Ended -> this
        else -> copy(currentTimeSec = clampToPlayable(targetSec))
    }

    private fun clampToPlayable(seconds: Double): Double =
        clampSecondsToDuration(seconds, durationSec)

    private fun keptDuration(incoming: Double): Double =
        nonShrinkingDuration(incoming, durationSec)
}

internal fun videoPlayerAnnouncement(
    phase: VideoPlayerPhase,
    statusMessage: String?,
    title: String,
    mediaNoun: String,
): String? = when (phase) {
    VideoPlayerPhase.Playing -> "Playing: $title"
    VideoPlayerPhase.Paused -> "Paused: $title"
    VideoPlayerPhase.Loading -> statusMessage ?: "Loading $mediaNoun"
    VideoPlayerPhase.Buffering -> statusMessage ?: "Buffering"
    else -> null
}

/** [SessionTransport] and [SessionSeekBy] are commands for the screen, not player state. */
sealed interface VideoPlayerEvent {
    data class Ready(val durationSec: Double) : VideoPlayerEvent
    data object Buffering : VideoPlayerEvent
    data class IsPlayingChanged(val playing: Boolean) : VideoPlayerEvent
    data class PlayWhenReadyChanged(val playWhenReady: Boolean) : VideoPlayerEvent
    data object Ended : VideoPlayerEvent

    data class Error(val message: String, val unauthorized: Boolean = false) : VideoPlayerEvent
    data class Time(val currentSec: Double, val durationSec: Double) : VideoPlayerEvent
    data class TracksChanged(
        val audio: List<TrackOption>,
        val subtitles: List<TrackOption>,
    ) : VideoPlayerEvent
    /** [requestedMode] is the pending one during HLS preflight, so reconstruction preserves it. */
    data class QualityOptionsChanged(
        val options: List<TrackOption>,
        val requestedMode: PlaybackMode,
    ) : VideoPlayerEvent

    data class ModeRefused(val message: String) : VideoPlayerEvent

    data class StatusMessage(val message: String?) : VideoPlayerEvent

    /**
     * System media controls and Assistant run through the screen, so every transport passes one
     * place.
     */
    data class SessionTransport(val command: TransportCommand) : VideoPlayerEvent

    /** The step alone: the screen adds it to its own seek bar, so quick presses add up. */
    data class SessionSeekBy(val deltaSec: Double) : VideoPlayerEvent
}

sealed interface TransportCommand {
    data object Play : TransportCommand
    data object Pause : TransportCommand

    /** Absolute timeline, as the seek bar shows. */
    data class SeekTo(val seconds: Double) : TransportCommand
}

fun VideoPlayerState.onEvent(event: VideoPlayerEvent): VideoPlayerState = when (event) {
    is VideoPlayerEvent.Ready -> onReady(event.durationSec)
    is VideoPlayerEvent.Buffering -> onBuffering()
    is VideoPlayerEvent.IsPlayingChanged -> onIsPlayingChanged(event.playing)
    is VideoPlayerEvent.PlayWhenReadyChanged -> onPlayWhenReadyChanged(event.playWhenReady)
    is VideoPlayerEvent.Ended -> onEnded()
    is VideoPlayerEvent.Error -> onError(event.message)
    is VideoPlayerEvent.Time -> onTime(event.currentSec, event.durationSec)
    is VideoPlayerEvent.TracksChanged -> onTracksChanged(event.audio, event.subtitles)
    is VideoPlayerEvent.QualityOptionsChanged -> onQualityOptionsChanged(event.options)
    is VideoPlayerEvent.ModeRefused -> onModeRefused(event.message)
    is VideoPlayerEvent.StatusMessage -> onStatusMessage(event.message)
    is VideoPlayerEvent.SessionTransport, is VideoPlayerEvent.SessionSeekBy -> this
}
