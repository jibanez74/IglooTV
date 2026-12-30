package com.igloo.blindpenguincoder.feature.player

import androidx.compose.runtime.Immutable
import com.igloo.blindpenguincoder.data.model.WatchRoomStream
import com.igloo.blindpenguincoder.playback.model.RoomNotice
import com.igloo.blindpenguincoder.playback.model.RoomPlayback
import com.igloo.blindpenguincoder.playback.model.RoomPlayhead
import com.igloo.blindpenguincoder.playback.model.TransportCommand
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest

/** The watch room a player is showing (§11.10.2). */
@Immutable
data class PlayerRoom(
    /**
     * With this viewer's own seek or press, before the room has answered it. Null while this viewer
     * starts a paused room alone, which must not pause the player.
     */
    val playhead: RoomPlayhead?,
    /** As the server last said it. What new settings load starts here, never at an unanswered seek. */
    val confirmed: RoomPlayhead?,
    /** The mode and subtitles the owner chose last, on the tracks the movie's file has now. */
    val request: VideoPlayRequest,
    /** Null for a direct room, and from a server that names no stream. */
    val stream: WatchRoomStream?,
    /** Moves whenever the player must check itself against the room. */
    val followGeneration: Long,
    /** Grows with every save that changes something, also one that only moves the room to a replaced file's tracks. */
    val settingsVersion: Long,
    val notice: RoomNotice?,
    /** Read once at open; afterwards the room's state decides whether it plays. */
    val startPlaying: Boolean,
    val clock: () -> Long,
    /** Asks the room itself, which can be ahead of this state: has it gone elsewhere since that generation? */
    val hasLeft: (seenGeneration: Long, positionSec: Double) -> Boolean,
    val onTransport: (command: TransportCommand, positionSec: Double) -> Unit,
    val onPlaybackStarted: (positionSec: Double) -> Unit,
    /** A failed player starts again at [confirmed], so this viewer's unanswered press is over, Watch too. */
    val onRestarted: () -> Unit,
) {
    val playback: RoomPlayback
        get() = RoomPlayback(
            mode = request.mode,
            stream = stream,
            subtitleTypeIndex = request.subtitleTypeIndex,
            subtitleIsBitmap = request.subtitleIsBitmap,
            settingsVersion = settingsVersion,
            followGeneration = followGeneration,
        )
}
