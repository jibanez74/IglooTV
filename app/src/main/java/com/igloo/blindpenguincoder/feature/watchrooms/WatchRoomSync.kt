package com.igloo.blindpenguincoder.feature.watchrooms

import com.igloo.blindpenguincoder.core.network.backoffMillis
import com.igloo.blindpenguincoder.core.ui.formatSpokenTime
import com.igloo.blindpenguincoder.data.model.PlaybackMode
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

/** The room as its server last described it; nothing this viewer does is in it before the answer. */
data class ConfirmedRoom(
    // Null until the first snapshot: an HTTP answer brings no play state.
    val playhead: RoomPlayhead? = null,
    // Always one of [settings]' own, so null while the room has not named theirs.
    val stream: WatchRoomStream? = null,
    val settings: WatchRoomSettings? = null,
    // The window put off by [withoutStream]: a smaller one is from before it.
    val putOffWindow: Long = 0,
) {
    /**
     * The one way in, whatever the server said it with. Older [chosen] settings are ignored, and
     * the stream [named] with them. A window only grows: a smaller one is from before an HTTP
     * answer that overtook it.
     */
    fun told(
        now: RoomPlayhead? = null,
        named: WatchRoomStream? = null,
        chosen: WatchRoomSettings? = null,
    ): ConfirmedRoom {
        val age = chosen?.version?.compareTo(settings?.version ?: -1) ?: 0
        val newest = if (age > 0) chosen else settings
        return ConfirmedRoom(
            playhead = now ?: playhead,
            stream = when {
                newest?.playbackMode == PlaybackMode.Direct.wireId -> null
                age > 0 && settings != null -> named
                age < 0 -> stream
                else -> listOfNotNull(stream, named?.takeIf { it.window >= putOffWindow }).maxByOrNull { it.window }
            },
            settings = newest,
            putOffWindow = putOffWindow,
        )
    }

    /** Until the room names this stream again, or a later one. */
    fun withoutStream(): ConfirmedRoom = copy(stream = null, putOffWindow = stream?.window ?: putOffWindow)

    fun hasSourceOf(other: ConfirmedRoom): Boolean =
        stream == other.stream && settings?.playbackMode == other.settings?.playbackMode

    fun hasTracksOf(other: ConfirmedRoom): Boolean =
        settings?.playbackMode == other.settings?.playbackMode && settings?.audioTrack == other.settings?.audioTrack
}

data class WatchRoomSync(
    val selfId: Long,
    val connection: RoomConnection = RoomConnection.Connecting,
    val confirmed: ConfirmedRoom = ConfirmedRoom(),
    // This viewer's seek or press without an answer yet. The player is already there, until it
    // follows the room.
    val own: RoomPlayhead? = null,
    // Moves when the player must check itself against [confirmed].
    val followGeneration: Long = 0,
    val connectedUserIds: List<Long> = emptyList(),
    val pendingEchoes: List<PendingEcho> = emptyList(),
    // This viewer's last seek while it waits to be sent: newer than anything the room answers.
    val heldSeekSec: Double? = null,
    val notice: RoomNotice? = null,
) {
    val playhead: RoomPlayhead? get() = own ?: confirmed.playhead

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
        // Nobody did this, so there is nothing to say, and it does not undo an own command under way:
        // the answer to that one names the stream too.
        WatchRoomEventType.StreamChanged -> RoomSyncStep(
            event.playback?.at(nowMs)?.let {
                if (ownCommandUnanswered(pendingEchoes.unexpired(nowMs))) {
                    passing(it)
                } else {
                    following(confirmed.told(it, event.stream))
                }
            } ?: this,
        )
        // What it says needs the movie's track names: [withNotice].
        WatchRoomEventType.SettingsChanged ->
            RoomSyncStep(settled(confirmed.told(event.playback?.at(nowMs), event.stream, event.settings), nowMs))
        WatchRoomEventType.MemberJoined -> RoomSyncStep(
            onPresence(event, "joined the room"),
        )
        WatchRoomEventType.MemberLeft -> RoomSyncStep(
            onPresence(event, "left the room"),
        )
        // A pong answers a ping the TV never sends.
        WatchRoomEventType.MovieFileChanged,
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
        val wasHeld = type == WatchRoomCommandType.Seek && heldSeekSec != null
        // A stale notice would stand in for what the player says about this press.
        val moved = copy(
            // The player may have followed the room since a held seek; then it waits for the answer.
            own = if (wasHeld) own else RoomPlayhead(paused, positionSec, nowMs),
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
            own = current.copy(positionSec = positionSec, atMs = nowMs),
            heldSeekSec = positionSec,
            notice = null,
        )
    }

    /**
     * For Watch, which starts at the room's place: not at a seek that the room has not answered.
     * Without a link there is only this TV's place.
     */
    fun withoutOwn(): WatchRoomSync = if (connection == RoomConnection.Live) copy(own = null) else this

    /**
     * The settings and the stream of a room read or of the answer to a save. While an own command
     * is unanswered only newer settings bring a stream: the command's answer names it, and a read
     * can be from before the command.
     */
    fun withSettings(chosen: WatchRoomSettings, named: WatchRoomStream?, nowMs: Long): WatchRoomSync {
        val answerDue = chosen.version == confirmed.settings?.version &&
            ownCommandUnanswered(pendingEchoes.unexpired(nowMs))
        return settled(confirmed.told(named = named.takeUnless { answerDue }, chosen = chosen), nowMs)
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
        val next = confirmed.told(playback.at(nowMs), named, chosen)
        val live = copy(connection = RoomConnection.Live, connectedUserIds = connected, pendingEchoes = emptyList())
        // Alone in a forgotten room; the answer to [command] names the stream, not this snapshot. The
        // last one stays until then, unless it was made for other settings.
        fun asking(command: WatchRoomClientEvent, own: RoomPlayhead?) = RoomSyncStep(
            live.copy(
                confirmed = next.copy(stream = confirmed.stream.takeIf { next.settings == confirmed.settings }),
                own = own,
                pendingEchoes = listOf(PendingEcho(command, nowMs)),
            ),
            send = command,
        )
        val ownPosition = known?.positionAt(nowMs) ?: 0.0
        // An emptied room (server restart, or this TV was the last link) resets to paused at 0;
        // coming back alone, this TV puts it back where it is. With a changedAt somebody set it to
        // 0. An older server sends none, so there the two look the same.
        val forgotten = playback.changedAt == null &&
            playback.paused && playback.positionSec == 0.0 && ownPosition > 0.0
        // Not when a room read has overtaken this snapshot: somebody can have moved the room by now.
        val overtaken = named != null && named != next.stream || chosen != null && chosen != next.settings
        if (known != null && forgotten && live.alone && !overtaken) {
            val kept = known.copy(positionSec = ownPosition, atMs = nowMs)
            val command = WatchRoomClientEvent(
                if (kept.paused) WatchRoomCommandType.Pause else WatchRoomCommandType.Play,
                ownPosition,
            )
            return asking(command, own = kept)
        }
        // The forgotten room's last stream outlived it and starts after this position. Asking for
        // the same position makes the server open one that holds it, named in the answer. With
        // others here the first one back can be about to put the room where it was.
        val outlived = named != null && playback.changedAt == null && playback.positionSec < named.startSec
        if (outlived && live.alone && !overtaken) {
            return asking(WatchRoomClientEvent(WatchRoomCommandType.Seek, playback.positionSec), own = null)
        }
        return RoomSyncStep(live.following(next))
    }

    private fun onPlaybackChanged(
        playback: WatchRoomPlaybackState,
        named: WatchRoomStream?,
        nowMs: Long,
    ): WatchRoomSync {
        val now = playback.at(nowMs)
        val followed = following(confirmed.told(now, named))
        val echoes = pendingEchoes.unexpired(nowMs)
        val head = echoes.firstOrNull()
        if (head != null && head.command.isEchoedBy(playback)) {
            val rest = echoes.drop(1)
            // With newer commands in flight or about to be sent this echo is stale. The last one is
            // followed: another member's command may have landed between the press and its echo.
            if (ownCommandUnanswered(rest)) return passing(now).copy(pendingEchoes = rest)
            return followed.copy(pendingEchoes = rest)
        }
        return followed.copy(pendingEchoes = echoes).withNotice(describeChange(playhead, now, nowMs))
    }

    private fun ownCommandUnanswered(echoes: List<PendingEcho>) = heldSeekSec != null || echoes.isNotEmpty()

    /** The player goes where the room is, so what it did by itself is over. */
    private fun following(next: ConfirmedRoom) =
        copy(confirmed = next, own = null, followGeneration = followGeneration + 1)

    /** The room on its way to this viewer's newest command, whose answer names the stream too. */
    private fun passing(now: RoomPlayhead) = copy(confirmed = confirmed.copy(playhead = now))

    /**
     * New subtitles alone are not followed: to correct this player's drift would move the picture.
     * Nor is another window of the same tracks while an own command is unanswered: it can be from an
     * earlier command, and the answer names the one to open.
     */
    private fun settled(next: ConfirmedRoom, nowMs: Long): WatchRoomSync = when {
        next.hasSourceOf(confirmed) -> copy(confirmed = next)
        next.hasTracksOf(confirmed) && ownCommandUnanswered(pendingEchoes.unexpired(nowMs)) ->
            copy(confirmed = next.withoutStream())
        else -> following(next)
    }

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
