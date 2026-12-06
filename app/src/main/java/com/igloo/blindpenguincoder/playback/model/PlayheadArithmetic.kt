package com.igloo.blindpenguincoder.playback.model

// Shared by every player reducer (§11.8); each machine still decides when to apply them.

internal fun clampSecondsToDuration(seconds: Double, durationSec: Double): Double = when {
    durationSec > 0.0 -> seconds.coerceIn(0.0, durationSec)
    else -> seconds.coerceAtLeast(0.0)
}

/** The engines report `TIME_UNSET` as 0.0 whenever a timeline is between states. */
internal fun nonShrinkingDuration(incoming: Double, known: Double): Double =
    if (incoming > 0.0) incoming else known

/** Truncated toward zero. */
internal fun Double.secToMs(): Long = (this * 1000).toLong()

internal fun Long.msToSec(): Double = this / 1000.0

internal fun endedPositionSec(currentSec: Double, durationSec: Double): Double =
    durationSec.takeIf { it > 0.0 } ?: currentSec
