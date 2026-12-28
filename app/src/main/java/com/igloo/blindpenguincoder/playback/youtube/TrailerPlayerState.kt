package com.igloo.blindpenguincoder.playback.youtube

import com.igloo.blindpenguincoder.playback.model.clampSecondsToDuration
import com.igloo.blindpenguincoder.playback.model.nonShrinkingDuration

enum class TrailerPhase { Loading, Playing, Paused, Buffering, Ended, Error }

/** Error is sticky and a known duration never shrinks: the IFrame API reports 0 while buffering. */
data class TrailerPlayerState(
    val phase: TrailerPhase = TrailerPhase.Loading,
    val ready: Boolean = false,
    val playWhenReady: Boolean = true,
    val currentTimeSec: Double = 0.0,
    val durationSec: Double = 0.0,
    val errorMessage: String? = null,
    /** The player itself is missing, not this video, so another one would fail the same way. */
    val playerUnavailable: Boolean = false,
) {
    /** Autoplay's PLAYING event moves the phase, not this. */
    fun onReady(durationSec: Double): TrailerPlayerState = when (phase) {
        TrailerPhase.Error -> this
        else -> copy(ready = true, durationSec = keptDuration(durationSec))
    }

    /**
     * YT.PlayerState: -1 unstarted, 5 cued, 1 plays, 2 pauses, 3 buffers, 0 ends; unknown codes are
     * ignored.
     */
    fun onYtStateChange(code: Int): TrailerPlayerState = when {
        phase == TrailerPhase.Error -> this
        else -> when (code) {
            // A player paused before its first frame stays unstarted: nothing is loading.
            -1, 5 -> copy(phase = if (playWhenReady) TrailerPhase.Loading else TrailerPhase.Paused)
            0 -> copy(phase = TrailerPhase.Ended, playWhenReady = false)
            1 -> copy(phase = TrailerPhase.Playing, playWhenReady = true)
            2 -> copy(phase = TrailerPhase.Paused, playWhenReady = false)
            3 -> copy(phase = TrailerPhase.Buffering)
            else -> this
        }
    }

    fun onPlayRequested(): TrailerPlayerState = when (phase) {
        TrailerPhase.Error, TrailerPhase.Ended -> this
        else -> copy(playWhenReady = true)
    }

    fun onPauseRequested(): TrailerPlayerState = when (phase) {
        TrailerPhase.Error, TrailerPhase.Ended -> this
        else -> copy(playWhenReady = false)
    }

    fun onError(code: Int): TrailerPlayerState = when (phase) {
        TrailerPhase.Error -> this
        else -> copy(
            phase = TrailerPhase.Error,
            errorMessage = errorMessage(code),
            playerUnavailable = code == API_LOAD_TIMEOUT || code == WEB_VIEW_UNAVAILABLE,
        )
    }

    fun onTime(currentSec: Double, durationSec: Double): TrailerPlayerState = when (phase) {
        TrailerPhase.Error -> this
        else -> copy(
            currentTimeSec = currentSec.coerceAtLeast(0.0),
            durationSec = keptDuration(durationSec),
        )
    }

    fun onWatchdogExpired(): TrailerPlayerState = when {
        ready || phase == TrailerPhase.Error -> this
        else -> copy(
            phase = TrailerPhase.Error,
            errorMessage = "The video player took too long to load.",
        )
    }

    /**
     * Clamped: a target past the end makes the embed report Ended, which auto-closes the player.
     */
    fun seekTarget(deltaSec: Double): Double = clampToPlayable(currentTimeSec + deltaSec)

    fun onSeekApplied(targetSec: Double): TrailerPlayerState = when (phase) {
        TrailerPhase.Error -> this
        else -> copy(currentTimeSec = clampToPlayable(targetSec))
    }

    private fun clampToPlayable(seconds: Double): Double =
        clampSecondsToDuration(seconds, durationSec)

    private fun keptDuration(incoming: Double): Double =
        nonShrinkingDuration(incoming, durationSec)

    private fun errorMessage(code: Int): String = when (code) {
        API_LOAD_TIMEOUT -> "The YouTube player took too long to load."
        2 -> "This video's YouTube id is invalid."
        5 -> "YouTube's player hit a playback error."
        100 -> "This video was not found on YouTube."
        // 152 is observed on-device when YouTube rejects the embedding context.
        101, 150, 152, 153 -> "YouTube doesn't allow this video to play outside youtube.com."
        else -> "The trailer could not be played."
    }

    companion object {
        /** Engine-synthesized code for the in-page IFrame API script never loading. */
        const val API_LOAD_TIMEOUT = -2

        /** Engine-synthesized code for a WebView that cannot be created or whose renderer died. */
        const val WEB_VIEW_UNAVAILABLE = -3
    }
}
