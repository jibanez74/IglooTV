package com.igloo.blindpenguincoder.playback.model

enum class MusicPlayerPhase { Loading, Playing, Paused, Buffering, Ended, Error }

/**
 * Error is sticky and duration never shrinks within a track; [onTrackChanged] is the one reset.
 * [playWhenReady] starts true: the launching press is itself the play intent.
 */
data class MusicPlayerState(
    val phase: MusicPlayerPhase = MusicPlayerPhase.Loading,
    val playWhenReady: Boolean = true,
    val currentTrackIndex: Int = 0,
    val currentTimeSec: Double = 0.0,
    val durationSec: Double = 0.0,
    val errorMessage: String? = null,
) {
    /** Paused, not Playing: [onIsPlayingChanged] fires in the same batch when playback starts. */
    fun onReady(durationSec: Double): MusicPlayerState = when (phase) {
        MusicPlayerPhase.Error, MusicPlayerPhase.Ended -> this
        MusicPlayerPhase.Loading, MusicPlayerPhase.Buffering -> copy(
            phase = MusicPlayerPhase.Paused,
            durationSec = keptDuration(durationSec),
        )
        else -> copy(durationSec = keptDuration(durationSec))
    }

    fun onBuffering(): MusicPlayerState = when (phase) {
        MusicPlayerPhase.Error, MusicPlayerPhase.Ended -> this
        else -> copy(phase = MusicPlayerPhase.Buffering)
    }

    /** ExoPlayer reports isPlaying=false for pause, buffering, and ended alike. */
    fun onIsPlayingChanged(playing: Boolean): MusicPlayerState = when {
        phase == MusicPlayerPhase.Error || phase == MusicPlayerPhase.Ended -> this
        playing -> copy(phase = MusicPlayerPhase.Playing)
        phase == MusicPlayerPhase.Playing -> copy(phase = MusicPlayerPhase.Paused)
        else -> this
    }

    fun onPlayWhenReadyChanged(playWhenReady: Boolean): MusicPlayerState = when (phase) {
        MusicPlayerPhase.Error, MusicPlayerPhase.Ended -> this
        else -> copy(playWhenReady = playWhenReady)
    }

    /**
     * Setting the playlist is itself an item transition, so the current index arrives before a
     * frame
     * plays; resetting on it would discard the restored playhead a Retry or background return uses.
     */
    fun onTrackChanged(index: Int, durationSec: Double): MusicPlayerState = when {
        phase == MusicPlayerPhase.Error || phase == MusicPlayerPhase.Ended -> this
        index.coerceAtLeast(0) == currentTrackIndex -> copy(durationSec = keptDuration(durationSec))
        else -> copy(
            currentTrackIndex = index.coerceAtLeast(0),
            currentTimeSec = 0.0,
            durationSec = durationSec.coerceAtLeast(0.0),
        )
    }

    /** The engine only reports Ended past the last queue item. */
    fun onEnded(): MusicPlayerState = when (phase) {
        MusicPlayerPhase.Error -> this
        else -> copy(
            phase = MusicPlayerPhase.Ended,
            playWhenReady = false,
            currentTimeSec = endedPositionSec(currentTimeSec, durationSec),
        )
    }

    fun onError(message: String): MusicPlayerState = when (phase) {
        MusicPlayerPhase.Error -> this
        else -> copy(phase = MusicPlayerPhase.Error, errorMessage = message)
    }

    fun onTime(currentSec: Double, durationSec: Double): MusicPlayerState = when (phase) {
        MusicPlayerPhase.Error, MusicPlayerPhase.Ended -> this
        else -> copy(
            currentTimeSec = currentSec.coerceAtLeast(0.0),
            durationSec = keptDuration(durationSec),
        )
    }

    fun seekTarget(deltaSec: Double): Double = clampToPlayable(currentTimeSec + deltaSec)

    fun onSeekApplied(targetSec: Double): MusicPlayerState = when (phase) {
        MusicPlayerPhase.Error, MusicPlayerPhase.Ended -> this
        else -> copy(currentTimeSec = clampToPlayable(targetSec))
    }

    private fun clampToPlayable(seconds: Double): Double =
        clampSecondsToDuration(seconds, durationSec)

    private fun keptDuration(incoming: Double): Double =
        nonShrinkingDuration(incoming, durationSec)
}

/** The title rides along so an auto-advance (same phase, new track) still announces. */
internal fun musicPlayerAnnouncement(
    phase: MusicPlayerPhase,
    trackTitle: String,
): String? = when (phase) {
    MusicPlayerPhase.Playing -> "Playing: $trackTitle"
    MusicPlayerPhase.Paused -> "Paused: $trackTitle"
    MusicPlayerPhase.Loading -> "Loading"
    MusicPlayerPhase.Buffering -> "Buffering"
    else -> null
}

sealed interface MusicPlayerEvent {
    data class Ready(val durationSec: Double) : MusicPlayerEvent
    data object Buffering : MusicPlayerEvent
    data class IsPlayingChanged(val playing: Boolean) : MusicPlayerEvent
    data class PlayWhenReadyChanged(val playWhenReady: Boolean) : MusicPlayerEvent
    data class TrackChanged(val index: Int, val durationSec: Double) : MusicPlayerEvent
    data object Ended : MusicPlayerEvent

    data class Error(val message: String, val unauthorized: Boolean = false) : MusicPlayerEvent
    data class Time(val currentSec: Double, val durationSec: Double) : MusicPlayerEvent
}

fun MusicPlayerState.onEvent(event: MusicPlayerEvent): MusicPlayerState = when (event) {
    is MusicPlayerEvent.Ready -> onReady(event.durationSec)
    is MusicPlayerEvent.Buffering -> onBuffering()
    is MusicPlayerEvent.IsPlayingChanged -> onIsPlayingChanged(event.playing)
    is MusicPlayerEvent.PlayWhenReadyChanged -> onPlayWhenReadyChanged(event.playWhenReady)
    is MusicPlayerEvent.TrackChanged -> onTrackChanged(event.index, event.durationSec)
    is MusicPlayerEvent.Ended -> onEnded()
    is MusicPlayerEvent.Error -> onError(event.message)
    is MusicPlayerEvent.Time -> onTime(event.currentSec, event.durationSec)
}
