package com.igloo.blindpenguincoder.playback.model

import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.model.WatchRoomStream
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

/** What a watch room's player has to play, all of it: the engine finds out what changed. */
data class RoomPlayback(
    val mode: PlaybackMode,
    /** Null for a direct room, and while its server has named none. */
    val stream: WatchRoomStream?,
    /** The server's own number, also when no track list at hand has it. Null = off. */
    val subtitleTypeIndex: Int?,
    /** By the track list at hand, which can be of a file that was replaced; the file knows better. */
    val subtitleIsBitmap: Boolean,
    /** In newer settings the same subtitle number can mean another track. */
    val settingsVersion: Long,
    /** Moves when the room's place is the answer to a seek, or somebody changed it. */
    val followGeneration: Long,
)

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
