package com.igloo.blindpenguincoder.feature.player

import androidx.compose.runtime.Immutable
import com.igloo.blindpenguincoder.data.model.WatchRoomStream
import com.igloo.blindpenguincoder.playback.model.RoomNotice
import com.igloo.blindpenguincoder.playback.model.RoomPlayhead
import com.igloo.blindpenguincoder.playback.model.TransportCommand

/** The watch room a player is showing (§11.10.2). */
@Immutable
data class PlayerRoom(
    val playhead: RoomPlayhead?,
    /** Null for a direct room, and from a server that names no stream. */
    val stream: WatchRoomStream?,
    /** Moves whenever the player must check itself against [playhead]. */
    val followGeneration: Long,
    val notice: RoomNotice?,
    /** Read once at open; afterwards the room's state decides whether it plays. */
    val startPlaying: Boolean,
    val clock: () -> Long,
    /** Asks the room itself, which can be ahead of this state: has it gone elsewhere since that generation? */
    val hasLeft: (seenGeneration: Long, positionSec: Double) -> Boolean,
    val onTransport: (command: TransportCommand, positionSec: Double) -> Unit,
    val onPlaybackStarted: (positionSec: Double) -> Unit,
)
