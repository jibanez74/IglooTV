package com.igloo.blindpenguincoder.playback.model

import kotlin.math.ceil

/** §11.8. */
const val UP_NEXT_LEAD_SEC = 15.0

data class UpNextOffer(val secondsLeft: Int)

fun remainingSec(durationSec: Double, currentTimeSec: Double): Double? {
    if (!durationSec.isFinite() || durationSec <= 0.0 || !currentTimeSec.isFinite()) return null
    return (durationSec - currentTimeSec).coerceAtLeast(0.0)
}

/** Ended always offers, so an episode whose duration never arrived still gets its hand-off. */
fun upNextOffer(state: VideoPlayerState, dismissed: Boolean): UpNextOffer? {
    if (dismissed) return null
    return when (state.phase) {
        VideoPlayerPhase.Ended -> UpNextOffer(secondsLeft = 0)
        VideoPlayerPhase.Playing, VideoPlayerPhase.Paused, VideoPlayerPhase.Buffering -> {
            val remaining = remainingSec(state.durationSec, state.currentTimeSec) ?: return null
            if (remaining > UP_NEXT_LEAD_SEC) null else UpNextOffer(secondsLeft = ceil(remaining).toInt())
        }
        VideoPlayerPhase.AwaitingResume, VideoPlayerPhase.Loading, VideoPlayerPhase.Error -> null
    }
}

/** Once outside the lead, an earlier dismissal no longer applies. */
fun upNextOutsideLead(state: VideoPlayerState): Boolean =
    remainingSec(state.durationSec, state.currentTimeSec)?.let { it > UP_NEXT_LEAD_SEC } == true
