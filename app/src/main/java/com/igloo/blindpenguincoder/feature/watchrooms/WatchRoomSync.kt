package com.igloo.blindpenguincoder.feature.watchrooms

import com.igloo.blindpenguincoder.core.network.backoffMillis
import com.igloo.blindpenguincoder.core.ui.formatSpokenTime
import com.igloo.blindpenguincoder.data.model.WatchRoomClientEvent
import com.igloo.blindpenguincoder.data.model.WatchRoomCommandType
import com.igloo.blindpenguincoder.data.model.WatchRoomEventType
import com.igloo.blindpenguincoder.data.model.WatchRoomPlaybackState
import com.igloo.blindpenguincoder.data.model.WatchRoomServerEvent
import com.igloo.blindpenguincoder.data.model.WatchRoomSettings
import com.igloo.blindpenguincoder.data.model.WatchRoomStream
import com.igloo.blindpenguincoder.playback.model.ROOM_DRIFT_TOLERANCE_SEC
import com.igloo.blindpenguincoder.playback.model.RoomNotice
import com.igloo.blindpenguincoder.playback.model.RoomPlayhead
import kotlin.math.abs

enum class RoomConnection { Connecting, Live, Reconnecting }

data class PendingEcho(val command: WatchRoomClientEvent, val sentAtMs: Long)

data class RoomSyncStep(val sync: WatchRoomSync, val send: WatchRoomClientEvent? = null)

// [followGeneration] moves when the player must check itself against the room; this TV's own press
// moves [playhead] without it, since the player is already doing it.
data class WatchRoomSync(
    val selfId: Long,
    val connection: RoomConnection = RoomConnection.Connecting,
    val playhead: RoomPlayhead? = null,
    val stream: WatchRoomStream? = null,
    val followGeneration: Long = 0,
    // The newest that anything brought: [withSettings]. Null until the room is read.
    val settings: WatchRoomSettings? = null,
    val connectedUserIds: List<Long> = emptyList(),
    val pendingEchoes: List<PendingEcho> = emptyList(),
    // This viewer's last seek while it waits to be sent: newer than anything the room answers.
    val heldSeekSec: Double? = null,
    val notice: RoomNotice? = null,
) {
    // This user's other devices count as them.
    val alone: Boolean get() = connectedUserIds.all { it == selfId }

    val pausedAlone: Boolean get() = playhead?.paused == true && alone

    fun onEvent(event: WatchRoomServerEvent, nowMs: Long): RoomSyncStep = when (event.type) {
        WatchRoomEventType.RoomSnapshot -> event.playback
            ?.let { onSnapshot(it, event.settings, event.stream, event.connectedUserIds.orEmpty(), nowMs) }
            ?: RoomSyncStep(this)
        WatchRoomEventType.PlaybackChanged -> RoomSyncStep(
            event.playback?.let { onPlaybackChanged(it, event.stream, nowMs) } ?: this,
        )
        // Nobody did this, so there is nothing to say, and it does not undo a seek about to be sent:
        // the answer to that one names the stream too.
        WatchRoomEventType.StreamChanged -> RoomSyncStep(
            event.playback?.takeIf { heldSeekSec == null }?.let { following(it, event.stream, nowMs) } ?: this,
        )
        // What it says needs the movie's track names: [withNotice].
        WatchRoomEventType.SettingsChanged -> {
            val settled = withSettings(event.settings, event.stream)
            // Another stream starts where the room is, not at this TV's command still on its way.
            val place = event.playback.takeIf { settled.followGeneration != followGeneration }
            RoomSyncStep(settled.copy(playhead = place?.at(nowMs) ?: playhead))
        }
        WatchRoomEventType.MemberJoined -> RoomSyncStep(
            onPresence(event, "joined the room"),
        )
        WatchRoomEventType.MemberLeft -> RoomSyncStep(
            onPresence(event, "left the room"),
        )
        // A pong answers a ping the TV never sends.
        WatchRoomEventType.RoomDeleted,
        WatchRoomEventType.RoomAccessRevoked,
        WatchRoomEventType.MembersChanged,
        WatchRoomEventType.Pong,
        -> RoomSyncStep(this)
    }

    // Offline it only moves this TV, and the room's state wins when the link is back.
    fun onLocalCommand(type: WatchRoomCommandType, positionSec: Double, nowMs: Long): RoomSyncStep {
        val current = playhead ?: return RoomSyncStep(this)
        val paused = when (type) {
            WatchRoomCommandType.Play -> false
            WatchRoomCommandType.Pause -> true
            WatchRoomCommandType.Seek -> current.paused
        }
        // A stale notice would stand in for what the player says about this press.
        val moved = copy(
            playhead = RoomPlayhead(paused, positionSec, nowMs),
            heldSeekSec = heldSeekSec.takeIf { type != WatchRoomCommandType.Seek },
            notice = null,
        )
        if (connection != RoomConnection.Live) return RoomSyncStep(moved)
        val command = WatchRoomClientEvent(type, positionSec)
        val echoes = pendingEchoes.unexpired(nowMs) + PendingEcho(command, nowMs)
        return RoomSyncStep(moved.copy(pendingEchoes = echoes.takeLast(MAX_PENDING_ECHOES)), send = command)
    }

    // Before a seek is sent, so a player that buffers on it is not pulled back to the old place.
    fun onSeekHeld(positionSec: Double, nowMs: Long): WatchRoomSync {
        val current = playhead ?: return this
        return copy(
            playhead = current.copy(positionSec = positionSec, atMs = nowMs),
            heldSeekSec = positionSec,
            notice = null,
        )
    }

    /**
     * The one way in for the room's settings: an event, a snapshot, a read or the answer to a save.
     * [current] is the stream that came with them. The same stream is not followed: correcting this
     * player's drift would move the picture for new subtitles.
     */
    fun withSettings(next: WatchRoomSettings?, current: WatchRoomStream?): WatchRoomSync {
        val known = settings
        return when {
            next == null || (known != null && next.version <= known.version) -> this
            // Before any other, only the snapshot knows whether the room still plays its stream. The
            // answer to a seek about to be sent names it too.
            known == null || current == stream || heldSeekSec != null -> copy(settings = next)
            else -> copy(settings = next, stream = current, followGeneration = followGeneration + 1)
        }
    }

    fun onDisconnected(): WatchRoomSync = copy(
        connection = if (playhead == null) RoomConnection.Connecting else RoomConnection.Reconnecting,
        pendingEchoes = emptyList(),
    )

    private fun onSnapshot(
        playback: WatchRoomPlaybackState,
        chosen: WatchRoomSettings?,
        named: WatchRoomStream?,
        connected: List<Long>,
        nowMs: Long,
    ): RoomSyncStep {
        val known = playhead
        val live = copy(
            connection = RoomConnection.Live,
            connectedUserIds = connected,
            pendingEchoes = emptyList(),
            settings = withSettings(chosen, named).settings,
        )
        // From before a save that this TV already has the answer to.
        val outdated = chosen != null && chosen != live.settings
        val current = if (outdated) stream else named
        val ownPosition = known?.positionAt(nowMs) ?: 0.0
        // An emptied room (server restart, or this TV was the last link) resets to paused at 0;
        // coming back alone, this TV puts it back where it is. With a changedAt somebody set it to
        // 0. An older server sends none, so there the two look the same.
        val forgotten = playback.changedAt == null &&
            playback.paused && playback.positionSec == 0.0 && ownPosition > 0.0
        if (known != null && forgotten && live.alone) {
            val kept = known.copy(positionSec = ownPosition, atMs = nowMs)
            val command = WatchRoomClientEvent(
                if (kept.paused) WatchRoomCommandType.Pause else WatchRoomCommandType.Play,
                ownPosition,
            )
            return RoomSyncStep(
                live.copy(playhead = kept, pendingEchoes = listOf(PendingEcho(command, nowMs))),
                send = command,
            )
        }
        // The forgotten room's last stream outlived it and starts after this position. Asking for
        // the same position makes the server open one that holds it, named in the answer.
        if (current != null && playback.changedAt == null && playback.positionSec < current.startSec) {
            val command = WatchRoomClientEvent(WatchRoomCommandType.Seek, playback.positionSec)
            return RoomSyncStep(
                live.copy(playhead = playback.at(nowMs), pendingEchoes = listOf(PendingEcho(command, nowMs))),
                send = command,
            )
        }
        return RoomSyncStep(live.following(playback, current, nowMs))
    }

    private fun onPlaybackChanged(
        playback: WatchRoomPlaybackState,
        current: WatchRoomStream?,
        nowMs: Long,
    ): WatchRoomSync {
        val echoes = pendingEchoes.unexpired(nowMs)
        val head = echoes.firstOrNull()
        if (head != null && head.command.isEchoedBy(playback)) {
            val rest = echoes.drop(1)
            // With newer commands in flight or about to be sent this echo is stale. The last one is
            // followed: another member's command may have landed between the press and its echo.
            if (rest.isNotEmpty() || heldSeekSec != null) return copy(pendingEchoes = rest)
            return following(playback, current, nowMs).copy(pendingEchoes = rest)
        }
        return following(playback, current, nowMs).copy(pendingEchoes = echoes)
            .withNotice(describeChange(playhead, playback.at(nowMs), nowMs))
    }

    private fun following(playback: WatchRoomPlaybackState, current: WatchRoomStream?, nowMs: Long) = copy(
        playhead = playback.at(nowMs),
        stream = current,
        followGeneration = followGeneration + 1,
    )

    private fun onPresence(event: WatchRoomServerEvent, verb: String): WatchRoomSync {
        val moved = copy(connectedUserIds = event.connectedUserIds ?: connectedUserIds)
        val member = event.member?.takeIf { it.id != selfId } ?: return moved
        return moved.withNotice("${member.name} $verb")
    }

    fun withNotice(text: String?): WatchRoomSync =
        if (text == null) this else copy(notice = RoomNotice(text, (notice?.id ?: 0) + 1))
}

// Web client's schedule: 1, 2, 4, 8, then 16 seconds.
fun roomReconnectDelayMs(attempt: Int): Long =
    backoffMillis(FIRST_RECONNECT_DELAY_MS, attempt, MAX_RECONNECT_DELAY_MS)

private fun describeChange(previous: RoomPlayhead?, next: RoomPlayhead, nowMs: Long): String? {
    if (previous == null) return null
    val at = formatSpokenTime(next.positionSec)
    return when {
        next.paused && !previous.paused -> "Room paused at $at"
        !next.paused && previous.paused -> "Room playing from $at"
        abs(next.positionSec - previous.positionAt(nowMs)) > ROOM_DRIFT_TOLERANCE_SEC -> "Room jumped to $at"
        else -> null
    }
}

private fun WatchRoomPlaybackState.at(nowMs: Long) = RoomPlayhead(paused, positionSec, nowMs)

// The server echoes a command as the state it set: the position sent plus the broadcast delay.
private fun WatchRoomClientEvent.isEchoedBy(playback: WatchRoomPlaybackState): Boolean {
    val pausedMatches = when (type) {
        WatchRoomCommandType.Play -> !playback.paused
        WatchRoomCommandType.Pause -> playback.paused
        WatchRoomCommandType.Seek -> true
    }
    return pausedMatches && abs(playback.positionSec - positionSec) < ECHO_POSITION_TOLERANCE_SEC
}

// An echo that has not come back by now never will; keeping it would hide a real change.
private fun List<PendingEcho>.unexpired(nowMs: Long) = filter { nowMs - it.sentAtMs < ECHO_TIMEOUT_MS }

private const val ECHO_POSITION_TOLERANCE_SEC = 0.5
private const val ECHO_TIMEOUT_MS = 5_000L
private const val MAX_PENDING_ECHOES = 8
private const val FIRST_RECONNECT_DELAY_MS = 1_000L
private const val MAX_RECONNECT_DELAY_MS = 16_000L
