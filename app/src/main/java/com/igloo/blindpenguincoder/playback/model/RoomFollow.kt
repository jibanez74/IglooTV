package com.igloo.blindpenguincoder.playback.model

import kotlin.math.abs

/**
 * [atMs] is when the message arrived on the local monotonic clock; the server's timestamp is never
 * used.
 */
data class RoomPlayhead(
    val paused: Boolean,
    val positionSec: Double,
    val atMs: Long,
) {
    fun positionAt(nowMs: Long): Double =
        if (paused) positionSec else positionSec + (nowMs - atMs).coerceAtLeast(0).msToSec()
}

/** A new [id] makes the same words a second announcement. */
data class RoomNotice(val text: String, val id: Long)

data class RoomFollow(
    val seekToSec: Double?,
    val play: Boolean,
)

/**
 * Players on one stream drift a few hundred ms, and a short seek costs a rebuffer. The tolerance
 * also
 * makes a member's own command, echoed back by the server, a no-op on the sender.
 */
fun followRoom(localSec: Double, playhead: RoomPlayhead, nowMs: Long): RoomFollow {
    val target = playhead.positionAt(nowMs)
    return RoomFollow(
        seekToSec = target.takeIf { abs(it - localSec) > ROOM_DRIFT_TOLERANCE_SEC },
        play = !playhead.paused,
    )
}

/** The web client's `WATCH_ROOM_SYNC_DRIFT_THRESHOLD_SEC`, so both clients settle the same way. */
const val ROOM_DRIFT_TOLERANCE_SEC = 1.5
