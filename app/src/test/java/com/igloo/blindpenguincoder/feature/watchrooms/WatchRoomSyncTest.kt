package com.igloo.blindpenguincoder.feature.watchrooms

import com.igloo.blindpenguincoder.data.model.UserSummary
import com.igloo.blindpenguincoder.data.model.WatchRoomClientEvent
import com.igloo.blindpenguincoder.data.model.WatchRoomCommandType
import com.igloo.blindpenguincoder.data.model.WatchRoomEventType
import com.igloo.blindpenguincoder.data.model.WatchRoomPlaybackState
import com.igloo.blindpenguincoder.data.model.WatchRoomServerEvent
import com.igloo.blindpenguincoder.data.model.WatchRoomSettings
import com.igloo.blindpenguincoder.data.model.WatchRoomStream
import com.igloo.blindpenguincoder.playback.model.RoomPlayhead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchRoomSyncTest {

    private val me = 1L
    private val maria = UserSummary(id = 2, name = "Maria", avatar = null)

    private val first = WatchRoomStream(window = 10, startSec = 0)
    private val second = WatchRoomStream(window = 11, startSec = 3_590)

    private fun changed(
        paused: Boolean,
        position: Double,
        stream: WatchRoomStream? = null,
        type: WatchRoomEventType = WatchRoomEventType.PlaybackChanged,
    ) = WatchRoomServerEvent(type = type, playback = WatchRoomPlaybackState(paused, position), stream = stream)

    private fun live(
        paused: Boolean = false,
        position: Double = 100.0,
        nowMs: Long = 0,
        connected: List<Long> = listOf(me, 2),
        stream: WatchRoomStream? = null,
    ) = WatchRoomSync(selfId = me).onEvent(snapshot(paused, position, connected, stream = stream), nowMs).sync

    @Test
    fun `the first snapshot makes the room live and asks the player to follow it`() {
        val step = WatchRoomSync(selfId = me).onEvent(snapshot(paused = false, position = 61.5, connected = listOf(1, 2)), 500)

        assertEquals(RoomConnection.Live, step.sync.connection)
        assertEquals(RoomPlayhead(false, 61.5, 500), step.sync.playhead)
        assertEquals(1L, step.sync.followGeneration)
        assertEquals(listOf(1L, 2L), step.sync.connectedUserIds)
        assertFalse(step.sync.alone)
        assertNull(step.send)
        assertNull(step.sync.notice)
    }

    @Test
    fun `this user's other devices do not stop the room from being theirs alone`() {
        assertTrue(live(connected = listOf(me)).alone)
    }

    @Test
    fun `a local command is sent, moves the playhead and waits for its echo without a follow`() {
        val room = live()

        val step = room.onLocalCommand(WatchRoomCommandType.Pause, 104.0, nowMs = 4_000)

        assertEquals(WatchRoomClientEvent(WatchRoomCommandType.Pause, 104.0), step.send)
        assertEquals(RoomPlayhead(true, 104.0, 4_000), step.sync.playhead)
        assertEquals(room.followGeneration, step.sync.followGeneration)
        assertEquals(1, step.sync.pendingEchoes.size)
    }

    @Test
    fun `a seek keeps the room's play or pause`() {
        val step = live(paused = true).onLocalCommand(WatchRoomCommandType.Seek, 300.0, nowMs = 1_000)

        assertTrue(step.sync.playhead!!.paused)
    }

    @Test
    fun `the echo of the last command is followed quietly`() {
        val sent = live().onLocalCommand(WatchRoomCommandType.Pause, 104.0, nowMs = 4_000).sync

        val echoed = sent.onEvent(changed(paused = true, position = 104.0), 4_050).sync

        assertTrue(echoed.pendingEchoes.isEmpty())
        assertEquals(sent.followGeneration + 1, echoed.followGeneration)
        assertNull(echoed.notice)
    }

    @Test
    fun `an echo overtaken by a newer command changes nothing`() {
        val sent = live()
            .onLocalCommand(WatchRoomCommandType.Seek, 200.0, nowMs = 1_000).sync
            .onLocalCommand(WatchRoomCommandType.Seek, 210.0, nowMs = 1_200).sync

        val first = sent.onEvent(changed(paused = false, position = 200.01), 1_250).sync

        assertEquals(sent.followGeneration, first.followGeneration)
        assertEquals(RoomPlayhead(false, 210.0, 1_200), first.playhead)
        val second = first.onEvent(changed(paused = false, position = 210.0), 1_300).sync
        assertEquals(sent.followGeneration + 1, second.followGeneration)
        assertTrue(second.pendingEchoes.isEmpty())
    }

    @Test
    fun `another member's pause is followed and announced`() {
        val room = live(paused = false, position = 100.0, nowMs = 0)

        val paused = room.onEvent(changed(paused = true, position = 720.0), 1_000).sync

        assertEquals(room.followGeneration + 1, paused.followGeneration)
        assertEquals(RoomPlayhead(true, 720.0, 1_000), paused.playhead)
        assertEquals("Room paused at 12 minutes", paused.notice?.text)
    }

    @Test
    fun `another member's play and jump each have their own words`() {
        val room = live(paused = true, position = 100.0)

        val playing = room.onEvent(changed(paused = false, position = 100.0), 1_000).sync
        assertEquals("Room playing from 1 minute and 40 seconds", playing.notice?.text)
        val jumped = playing.onEvent(changed(paused = false, position = 3_720.0), 2_000).sync
        assertEquals("Room jumped to 1 hour and 2 minutes", jumped.notice?.text)
    }

    @Test
    fun `a change no viewer would notice is followed without a word`() {
        val room = live(paused = false, position = 100.0, nowMs = 0)

        val same = room.onEvent(changed(paused = false, position = 110.5), 10_000).sync

        assertEquals(room.followGeneration + 1, same.followGeneration)
        assertNull(same.notice)
    }

    @Test
    fun `a command that crosses another member's is still settled by its echo`() {
        // This TV pauses at 100 while Maria jumps to 500; the server runs Maria's first.
        val sent = live().onLocalCommand(WatchRoomCommandType.Pause, 100.0, nowMs = 1_000).sync

        val foreign = sent.onEvent(changed(paused = false, position = 500.0), 1_050).sync
        assertEquals("Room playing from 8 minutes and 20 seconds", foreign.notice?.text)
        assertEquals(1, foreign.pendingEchoes.size)
        val settled = foreign.onEvent(changed(paused = true, position = 100.0), 1_100).sync

        assertEquals(RoomPlayhead(true, 100.0, 1_100), settled.playhead)
        assertEquals(foreign.followGeneration + 1, settled.followGeneration)
    }

    @Test
    fun `an echo that never came back stops being waited for`() {
        val sent = live().onLocalCommand(WatchRoomCommandType.Pause, 100.0, nowMs = 1_000).sync

        val later = sent.onEvent(changed(paused = true, position = 100.0), 7_000).sync

        assertTrue(later.pendingEchoes.isEmpty())
    }

    @Test
    fun `joins and leaves update who is connected and name the member`() {
        val room = live(connected = listOf(me))

        val joined = room.onEvent(
            WatchRoomServerEvent(WatchRoomEventType.MemberJoined, member = maria, connectedUserIds = listOf(me, 2)),
            1_000,
        ).sync
        assertEquals("Maria joined the room", joined.notice?.text)
        assertFalse(joined.alone)
        val left = joined.onEvent(
            WatchRoomServerEvent(WatchRoomEventType.MemberLeft, member = maria, connectedUserIds = listOf(me)),
            2_000,
        ).sync
        assertEquals("Maria left the room", left.notice?.text)
        assertTrue(left.alone)
        assertTrue(left.notice!!.id > joined.notice!!.id)
    }

    @Test
    fun `a local command clears a stale notice so the player's own words are spoken`() {
        val noticed = live().onEvent(changed(paused = true, position = 100.0), 1_000).sync

        assertNull(noticed.onLocalCommand(WatchRoomCommandType.Play, 100.0, 2_000).sync.notice)
    }

    @Test
    fun `commands while the link is down move only this TV`() {
        val down = live().onDisconnected()

        val step = down.onLocalCommand(WatchRoomCommandType.Pause, 140.0, nowMs = 5_000)

        assertEquals(RoomConnection.Reconnecting, down.connection)
        assertNull(step.send)
        assertEquals(RoomPlayhead(true, 140.0, 5_000), step.sync.playhead)
        assertTrue(step.sync.pendingEchoes.isEmpty())
    }

    @Test
    fun `no command is sent before the room's state is known`() {
        val step = WatchRoomSync(selfId = me).onLocalCommand(WatchRoomCommandType.Play, 0.0, 0)

        assertNull(step.send)
        assertNull(step.sync.playhead)
    }

    @Test
    fun `a room that forgot its place while this TV was away alone is put back`() {
        val down = live(paused = false, position = 100.0, nowMs = 0, connected = listOf(me)).onDisconnected()

        val step = down.onEvent(snapshot(paused = true, position = 0.0, connected = listOf(me)), 10_000)

        assertEquals(WatchRoomClientEvent(WatchRoomCommandType.Play, 110.0), step.send)
        assertEquals(RoomPlayhead(false, 110.0, 10_000), step.sync.playhead)
        assertEquals(down.followGeneration, step.sync.followGeneration)
        assertEquals(RoomConnection.Live, step.sync.connection)
    }

    @Test
    fun `a return to the start while this TV was away is followed, not undone`() {
        val down = live(paused = false, position = 100.0, nowMs = 0, connected = listOf(me)).onDisconnected()

        val step = down.onEvent(
            snapshot(paused = true, position = 0.0, connected = listOf(me), changedAt = "2026-12-27T18:30:00.5Z"),
            10_000,
        )

        assertNull(step.send)
        assertEquals(RoomPlayhead(true, 0.0, 10_000), step.sync.playhead)
        assertEquals(down.followGeneration + 1, step.sync.followGeneration)
    }

    @Test
    fun `a reset room with others in it is theirs to follow`() {
        val down = live(paused = false, position = 100.0).onDisconnected()

        val step = down.onEvent(snapshot(paused = true, position = 0.0, connected = listOf(me, 2)), 10_000)

        assertNull(step.send)
        assertEquals(RoomPlayhead(true, 0.0, 10_000), step.sync.playhead)
        assertEquals(down.followGeneration + 1, step.sync.followGeneration)
    }

    @Test
    fun `reconnects wait 1, 2, 4, 8 and then 16 seconds for good`() {
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 16_000L, 16_000L), (0..6).map(::roomReconnectDelayMs))
    }

    @Test
    fun `the room's stream comes with its state and an own far seek's answer names the new one`() {
        val room = live(stream = first)
        assertEquals(first, room.confirmed.stream)
        val sent = room.onLocalCommand(WatchRoomCommandType.Seek, 3_600.0, nowMs = 1_000).sync
        assertEquals(first, sent.confirmed.stream)

        val answered = sent.onEvent(changed(paused = false, position = 3_600.0, stream = second), 1_050).sync

        assertEquals(second, answered.confirmed.stream)
        assertEquals(sent.followGeneration + 1, answered.followGeneration)
        assertNull(answered.notice)
    }

    private fun WatchRoomSync.knowing(settings: WatchRoomSettings) =
        copy(confirmed = confirmed.copy(settings = settings))

    private class Arrival(val name: String, val playing: Boolean, val follows: Boolean, val on: (WatchRoomSync) -> WatchRoomSync)

    /** A direct room names no stream; from version 6 on, another one is of another audio track. */
    private fun settingsWith(version: Long, stream: WatchRoomStream?) = settings(version).let {
        when {
            stream == null -> it.copy(playbackMode = "direct")
            version > 5 && stream != first -> it.copy(audioTrack = 1)
            else -> it
        }
    }

    /** The ways in which the settings of [version] and their [stream] reach this TV, one second after the start. */
    private fun arrivals(version: Long, stream: WatchRoomStream?): List<Arrival> {
        val chosen = settingsWith(version, stream)
        return listOf(
            Arrival("event", playing = true, follows = false) {
                val event = changed(false, 3_601.5, stream, WatchRoomEventType.SettingsChanged).copy(settings = chosen)
                it.onEvent(event, 1_000).sync
            },
            Arrival("PUT answer or room read", playing = false, follows = false) { it.withSettings(chosen, stream, 0) },
            Arrival("snapshot", playing = true, follows = true) {
                it.onEvent(snapshot(false, 3_601.5, listOf(me, 2), "now", stream, chosen), 1_000).sync
            },
        )
    }

    private val before = live(position = 3_600.0, stream = first).knowing(settings(5))
    private val told = RoomPlayhead(false, 3_601.5, 1_000)

    private fun WatchRoomSync.seekHeld() = onSeekHeld(500.0, 900)
    private fun WatchRoomSync.seekSent() = onLocalCommand(WatchRoomCommandType.Seek, 500.0, 900).sync

    private val ownSeeks = mapOf<String, (WatchRoomSync) -> WatchRoomSync>(
        "no seek" to { it },
        "a held seek" to { it.seekHeld() },
        "a sent seek" to { it.seekHeld().seekSent() },
    )

    @Test
    fun `another stream starts where the server said the room is, in every order, and an own seek waits for its answer`() {
        for (stream in listOf(second, null)) for ((own, seek) in ownSeeks) {
            for (one in arrivals(6, stream)) for (two in arrivals(6, stream)) {
                val order = "$own, ${one.name}, ${two.name}, to $stream"
                val started = one.on(seek(before))
                assertEquals(order, settingsWith(6, stream), started.confirmed.settings)
                assertEquals(order, stream, started.confirmed.stream)
                assertEquals(order, before.followGeneration + 1, started.followGeneration)
                assertEquals(order, if (one.playing) told else before.playhead, started.confirmed.playhead)
                assertEquals(order, started.confirmed.playhead, started.playhead)

                val again = two.on(started)
                assertEquals(order, if (one.playing || two.playing) told else before.playhead, again.confirmed.playhead)
                assertEquals(order, again.confirmed.playhead, again.playhead)
                assertEquals(order, started.confirmed.copy(playhead = null), again.confirmed.copy(playhead = null))
                assertEquals(order, started.followGeneration + if (two.follows) 1 else 0, again.followGeneration)

                val sent = if (again.heldSeekSec != null) again.seekSent() else again
                assertEquals("$order: the player is not at the seek", again.playhead, sent.playhead)
                val answered = sent.onEvent(changed(paused = false, position = 500.0, stream = stream), 1_100).sync
                assertEquals(order, RoomPlayhead(false, 500.0, 1_100), answered.playhead)
            }
        }
    }

    /** New subtitles, a repair, or what another way in has already told. */
    @Test
    fun `settings with the same stream or a smaller version leave the player and an own seek alone`() {
        for ((own, seek) in ownSeeks) for ((version, stream) in listOf(6L to first, 5L to first, 4L to second, 4L to null)) {
            val known = seek(before)
            for (arrival in arrivals(version, stream)) {
                val case = "$own, ${arrival.name} of $version with $stream"
                val after = arrival.on(known)
                assertEquals(case, maxOf(version, 5), after.confirmed.settings?.version)
                assertEquals(case, first, after.confirmed.stream)
                assertEquals(case, if (arrival.playing) told else before.playhead, after.confirmed.playhead)
                assertEquals(case, known.own.takeUnless { arrival.follows }, after.own)
                assertEquals(case, before.followGeneration + if (arrival.follows) 1 else 0, after.followGeneration)
            }
        }
    }

    @Test
    fun `new subtitles do not take the player to the window of an earlier seek`() {
        val earlier = before.onLocalCommand(WatchRoomCommandType.Seek, 7_200.0, nowMs = 800).sync
        val newest = mapOf("held" to earlier.seekHeld(), "sent" to earlier.seekHeld().seekSent())
        val chosen = settings(6).copy(subtitleTrack = 1)
        for ((own, seek) in newest) for (heard in listOf(true, false)) {
            val case = "$own, answer heard: $heard"
            val known = if (heard) seek.onEvent(changed(false, 7_200.0, second), 1_000).sync else seek
            val event = changed(false, 7_200.5, second, WatchRoomEventType.SettingsChanged).copy(settings = chosen)

            // The save's HTTP answer can come before the socket's event, and before the seek's answer.
            val read = known.withSettings(chosen, second, 1_000)
            for (saved in listOf(read, known.onEvent(event, 1_000).sync, read.onEvent(event, 1_000).sync)) {
                assertEquals(case, chosen, saved.confirmed.settings)
                assertEquals(case, known.own, saved.own)
                assertEquals(case, before.followGeneration, saved.followGeneration)
                assertNull("$case: its answer names the stream", saved.confirmed.stream)
            }

            val third = WatchRoomStream(window = 12, startSec = 0)
            val sent = if (read.heldSeekSec != null) read.seekSent() else read
            val passed = if (heard) sent else sent.onEvent(changed(false, 7_200.0, second), 1_050).sync
            val answered = passed.onEvent(changed(false, 500.0, third), 1_100).sync
            assertEquals(case, third, answered.confirmed.stream)
            assertEquals(case, RoomPlayhead(false, 500.0, 1_100), answered.playhead)
            assertEquals(case, before.followGeneration + 1, answered.followGeneration)
        }
    }

    /** A replaced file's repair can keep the mode and the track, and still end the windows before it. */
    @Test
    fun `an own seek's answer from before a repair does not name the repair's stream`() {
        val repair = WatchRoomStream(window = 12, startSec = 500)
        val sent = before.seekHeld().seekSent()

        val saved = sent.withSettings(settings(6), repair, 1_000)
        val answered = saved.onEvent(changed(false, 500.0, second), 1_050).sync

        assertNull("its window is over", answered.confirmed.stream)
        assertEquals(RoomPlayhead(false, 500.0, 1_050), answered.playhead)
        val event = changed(false, 500.5, repair, WatchRoomEventType.SettingsChanged).copy(settings = settings(6))
        val told = answered.onEvent(event, 1_100).sync
        assertEquals(repair, told.confirmed.stream)
        assertEquals(answered.followGeneration + 1, told.followGeneration)
    }

    @Test
    fun `what the server said before an HTTP answer that overtook it does not bring the old stream back`() {
        val answered = before.withSettings(settings(6), second, 0)

        val late = answered.onEvent(changed(paused = true, position = 900.0, stream = first), 1_000).sync

        assertEquals(second, late.confirmed.stream)
        assertEquals(RoomPlayhead(true, 900.0, 1_000), late.playhead)

        val direct = before.withSettings(settingsWith(6, null), null, 0)
        val lateThere = direct.onEvent(changed(paused = true, position = 900.0, stream = second), 1_000).sync
        assertNull("a direct room has none", lateThere.confirmed.stream)
    }

    @Test
    fun `a first read newer than the first snapshot keeps its stream`() {
        val read = WatchRoomSync(selfId = me).withSettings(settings(6), second, 0)

        val live = read.onEvent(snapshot(false, 3_600.0, listOf(me, 2), "now", first, settings(5)), 0).sync

        assertEquals(ConfirmedRoom(RoomPlayhead(false, 3_600.0, 0), second, settings(6)), live.confirmed)
    }

    private fun settings(version: Long) =
        WatchRoomSettings(playbackMode = "remux", audioTrack = 0, subtitleTrack = null, version = version)

    @Test
    fun `an older server's settings have no version and stay as they were read`() {
        val live = WatchRoomSync(selfId = me).withSettings(settings(0), first, 0)
            .onEvent(snapshot(false, 3_600.0, listOf(me, 2), stream = second), 0).sync

        assertEquals(settings(0), live.confirmed.settings)
        assertEquals(second, live.confirmed.stream)
        // The first read can also come behind the snapshot, from before its window.
        val readLast = WatchRoomSync(selfId = me)
            .onEvent(snapshot(false, 3_600.0, listOf(me, 2), stream = second), 0).sync.withSettings(settings(0), first, 0)
        assertEquals(live.confirmed, readLast.confirmed)
    }

    @Test
    fun `a forgotten room that is put back takes the snapshot's settings but not its stream`() {
        val down = live(position = 3_600.0, connected = listOf(me), stream = first).knowing(settings(5)).onDisconnected()

        val back = down.onEvent(snapshot(true, 0.0, listOf(me), stream = second, settings = settings(6)), 1_000)

        assertEquals(6L, back.sync.confirmed.settings?.version)
        assertNull("the last window was made for other settings", back.sync.confirmed.stream)
        assertEquals(WatchRoomCommandType.Play, back.send?.type)
        assertEquals("a repair waits for the answer", RoomPlayhead(true, 0.0, 1_000), back.sync.withoutOwn().playhead)

        // The read after a reconnect can be from before that command.
        assertEquals(back.sync, back.sync.withSettings(settings(6), second, 1_100))
        val third = WatchRoomStream(window = 12, startSec = 3_590)
        val answered = back.sync.onEvent(changed(paused = false, position = 3_601.0, stream = third), 1_200).sync
        assertEquals(third, answered.confirmed.stream)
    }

    @Test
    fun `a stream the server moved by itself is followed without a word`() {
        val room = live(position = 3_600.0, stream = first)

        val moved = room.onEvent(
            changed(paused = false, position = 3_605.0, stream = second, type = WatchRoomEventType.StreamChanged),
            nowMs = 1_000,
        ).sync

        assertEquals(second, moved.confirmed.stream)
        assertEquals(RoomPlayhead(false, 3_605.0, 1_000), moved.playhead)
        assertEquals(room.followGeneration + 1, moved.followGeneration)
        assertNull(moved.notice)
    }

    @Test
    fun `putting a forgotten room back waits for the answer's stream`() {
        val down = live(position = 3_600.0, connected = listOf(me), stream = first).onDisconnected()

        val back = down.onEvent(snapshot(paused = true, position = 0.0, connected = listOf(me), stream = second), 1_000)

        assertEquals(WatchRoomClientEvent(WatchRoomCommandType.Play, 3_601.0), back.send)
        assertEquals(first, back.sync.confirmed.stream)
        val third = WatchRoomStream(window = 12, startSec = 3_591)
        val answered = back.sync.onEvent(changed(paused = false, position = 3_601.0, stream = third), 1_050).sync
        assertEquals(third, answered.confirmed.stream)
        assertEquals(down.followGeneration + 1, answered.followGeneration)
    }

    @Test
    fun `a room that stands before its stream's start is asked for one that holds it`() {
        val step = WatchRoomSync(selfId = me)
            .onEvent(snapshot(paused = true, position = 0.0, connected = listOf(me), stream = second), 0)

        assertEquals(WatchRoomClientEvent(WatchRoomCommandType.Seek, 0.0), step.send)
        assertNull("a player must not open a stream without the room's place", step.sync.confirmed.stream)
        assertEquals("nothing to follow before the answer", 0L, step.sync.followGeneration)
        assertEquals(RoomPlayhead(true, 0.0, 0), step.sync.playhead)
        val third = WatchRoomStream(window = 12, startSec = 0)
        val answered = step.sync.onEvent(changed(paused = true, position = 0.0, stream = third), 50).sync
        assertEquals(third, answered.confirmed.stream)
        assertNull(answered.notice)
    }

    @Test
    fun `a snapshot that a room read overtook moves nobody`() {
        for ((stream, version) in listOf(first to 5L, second to 4L)) {
            val read = WatchRoomSync(selfId = me).withSettings(settings(5), second, 0)

            val step = read.onEvent(snapshot(true, 0.0, listOf(me), stream = stream, settings = settings(version)), 0)

            assertNull("a seek to 0 would undo what happened since: $stream, $version", step.send)
            assertEquals(second, step.sync.confirmed.stream)

            // Nor does a viewer who remembers a place put the room back there.
            val back = live(position = 3_600.0, connected = listOf(me), stream = first).knowing(settings(4))
                .onDisconnected().withSettings(settings(5), second, 900)
                .onEvent(snapshot(true, 0.0, listOf(me), stream = stream, settings = settings(version)), 1_000)
            assertNull("$stream, $version", back.send)
            assertEquals(RoomPlayhead(true, 0.0, 1_000), back.sync.playhead)
            assertEquals(second, back.sync.confirmed.stream)
        }
    }

    @Test
    fun `with others in it a forgotten room is left for them to put back`() {
        val step = live(position = 3_600.0, stream = first).onDisconnected()
            .onEvent(snapshot(paused = true, position = 0.0, connected = listOf(me, 2), stream = second), 1_000)

        assertNull("a seek to 0 could undo the other's return to the room's place", step.send)
        assertEquals(RoomPlayhead(true, 0.0, 1_000), step.sync.playhead)
        assertEquals(second, step.sync.confirmed.stream)
        val third = WatchRoomStream(window = 12, startSec = 3_591)
        val back = step.sync.onEvent(changed(paused = false, position = 3_601.0, stream = third), 1_050).sync
        assertEquals(RoomPlayhead(false, 3_601.0, 1_050), back.playhead)
        assertEquals(third, back.confirmed.stream)
    }

    @Test
    fun `a set place just before the asked start is already in a copied stream`() {
        val step = WatchRoomSync(selfId = me).onEvent(
            snapshot(paused = true, position = 3_588.0, connected = listOf(me), changedAt = "2026-12-28T04:13:15Z", stream = second),
            nowMs = 0,
        )

        assertNull(step.send)
        assertEquals(second, step.sync.confirmed.stream)
    }
}
