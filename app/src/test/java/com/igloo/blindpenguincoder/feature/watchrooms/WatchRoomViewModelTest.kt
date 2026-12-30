package com.igloo.blindpenguincoder.feature.watchrooms

import com.igloo.blindpenguincoder.MainDispatcherRule
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.model.UpdateWatchRoomSettingsRequest
import com.igloo.blindpenguincoder.data.model.UserSummary
import com.igloo.blindpenguincoder.data.model.WatchRoomClientEvent
import com.igloo.blindpenguincoder.data.model.WatchRoomCommandType
import com.igloo.blindpenguincoder.data.model.WatchRoomDetail
import com.igloo.blindpenguincoder.data.model.WatchRoomEventType
import com.igloo.blindpenguincoder.data.model.WatchRoomPlaybackState
import com.igloo.blindpenguincoder.data.model.WatchRoomServerEvent
import com.igloo.blindpenguincoder.data.model.WatchRoomSettings
import com.igloo.blindpenguincoder.data.model.WatchRoomStream
import com.igloo.blindpenguincoder.data.repository.RoomSocket
import com.igloo.blindpenguincoder.data.repository.TestHttp
import com.igloo.blindpenguincoder.data.repository.WatchRoomLink
import com.igloo.blindpenguincoder.data.repository.jsonResponse
import com.igloo.blindpenguincoder.data.repository.movieDetailsJson
import com.igloo.blindpenguincoder.data.repository.subtitleJson
import com.igloo.blindpenguincoder.data.repository.technicalDetailsJson
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.model.RoomNotice
import com.igloo.blindpenguincoder.playback.model.RoomPlayhead
import com.igloo.blindpenguincoder.playback.model.TransportCommand
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import io.ktor.http.HttpStatusCode
import java.io.EOFException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WatchRoomViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val maria = UserSummary(id = 2, name = "Maria", avatar = null)
    private val me = UserSummary(id = 1, name = "Jose", avatar = null)

    /**
     * Closing a connection's channel is the server hanging up, which the real client sees as EOF.
     */
    private class FakeRoomLink(var room: WatchRoomDetail) : WatchRoomLink {
        var join: ApiResult<Unit> = ApiResult.Success(Unit)
        val joinAnswers = ArrayDeque<ApiResult<Unit>>()
        var delete: ApiResult<Unit> = ApiResult.Success(Unit)
        var leave: ApiResult<Unit> = ApiResult.Success(Unit)
        var deleteGate: CompletableDeferred<Unit>? = null
        var updateGate: CompletableDeferred<Unit>? = null
        var leaveGate: CompletableDeferred<Unit>? = null
        var update: ApiResult<Unit> = ApiResult.Success(Unit)
        var settingsFailure: ApiResult.Failure? = null
        var settingsGate: CompletableDeferred<Unit>? = null
        var savedVersion = 2L
        var roomRead: ApiResult.Failure? = null
        val settingsSent = mutableListOf<UpdateWatchRoomSettingsRequest>()
        var invite: ApiResult<List<UserSummary>> = ApiResult.Success(emptyList())
        var inviteGate: CompletableDeferred<Unit>? = null
        var failSends = false
        var joins = 0
        var deletes = 0
        var leaves = 0
        var roomReads = 0
        val updates = mutableListOf<List<Long>>()
        val sent = mutableListOf<WatchRoomClientEvent>()
        var server: Channel<WatchRoomServerEvent>? = null

        override suspend fun watchRoom(id: Long): ApiResult<WatchRoomDetail> {
            roomReads += 1
            return roomRead ?: ApiResult.Success(room)
        }

        override suspend fun join(id: Long): ApiResult<Unit> {
            joins += 1
            return joinAnswers.removeFirstOrNull() ?: join
        }

        override suspend fun inviteUsers(): ApiResult<List<UserSummary>> {
            inviteGate?.await()
            return invite
        }

        override suspend fun updateMembers(id: Long, invitedUserIds: List<Long>): ApiResult<Unit> {
            updates += invitedUserIds
            updateGate?.await()
            return update
        }

        override suspend fun updateSettings(
            id: Long,
            settings: UpdateWatchRoomSettingsRequest,
        ): ApiResult<WatchRoomDetail> {
            settingsSent += settings
            settingsGate?.await()
            settingsFailure?.let { return it }
            room = room.withSettings(
                WatchRoomSettings(settings.mode, settings.audioTrack, settings.subtitleTrack, savedVersion),
            )
            return ApiResult.Success(room)
        }

        override suspend fun leave(id: Long): ApiResult<Unit> {
            leaves += 1
            leaveGate?.await()
            return leave
        }

        override suspend fun delete(id: Long): ApiResult<Unit> {
            deletes += 1
            deleteGate?.await()
            return delete
        }

        override suspend fun connect(id: Long, session: suspend (RoomSocket) -> Unit) {
            val channel = Channel<WatchRoomServerEvent>(Channel.UNLIMITED).also { server = it }
            session(
                object : RoomSocket {
                    override val events = channel.receiveAsFlow()

                    override suspend fun send(command: WatchRoomClientEvent) {
                        if (failSends) throw EOFException()
                        sent += command
                    }
                },
            )
            throw EOFException()
        }

        fun emit(event: WatchRoomServerEvent) = requireNotNull(server).trySend(event)

        fun hangUp() = requireNotNull(server).close()
    }

    private val gone = mutableListOf<Pair<Long, String?>>()
    private var technicalDetails: String? = technicalDetailsJson()

    private fun detail(isOwner: Boolean = true) = WatchRoomDetail(
        id = 7,
        movieId = 1,
        movieTitle = "Heat",
        moviePoster = "/heat.jpg",
        owner = if (isOwner) me else maria,
        members = listOf(me, maria),
        playbackMode = "remux",
        isOwner = isOwner,
        audioTrack = 0,
        subtitleTrack = null,
    )

    private fun test(
        link: FakeRoomLink = FakeRoomLink(detail()),
        block: suspend TestScope.(WatchRoomViewModel, FakeRoomLink) -> Unit,
    ) = runTest {
        val http = TestHttp(UnconfinedTestDispatcher(testScheduler)) { request ->
            when (request.url.encodedPath) {
                "/api/movies/details/1" -> jsonResponse(movieDetailsJson())
                "/api/movies/1/technical-details" -> technicalDetails?.let { jsonResponse(it) }
                    ?: jsonResponse("""{"error":true,"message":"movie not found"}""", HttpStatusCode.NotFound)
                else -> error("unexpected request to ${request.url.encodedPath}")
            }
        }
        val viewModel = WatchRoomViewModel(
            link = link,
            movies = http.movieRepository,
            serverUrl = http.serverUrl,
            selfId = me.id,
            onRoomGone = { id, notice -> gone += id to notice },
            clock = { testScheduler.currentTime },
        )
        try {
            viewModel.open(7)
            runCurrent()
            block(viewModel, link)
        } finally {
            // The reconnect loop runs for as long as the room is open.
            viewModel.leave()
        }
    }

    /** The link drops, and the first reconnect's one-second wait runs out. */
    private fun TestScope.reconnect(link: FakeRoomLink) {
        link.hangUp()
        runCurrent()
        advanceTimeBy(1_001)
    }

    private fun WatchRoomViewModel.leaveRoom() {
        requestLeave()
        confirmLeave()
    }

    private fun WatchRoomViewModel.closeRoom() {
        requestClose()
        confirmClose()
    }

    private val WatchRoomViewModel.pageMemberIds: List<Long>
        get() = (uiState.value.details as DetailsState.Loaded).value.members.map { it.id }

    private val WatchRoomViewModel.shownPage: WatchRoomPageUi
        get() = (uiState.value.details as DetailsState.Loaded).value

    private fun settingsChanged(
        mode: String = "remux",
        subtitleTrack: Long? = null,
        version: Long = 2,
    ) = WatchRoomServerEvent(
        type = WatchRoomEventType.SettingsChanged,
        playback = WatchRoomPlaybackState(paused = false, positionSec = 600.0),
        settings = WatchRoomSettings(mode, audioTrack = 0, subtitleTrack = subtitleTrack, version = version),
    )

    private suspend fun TestScope.watched(viewModel: WatchRoomViewModel): List<VideoPlayRequest> {
        val requests = mutableListOf<VideoPlayRequest>()
        val collector = backgroundScope.launch { viewModel.playRequests.collect { requests += it } }
        viewModel.watch()
        runCurrent()
        collector.cancel()
        return requests
    }

    @Test
    fun `opening loads the page and joins before connecting`() = test { viewModel, link ->
        val page = (viewModel.uiState.value.details as DetailsState.Loaded).value

        assertEquals("Heat", page.title)
        assertEquals(7L, page.playRequest.watchRoomId)
        assertEquals("video/x-matroska", page.playRequest.mimeType)
        assertEquals(1, link.joins)
        assertEquals(RoomConnection.Connecting, viewModel.uiState.value.sync.connection)
    }

    @Test
    fun `watch joins a playing room where it is now`() = test { viewModel, link ->
        link.emit(snapshot(paused = false, position = 600.0, connected = listOf(1, 2)))
        runCurrent()
        advanceTimeBy(5_000)

        val requests = watched(viewModel)

        assertEquals(605.0, requests.single().resumeAtSec!!, 0.01)
        assertTrue(viewModel.uiState.value.startPlaying)
        assertFalse(viewModel.uiState.value.startingAlone)
    }

    @Test
    fun `watch does not open at a seek that the room has not answered`() = test { viewModel, link ->
        link.emit(snapshot(paused = false, position = 600.0, connected = listOf(1, 2)))
        runCurrent()
        viewModel.onTransport(TransportCommand.SeekTo(3_600.0), 3_600.0)

        assertEquals(600.0, watched(viewModel).single().resumeAtSec!!, 0.01)
        advanceTimeBy(ROOM_SEEK_SETTLE_MS + 1)
        assertEquals(listOf(WatchRoomClientEvent(WatchRoomCommandType.Seek, 3_600.0)), link.sent)

        // Without a link there is no other place than this TV's.
        link.hangUp()
        runCurrent()
        viewModel.onTransport(TransportCommand.Pause, 700.0)
        assertEquals(700.0, watched(viewModel).single().resumeAtSec!!, 0.01)
    }

    @Test
    fun `a repaired player is where the room is until its viewer's own press is answered`() = test { viewModel, link ->
        link.emit(snapshot(paused = true, position = 600.0, connected = listOf(1, 2)))
        runCurrent()
        viewModel.onTransport(TransportCommand.Play, 600.0)
        viewModel.onTransport(TransportCommand.SeekTo(3_600.0), 3_600.0)

        viewModel.onPlayerRestarted()
        assertEquals(RoomPlayhead(true, 600.0, 0), viewModel.uiState.value.sync.playhead)

        advanceTimeBy(ROOM_SEEK_SETTLE_MS + 1)
        assertEquals(listOf(WatchRoomCommandType.Play, WatchRoomCommandType.Seek), link.sent.map { it.type })
        for (position in listOf(600.0, 3_600.0)) {
            val playback = WatchRoomPlaybackState(paused = false, positionSec = position)
            link.emit(WatchRoomServerEvent(type = WatchRoomEventType.PlaybackChanged, playback = playback))
        }
        runCurrent()
        assertEquals(3_600.0, viewModel.uiState.value.sync.playhead!!.positionSec, 0.0)
    }

    @Test
    fun `watch joins a paused room with others in it paused`() = test { viewModel, link ->
        link.emit(snapshot(paused = true, position = 600.0, connected = listOf(1, 2)))
        runCurrent()

        watched(viewModel)

        assertFalse(viewModel.uiState.value.startPlaying)
        assertTrue(link.sent.isEmpty())
    }

    @Test
    fun `alone in a paused room the first frame starts the room's clock`() = test { viewModel, link ->
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1)))
        runCurrent()

        val playing = watched(viewModel).single()
        val state = viewModel.uiState.value
        assertTrue(state.startPlaying)
        // Until that frame the player has no room to follow, so the paused room cannot pause it.
        assertNull(state.toPlayerRoom(playing, viewModel.actions()).playhead)

        viewModel.onPlaybackStarted(0.4)
        runCurrent()

        assertEquals(listOf(WatchRoomClientEvent(WatchRoomCommandType.Play, 0.4)), link.sent)
        assertEquals(
            RoomPlayhead(paused = false, positionSec = 0.4, atMs = testScheduler.currentTime),
            viewModel.uiState.value.toPlayerRoom(playing, viewModel.actions()).playhead,
        )
    }

    @Test
    fun `a repair before that first frame leaves the room paused`() = test { viewModel, link ->
        link.emit(snapshot(paused = true, position = 600.0, connected = listOf(1)))
        runCurrent()
        val playing = watched(viewModel).single()

        val failed = viewModel.uiState.value.toPlayerRoom(playing, viewModel.actions())
        assertEquals(RoomPlayhead(true, 600.0, 0), failed.confirmed)
        failed.onRestarted()

        assertEquals(failed.confirmed, viewModel.uiState.value.toPlayerRoom(playing, viewModel.actions()).playhead)
        viewModel.onPlaybackStarted(600.4)
        runCurrent()
        assertTrue(link.sent.isEmpty())
    }

    @Test
    fun `a repair while the link is down is where the room was, not where its viewer went`() = test { viewModel, link ->
        link.emit(snapshot(paused = false, position = 600.0, connected = listOf(1, 2)))
        runCurrent()
        val playing = watched(viewModel).single()
        link.hangUp()
        runCurrent()
        viewModel.onTransport(TransportCommand.Pause, 900.0)

        val failed = viewModel.uiState.value.toPlayerRoom(playing, viewModel.actions())
        assertEquals(900.0, failed.playhead!!.positionSec, 0.0)
        failed.onRestarted()

        assertEquals(failed.confirmed, viewModel.uiState.value.toPlayerRoom(playing, viewModel.actions()).playhead)
    }

    @Test
    fun `a player state that is behind knows that the room has gone elsewhere`() = test { viewModel, link ->
        fun move(position: Double) = WatchRoomServerEvent(
            WatchRoomEventType.PlaybackChanged,
            playback = WatchRoomPlaybackState(paused = true, positionSec = position),
        )
        link.emit(snapshot(paused = false, position = 100.0, connected = listOf(1, 2)))
        runCurrent()
        val shown = viewModel.uiState.value.toPlayerRoom(viewModel.shownPage.playRequest, viewModel.actions())
        fun hasLeft(position: Double) = shown.hasLeft(shown.followGeneration, position)
        assertFalse("that is the state it shows", hasLeft(5_000.0))

        link.emit(move(5_000.0))
        runCurrent()
        assertFalse("paused where this player is", hasLeft(5_000.0))
        link.emit(move(1_000.0))
        runCurrent()
        assertTrue(hasLeft(5_000.0))
    }

    @Test
    fun `a run of seeks goes to the room as one, and a pause sends it first`() = test { viewModel, link ->
        link.emit(snapshot(paused = false, position = 100.0, connected = listOf(1, 2)))
        runCurrent()

        viewModel.onTransport(TransportCommand.SeekTo(110.0), 110.0)
        viewModel.onTransport(TransportCommand.SeekTo(120.0), 120.0)
        viewModel.onTransport(TransportCommand.SeekTo(130.0), 130.0)
        runCurrent()
        assertTrue(link.sent.isEmpty())
        advanceTimeBy(ROOM_SEEK_SETTLE_MS + 1)
        assertEquals(listOf(WatchRoomClientEvent(WatchRoomCommandType.Seek, 130.0)), link.sent)

        viewModel.onTransport(TransportCommand.SeekTo(200.0), 200.0)
        viewModel.onTransport(TransportCommand.Pause, 200.0)
        runCurrent()
        assertEquals(
            listOf(
                WatchRoomClientEvent(WatchRoomCommandType.Seek, 130.0),
                WatchRoomClientEvent(WatchRoomCommandType.Seek, 200.0),
                WatchRoomClientEvent(WatchRoomCommandType.Pause, 200.0),
            ),
            link.sent,
        )
    }

    @Test
    fun `a held seek already stands as the room's place, so buffering cannot undo it`() = test { viewModel, link ->
        link.emit(snapshot(paused = false, position = 100.0, connected = listOf(1, 2)))
        runCurrent()
        val before = viewModel.uiState.value.sync

        viewModel.onTransport(TransportCommand.SeekTo(300.0), 300.0)
        runCurrent()

        val held = viewModel.uiState.value.sync
        assertEquals(RoomPlayhead(paused = false, positionSec = 300.0, atMs = testScheduler.currentTime), held.playhead)
        assertEquals("the player is already there", before.followGeneration, held.followGeneration)
        assertTrue("nothing to echo until it is sent", held.pendingEchoes.isEmpty())
        assertTrue(link.sent.isEmpty())
    }

    @Test
    fun `an answer to an earlier seek does not undo one that waits to be sent`() = test { viewModel, link ->
        fun playbackChanged(position: Double, window: Long, type: WatchRoomEventType = WatchRoomEventType.PlaybackChanged) =
            WatchRoomServerEvent(
                type = type,
                playback = WatchRoomPlaybackState(paused = false, positionSec = position),
                stream = WatchRoomStream(window, startSec = 0),
            )
        link.emit(snapshot(paused = false, position = 100.0, connected = listOf(1, 2)))
        runCurrent()
        viewModel.onTransport(TransportCommand.SeekTo(300.0), 300.0)
        advanceTimeBy(ROOM_SEEK_SETTLE_MS + 1)
        // Two more quick skips: the last one waits.
        viewModel.onTransport(TransportCommand.SeekTo(310.0), 310.0)
        viewModel.onTransport(TransportCommand.SeekTo(320.0), 320.0)
        val held = viewModel.uiState.value.sync

        link.emit(playbackChanged(300.0, window = 11))
        runCurrent()

        val afterAnswer = viewModel.uiState.value.sync
        assertEquals(320.0, afterAnswer.playhead!!.positionSec, 0.0)
        assertEquals(held.followGeneration, afterAnswer.followGeneration)
        // Nor does a window that moved by itself, before the seek is sent or answered.
        link.emit(playbackChanged(300.1, window = 12, type = WatchRoomEventType.StreamChanged))
        runCurrent()
        fun movedTo(positionSec: Double) = RoomPlayhead(paused = false, positionSec, atMs = testScheduler.currentTime)
        assertEquals(
            afterAnswer.copy(confirmed = afterAnswer.confirmed.copy(playhead = movedTo(300.1))),
            viewModel.uiState.value.sync,
        )

        advanceTimeBy(ROOM_SEEK_SETTLE_MS + 1)
        assertEquals(listOf(300.0, 320.0), link.sent.map { it.positionSec })
        val sent = viewModel.uiState.value.sync
        link.emit(playbackChanged(300.5, window = 12, type = WatchRoomEventType.StreamChanged))
        runCurrent()
        assertEquals(
            sent.copy(confirmed = sent.confirmed.copy(playhead = movedTo(300.5))),
            viewModel.uiState.value.sync,
        )
        link.emit(playbackChanged(320.0, window = 13))
        runCurrent()
        val settled = viewModel.uiState.value.sync
        assertEquals(320.0, settled.playhead!!.positionSec, 0.0)
        assertEquals(13L, settled.confirmed.stream?.window)
        assertEquals(held.followGeneration + 1, settled.followGeneration)
    }

    @Test
    fun `another member's command is followed while a seek waits, and the seek still goes out after it`() =
        test { viewModel, link ->
            link.emit(snapshot(paused = false, position = 100.0, connected = listOf(1, 2)))
            runCurrent()
            viewModel.onTransport(TransportCommand.SeekTo(320.0), 320.0)
            val held = viewModel.uiState.value.sync

            link.emit(
                WatchRoomServerEvent(
                    type = WatchRoomEventType.PlaybackChanged,
                    playback = WatchRoomPlaybackState(paused = true, positionSec = 900.0),
                ),
            )
            runCurrent()

            val followed = viewModel.uiState.value.sync
            assertEquals(RoomPlayhead(paused = true, positionSec = 900.0, atMs = testScheduler.currentTime), followed.playhead)
            assertEquals(held.followGeneration + 1, followed.followGeneration)
            advanceTimeBy(ROOM_SEEK_SETTLE_MS + 1)
            assertEquals(listOf(WatchRoomClientEvent(WatchRoomCommandType.Seek, 320.0)), link.sent)
        }

    @Test
    fun `a seek while the link is down stands at once and is never sent`() = test { viewModel, link ->
        link.emit(snapshot(paused = true, position = 100.0, connected = listOf(1, 2)))
        runCurrent()
        link.hangUp()
        runCurrent()
        assertEquals(RoomConnection.Reconnecting, viewModel.uiState.value.sync.connection)

        viewModel.onTransport(TransportCommand.SeekTo(300.0), 300.0)
        runCurrent()
        assertEquals(300.0, viewModel.uiState.value.sync.playhead!!.positionSec, 0.0)

        advanceTimeBy(ROOM_SEEK_SETTLE_MS + 1)
        assertEquals(300.0, viewModel.uiState.value.sync.playhead!!.positionSec, 0.0)
        assertTrue(link.sent.isEmpty())
    }

    @Test
    fun `a room that is no longer the user's is left with the web's words`() = test(
        FakeRoomLink(detail()).apply { join = ApiResult.Failure(AppError.Api("access denied", 403)) },
    ) { viewModel, _ ->
        assertEquals(listOf(7L to ROOM_UNAVAILABLE_NOTICE), gone)
        assertNull(viewModel.uiState.value.openRoomId)
    }

    @Test
    fun `a deleted room is left before its hang-up reads as a dropped link`() = test { viewModel, link ->
        link.emit(WatchRoomServerEvent(type = WatchRoomEventType.RoomDeleted))
        runCurrent()

        assertEquals(listOf(7L to "The watch room for Heat was closed."), gone)
        assertNull(viewModel.uiState.value.openRoomId)
        advanceTimeBy(20_000)
        assertEquals("no reconnect to a room that is gone", 1, link.joins)
    }

    @Test
    fun `a replaced file stops the room without a reconnect, and says why`() = test { viewModel, link ->
        link.emit(snapshot(paused = false, position = 600.0, connected = listOf(1, 2)))
        link.emit(WatchRoomServerEvent(type = WatchRoomEventType.MovieFileChanged))
        link.hangUp()
        runCurrent()

        val state = viewModel.uiState.value
        assertTrue(state.fileChanged)
        assertEquals(ROOM_FILE_CHANGED_NOTICE, state.notice)
        assertEquals("nobody is in it any more", emptyList<Long>(), state.sync.connectedUserIds)
        assertEquals("the room stays", 7L, state.openRoomId)
        assertTrue(gone.isEmpty())
        advanceTimeBy(60_000)
        viewModel.onBackground()
        viewModel.onForeground()
        runCurrent()
        assertEquals("only its viewer opens it again", 1, link.joins)
    }

    @Test
    fun `a room stopped for a replaced file opens again from the start, with the new file's tracks`() = test { viewModel, link ->
        link.emit(snapshot(paused = false, position = 600.0, connected = listOf(1, 2)))
        link.emit(WatchRoomServerEvent(type = WatchRoomEventType.MovieFileChanged))
        runCurrent()
        technicalDetails = technicalDetailsJson(subtitles = listOf(subtitleJson(id = 8), subtitleJson(id = 9)))
        val openIds = mutableListOf<Long?>()
        val collector = backgroundScope.launch { viewModel.uiState.collect { openIds += it.openRoomId } }

        viewModel.reopen()
        runCurrent()
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1)))
        runCurrent()
        collector.cancel()

        assertEquals("the room's screen stays", setOf<Long?>(7L), openIds.toSet())
        assertEquals(2, link.joins)
        assertFalse(viewModel.uiState.value.fileChanged)
        assertNull(viewModel.uiState.value.notice)
        assertTrue("the old position is not put back", link.sent.isEmpty())
        val request = watched(viewModel).single()
        assertNull(request.resumeAtSec)
        assertEquals(2, request.subtitleTracks.size)
    }

    @Test
    fun `settings open as the file is replaced list the new file's tracks, and saving them opens the room again`() =
        test { viewModel, link ->
            link.emit(snapshot(paused = false, position = 600.0, connected = listOf(1, 2)))
            viewModel.editSettings()
            runCurrent()
            technicalDetails = technicalDetailsJson(subtitles = listOf(subtitleJson(id = 8), subtitleJson(id = 9)))
            link.emit(WatchRoomServerEvent(type = WatchRoomEventType.MovieFileChanged))
            runCurrent()
            assertEquals("Off and two", 3, viewModel.uiState.value.editingSettings!!.settings.subtitleTracks.size)

            viewModel.selectSubtitle(9)
            viewModel.saveShownSettings()
            runCurrent()

            assertEquals(1L, link.settingsSent.single().subtitleTrack)
            assertEquals(2, link.joins)
            assertFalse(viewModel.uiState.value.fileChanged)
            assertNull(viewModel.uiState.value.editingSettings)
        }

    @Test
    fun `closing asks, then deletes and leaves`() = test { viewModel, link ->
        viewModel.requestClose()
        assertTrue(viewModel.uiState.value.confirmingClose)

        viewModel.confirmClose()
        runCurrent()

        assertEquals(1, link.deletes)
        assertEquals(listOf(7L to "The watch room for Heat was closed."), gone)
    }

    @Test
    fun `a close that fails stays in the room and says why`() = test(
        FakeRoomLink(detail()).apply { delete = ApiResult.Failure(AppError.Network) },
    ) { viewModel, _ ->
        viewModel.closeRoom()
        runCurrent()

        val state = viewModel.uiState.value
        assertTrue(gone.isEmpty())
        assertFalse(state.confirmingClose)
        assertFalse(state.closing)
        assertTrue(state.notice!!.startsWith("Couldn't close the room"))
    }

    @Test
    fun `the background takes the link down and the foreground brings it back`() = test { viewModel, link ->
        viewModel.onBackground()
        runCurrent()
        advanceTimeBy(60_000)
        assertEquals(1, link.joins)

        viewModel.onForeground()
        runCurrent()
        assertEquals(2, link.joins)
    }

    private val ana = UserSummary(id = 3, name = "Ana", avatar = null)

    @Test
    fun `a 401 on join stops the reconnect loop`() = test(
        FakeRoomLink(detail()).apply { join = ApiResult.Failure(AppError.Unauthorized) },
    ) { viewModel, link ->
        advanceTimeBy(60_000)

        assertEquals("the sign-in gate takes over", 1, link.joins)
        assertTrue(gone.isEmpty())
        assertEquals(7L, viewModel.uiState.value.openRoomId)
    }

    @Test
    fun `a join that fails for a moment is tried again, with the delay growing until a snapshot`() = test(
        FakeRoomLink(detail()).apply {
            joinAnswers += ApiResult.Failure(AppError.Network)
            joinAnswers += ApiResult.Failure(AppError.Api("bad gateway", 502))
        },
    ) { viewModel, link ->
        assertEquals(1, link.joins)
        advanceTimeBy(1_001)
        assertEquals(2, link.joins)
        // The second wait is twice the first.
        advanceTimeBy(1_500)
        assertEquals(2, link.joins)
        advanceTimeBy(501)
        assertEquals(3, link.joins)

        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1)))
        runCurrent()
        assertEquals(RoomConnection.Live, viewModel.uiState.value.sync.connection)
        // A snapshot resets the schedule: the next drop waits one second again.
        link.hangUp()
        runCurrent()
        assertEquals(RoomConnection.Reconnecting, viewModel.uiState.value.sync.connection)
        advanceTimeBy(1_001)
        assertEquals(4, link.joins)
    }

    @Test
    fun `another member's play takes over from a viewer starting the room alone`() = test { viewModel, link ->
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1)))
        runCurrent()
        watched(viewModel)
        assertTrue(viewModel.uiState.value.startingAlone)

        link.emit(
            WatchRoomServerEvent(
                type = WatchRoomEventType.PlaybackChanged,
                playback = WatchRoomPlaybackState(paused = false, positionSec = 30.0),
            ),
        )
        runCurrent()

        assertFalse(viewModel.uiState.value.startingAlone)
        viewModel.onPlaybackStarted(0.4)
        runCurrent()
        assertTrue("the first frame no longer starts the room", link.sent.isEmpty())
    }

    @Test
    fun `a send that fails on a dropping link is swallowed`() = test { viewModel, link ->
        link.emit(snapshot(paused = false, position = 100.0, connected = listOf(1, 2)))
        runCurrent()
        link.failSends = true

        viewModel.onTransport(TransportCommand.Pause, 100.0)
        runCurrent()

        assertTrue(link.sent.isEmpty())
        assertEquals(7L, viewModel.uiState.value.openRoomId)
    }

    @Test
    fun `a close that finds the room already gone leaves it`() = test(
        FakeRoomLink(detail()).apply { delete = ApiResult.Failure(AppError.Api("room not found", 404)) },
    ) { viewModel, _ ->
        viewModel.closeRoom()
        runCurrent()

        assertEquals(listOf(7L to "The watch room for Heat was closed."), gone)
        assertNull(viewModel.uiState.value.openRoomId)
    }

    @Test
    fun `a member change re-reads the page`() = test { viewModel, link ->
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1, 2)))
        runCurrent()
        val reads = link.roomReads
        link.room = detail().copy(members = listOf(me, ana))

        link.emit(WatchRoomServerEvent(type = WatchRoomEventType.MembersChanged, members = listOf(me, ana)))
        runCurrent()

        assertEquals(reads + 1, link.roomReads)
        assertEquals(listOf(1L, 3L), viewModel.pageMemberIds)
    }

    @Test
    fun `a reconnect re-reads the page, the first connection does not`() = test { viewModel, link ->
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1, 2)))
        runCurrent()
        val reads = link.roomReads

        link.room = detail().copy(members = listOf(me, ana))
        reconnect(link)
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1)))
        runCurrent()

        assertEquals(reads + 1, link.roomReads)
        assertEquals(listOf(1L, 3L), viewModel.pageMemberIds)
    }

    @Test
    fun `a revoked membership leaves the room without reconnecting`() = test(
        FakeRoomLink(detail(isOwner = false)),
    ) { viewModel, link ->
        link.emit(WatchRoomServerEvent(type = WatchRoomEventType.RoomAccessRevoked))
        runCurrent()

        assertEquals(listOf(7L to "You're no longer in the watch room for Heat."), gone)
        assertNull(viewModel.uiState.value.openRoomId)
        advanceTimeBy(20_000)
        assertEquals(1, link.joins)
    }

    @Test
    fun `an invitee leaves after confirming`() = test(FakeRoomLink(detail(isOwner = false))) { viewModel, link ->
        viewModel.requestLeave()
        assertTrue(viewModel.uiState.value.confirmingLeave)
        assertTrue(viewModel.uiState.value.dialogOpen)

        viewModel.confirmLeave()
        runCurrent()

        assertEquals(1, link.leaves)
        assertEquals(listOf(7L to "You left the watch room for Heat."), gone)
    }

    @Test
    fun `the leaver's own revoked event reads as leaving, not as a removal`() = test(
        FakeRoomLink(detail(isOwner = false)).apply { leaveGate = CompletableDeferred() },
    ) { viewModel, link ->
        viewModel.leaveRoom()
        runCurrent()

        // The server revokes the leaver's sockets before it answers the leave.
        link.emit(WatchRoomServerEvent(type = WatchRoomEventType.RoomAccessRevoked))
        runCurrent()
        link.leaveGate!!.complete(Unit)
        runCurrent()

        assertEquals(listOf(7L to "You left the watch room for Heat."), gone)
    }

    @Test
    fun `a leave that fails stays in the room and says why`() = test(
        FakeRoomLink(detail(isOwner = false)).apply { leave = ApiResult.Failure(AppError.Network) },
    ) { viewModel, _ ->
        viewModel.leaveRoom()
        runCurrent()

        val state = viewModel.uiState.value
        assertTrue(gone.isEmpty())
        assertFalse(state.confirmingLeave)
        assertFalse(state.leaving)
        assertTrue(state.notice!!.startsWith("Couldn't leave the room"))
    }

    @Test
    fun `a leave answered 403 means the room was already not this user's`() = test(
        FakeRoomLink(detail(isOwner = false)).apply { leave = ApiResult.Failure(AppError.Api("access denied", 403)) },
    ) { viewModel, link ->
        viewModel.leaveRoom()
        runCurrent()

        assertEquals(1, link.leaves)
        assertEquals(listOf(7L to "You left the watch room for Heat."), gone)
        assertNull(viewModel.uiState.value.openRoomId)
    }

    @Test
    fun `the owner edits invitees from the room's current ones`() = test(
        FakeRoomLink(detail()).apply { invite = ApiResult.Success(listOf(maria, ana)) },
    ) { viewModel, link ->
        viewModel.editInvitees()
        runCurrent()
        val editing = viewModel.uiState.value.editing!!
        assertEquals(setOf(2L), editing.selected)
        assertEquals(listOf(2L, 3L), (editing.people as IglooRailState.Loaded).items.map { it.id })
        assertFalse(editing.changed)

        viewModel.saveInvitees()
        runCurrent()
        assertTrue(link.updates.isEmpty())

        viewModel.toggleInvitee(2)
        viewModel.toggleInvitee(3)
        link.room = detail().copy(members = listOf(me, ana))
        val reads = link.roomReads
        viewModel.saveInvitees()
        runCurrent()

        assertEquals(listOf(listOf(3L)), link.updates)
        assertNull(viewModel.uiState.value.editing)
        assertEquals(reads + 1, link.roomReads)
        assertEquals(listOf(1L, 3L), viewModel.pageMemberIds)
    }

    @Test
    fun `an edit that fails closes the dialog and says why on the page`() = test(
        FakeRoomLink(detail()).apply {
            invite = ApiResult.Success(listOf(maria, ana))
            update = ApiResult.Failure(AppError.Network)
        },
    ) { viewModel, _ ->
        viewModel.editInvitees()
        runCurrent()
        viewModel.toggleInvitee(3)
        viewModel.saveInvitees()
        runCurrent()

        val state = viewModel.uiState.value
        assertNull(state.editing)
        assertTrue(state.notice!!.startsWith("Couldn't update the invitees"))
    }

    @Test
    fun `people that fail to load can be retried, and only the owner can edit`() = test(
        FakeRoomLink(detail()).apply { invite = ApiResult.Failure(AppError.Network) },
    ) { viewModel, link ->
        viewModel.editInvitees()
        runCurrent()
        assertTrue(viewModel.uiState.value.editing!!.people is IglooRailState.Error)

        link.invite = ApiResult.Success(listOf(maria))
        viewModel.retryInvitees()
        runCurrent()
        assertTrue(viewModel.uiState.value.editing!!.people is IglooRailState.Loaded)

        viewModel.dismissEdit()
        assertNull(viewModel.uiState.value.editing)
    }

    @Test
    fun `an invitee cannot open Edit invitees`() = test(FakeRoomLink(detail(isOwner = false))) { viewModel, _ ->
        viewModel.editInvitees()
        assertNull(viewModel.uiState.value.editing)
    }

    @Test
    fun `back from the background the room is re-read`() = test { viewModel, link ->
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1, 2)))
        runCurrent()
        val reads = link.roomReads

        viewModel.onBackground()
        runCurrent()
        link.room = detail().copy(members = listOf(me, ana))
        viewModel.onForeground()
        runCurrent()
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1)))
        runCurrent()

        assertEquals(reads + 1, link.roomReads)
        assertEquals(listOf(1L, 3L), viewModel.pageMemberIds)
    }

    @Test
    fun `the people still load when the app goes to the background meanwhile`() = test(
        FakeRoomLink(detail()).apply {
            invite = ApiResult.Success(listOf(maria, ana))
            inviteGate = CompletableDeferred()
        },
    ) { viewModel, link ->
        viewModel.editInvitees()
        runCurrent()
        viewModel.onBackground()
        runCurrent()
        link.inviteGate!!.complete(Unit)
        runCurrent()
        viewModel.onForeground()
        runCurrent()

        val people = viewModel.uiState.value.editing!!.people
        assertEquals(listOf(2L, 3L), (people as IglooRailState.Loaded).items.map { it.id })
    }

    @Test
    fun `an invitee who leaves while Edit invitees is open is not saved back`() = test(
        FakeRoomLink(detail().copy(members = listOf(me, maria, ana))).apply {
            invite = ApiResult.Success(listOf(maria, ana))
        },
    ) { viewModel, link ->
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1)))
        runCurrent()
        viewModel.editInvitees()
        runCurrent()
        assertEquals(setOf(2L, 3L), viewModel.uiState.value.editing!!.selected)

        link.room = detail().copy(members = listOf(me, ana))
        link.emit(WatchRoomServerEvent(type = WatchRoomEventType.MembersChanged, members = listOf(me, ana)))
        runCurrent()

        val editing = viewModel.uiState.value.editing!!
        assertEquals(setOf(3L), editing.initial)
        assertEquals(setOf(3L), editing.selected)
        assertFalse(editing.changed)
    }

    @Test
    fun `a reconnect refused while this viewer's leave is out reads as leaving`() = test(
        FakeRoomLink(detail(isOwner = false)).apply { leaveGate = CompletableDeferred() },
    ) { viewModel, link ->
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1, 2)))
        runCurrent()
        viewModel.leaveRoom()
        runCurrent()

        link.join = ApiResult.Failure(AppError.Api("access denied", 403))
        reconnect(link)

        assertEquals(listOf(7L to "You left the watch room for Heat."), gone)
        link.leaveGate!!.complete(Unit)
        runCurrent()
    }

    @Test
    fun `a leave answered 404 says the room was closed`() = test(
        FakeRoomLink(detail(isOwner = false)).apply { leave = ApiResult.Failure(AppError.Api("room not found", 404)) },
    ) { viewModel, _ ->
        viewModel.leaveRoom()
        runCurrent()

        assertEquals(listOf(7L to "The watch room for Heat was closed."), gone)
    }

    @Test
    fun `someone invited elsewhere while Edit invitees is open is kept by a save`() = test(
        FakeRoomLink(detail()).apply { invite = ApiResult.Success(listOf(maria, ana)) },
    ) { viewModel, link ->
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1)))
        runCurrent()
        viewModel.editInvitees()
        runCurrent()
        assertEquals(setOf(2L), viewModel.uiState.value.editing!!.selected)

        link.room = detail().copy(members = listOf(me, maria, ana))
        link.emit(WatchRoomServerEvent(type = WatchRoomEventType.MembersChanged, members = listOf(me, maria, ana)))
        runCurrent()

        val editing = viewModel.uiState.value.editing!!
        assertEquals(setOf(2L, 3L), editing.initial)
        assertEquals(setOf(2L, 3L), editing.selected)
        assertFalse(editing.changed)
    }

    @Test
    fun `a guest who left while the TV slept drops out of an open Edit invitees`() = test(
        FakeRoomLink(detail().copy(members = listOf(me, maria, ana))).apply {
            invite = ApiResult.Success(listOf(maria, ana))
        },
    ) { viewModel, link ->
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1)))
        runCurrent()
        viewModel.editInvitees()
        runCurrent()
        viewModel.toggleInvitee(3)
        assertEquals(setOf(2L), viewModel.uiState.value.editing!!.selected)

        viewModel.onBackground()
        runCurrent()
        link.room = detail().copy(members = listOf(me, ana))
        viewModel.onForeground()
        runCurrent()
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1)))
        runCurrent()

        val editing = viewModel.uiState.value.editing!!
        assertEquals(setOf(3L), editing.initial)
        assertEquals(emptySet<Long>(), editing.selected)
    }

    // §9.3: Back stays live while the request is out; it hides the question, the work runs on.
    @Test
    fun `Back hides a close in flight, which still ends the room`() = test(
        FakeRoomLink(detail()).apply { deleteGate = CompletableDeferred() },
    ) { viewModel, link ->
        viewModel.closeRoom()
        runCurrent()

        viewModel.dismissClose()
        assertFalse(viewModel.uiState.value.dialogOpen)
        assertTrue(viewModel.uiState.value.closing)
        viewModel.requestClose()
        assertFalse("Close room cannot ask again while one is out", viewModel.uiState.value.confirmingClose)

        link.deleteGate!!.complete(Unit)
        runCurrent()
        assertEquals(listOf(7L to "The watch room for Heat was closed."), gone)
    }

    @Test
    fun `Back hides a save in flight, and Edit invitees waits for its answer`() = test(
        FakeRoomLink(detail()).apply {
            invite = ApiResult.Success(listOf(maria, ana))
            updateGate = CompletableDeferred()
        },
    ) { viewModel, link ->
        viewModel.editInvitees()
        runCurrent()
        viewModel.toggleInvitee(3)
        viewModel.saveInvitees()
        runCurrent()

        viewModel.dismissEdit()
        assertNull(viewModel.uiState.value.editing)
        viewModel.editInvitees()
        assertNull("no new dialog from the old list", viewModel.uiState.value.editing)

        link.updateGate!!.complete(Unit)
        runCurrent()
        assertEquals(listOf(listOf(2L, 3L)), link.updates)
        viewModel.editInvitees()
        runCurrent()
        assertTrue(viewModel.uiState.value.editing != null)
    }

    @Test
    fun `a close failure for a room already left does not touch the next one`() = test(
        FakeRoomLink(detail()).apply {
            delete = ApiResult.Failure(AppError.Network)
            deleteGate = CompletableDeferred()
        },
    ) { viewModel, link ->
        viewModel.closeRoom()
        runCurrent()
        link.emit(WatchRoomServerEvent(type = WatchRoomEventType.RoomAccessRevoked))
        runCurrent()

        link.room = detail().copy(id = 8)
        viewModel.open(8)
        runCurrent()
        link.deleteGate!!.complete(Unit)
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(8L, state.openRoomId)
        assertNull(state.notice)
        assertFalse(state.closing)
    }

    @Test
    fun `a reconnect that finds the room playing ends a lone start`() = test { viewModel, link ->
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1)))
        runCurrent()
        watched(viewModel)
        assertTrue(viewModel.uiState.value.startingAlone)

        reconnect(link)
        link.emit(snapshot(paused = false, position = 300.0, connected = listOf(1, 2)))
        runCurrent()

        assertFalse(viewModel.uiState.value.startingAlone)
        viewModel.onPlaybackStarted(0.4)
        runCurrent()
        assertTrue("the first frame must not pull the room back", link.sent.isEmpty())
    }

    @Test
    fun `a reconnect to a room still paused and empty keeps the lone start`() = test { viewModel, link ->
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1)))
        runCurrent()
        watched(viewModel)

        reconnect(link)
        link.emit(snapshot(paused = true, position = 0.0, connected = listOf(1)))
        runCurrent()

        assertTrue(viewModel.uiState.value.startingAlone)
    }

    @Test
    fun `the owner's save sends the whole choice`() = test { viewModel, link ->
        viewModel.editSettings()
        val opened = viewModel.uiState.value.editingSettings!!.settings
        assertEquals(PlaybackMode.Remux, opened.selectedMode)
        assertNull(opened.selectedSubtitleId)

        viewModel.selectMode(PlaybackMode.P1080Mbps8)
        viewModel.selectSubtitle(1)
        runCurrent()
        assertTrue("nothing leaves the TV before Save", link.settingsSent.isEmpty())
        viewModel.saveShownSettings()
        runCurrent()

        assertEquals(
            listOf(UpdateWatchRoomSettingsRequest("1080p_8mbps", audioTrack = 0, subtitleTrack = 0)),
            link.settingsSent,
        )
        assertNull(viewModel.uiState.value.editingSettings)
    }

    @Test
    fun `one save is read once, whether its event or its answer comes first`() {
        for (eventFirst in listOf(true, false)) {
            test(FakeRoomLink(detail()).apply { settingsGate = CompletableDeferred() }) { viewModel, link ->
                link.emit(snapshot(paused = false, position = 600.0, connected = listOf(1, 2)))
                viewModel.editSettings()
                viewModel.selectMode(PlaybackMode.P1080Mbps8)
                viewModel.saveShownSettings()
                runCurrent()
                val reads = link.roomReads
                val arrivals = listOf(
                    { link.emit(settingsChanged(mode = "1080p_8mbps")) },
                    { link.settingsGate!!.complete(Unit); Unit },
                )
                for (arrive in if (eventFirst) arrivals else arrivals.reversed()) {
                    arrive()
                    runCurrent()
                }

                assertEquals("event first: $eventFirst", reads + 1, link.roomReads)
            }
        }
    }

    @Test
    fun `the answer to a save stands without an event or another read`() = test { viewModel, link ->
        viewModel.editSettings()
        viewModel.selectMode(PlaybackMode.P1080Mbps8)
        runCurrent()
        link.roomRead = ApiResult.Failure(AppError.Network)
        viewModel.saveShownSettings()
        runCurrent()

        assertEquals("Quality changed to 1080p — best quality", viewModel.uiState.value.sync.notice?.text)
        viewModel.editSettings()
        assertEquals(PlaybackMode.P1080Mbps8, viewModel.uiState.value.editingSettings!!.settings.selectedMode)
    }

    @Test
    fun `the settings of a replaced file are chosen from its own tracks`() = test { viewModel, link ->
        technicalDetails = technicalDetailsJson(subtitles = listOf(subtitleJson(id = 8), subtitleJson(id = 9)))
        viewModel.editSettings()
        runCurrent()
        assertEquals(
            listOf(null, 8L, 9L),
            viewModel.uiState.value.editingSettings!!.settings.subtitleTracks.map { it.id },
        )

        viewModel.selectSubtitle(9)
        viewModel.saveShownSettings()
        runCurrent()
        assertEquals(1L, link.settingsSent.single().subtitleTrack)
    }

    @Test
    fun `refused settings close the dialog, say why and change nothing`() = test(
        FakeRoomLink(detail()).apply { settingsFailure = ApiResult.Failure(AppError.Api("invalid audio track", 400)) },
    ) { viewModel, _ ->
        val before = viewModel.shownPage
        viewModel.editSettings()
        viewModel.selectMode(PlaybackMode.P1080Mbps8)
        viewModel.saveShownSettings()
        runCurrent()

        val state = viewModel.uiState.value
        assertNull(state.editingSettings)
        assertEquals("Couldn't change the room's settings: invalid audio track", state.notice)
        assertEquals(before, viewModel.shownPage)
    }

    @Test
    fun `a server without the route says so and keeps the room`() = test(
        FakeRoomLink(detail()).apply { settingsFailure = ApiResult.Failure(AppError.Api("not found", 404)) },
    ) { viewModel, _ ->
        viewModel.editSettings()
        viewModel.saveShownSettings()
        runCurrent()

        assertEquals(ROOM_SETTINGS_UNSUPPORTED_NOTICE, viewModel.uiState.value.notice)
        assertNull(viewModel.uiState.value.editingSettings)
        assertTrue(gone.isEmpty())
    }

    @Test
    fun `settings for a room closed meanwhile leave it`() = test(
        FakeRoomLink(detail()).apply { settingsFailure = ApiResult.Failure(AppError.Api("not found", 404)) },
    ) { viewModel, link ->
        viewModel.editSettings()
        link.roomRead = ApiResult.Failure(AppError.Api("access denied", 403))
        viewModel.saveShownSettings()
        runCurrent()

        assertEquals(listOf(7L to "The watch room for Heat was closed."), gone)
    }

    @Test
    fun `an invitee cannot open the room's settings`() = test(FakeRoomLink(detail(isOwner = false))) { viewModel, _ ->
        viewModel.editSettings()
        assertNull(viewModel.uiState.value.editingSettings)
    }

    @Test
    fun `Back hides a settings save in flight, and the dialog waits for its answer`() = test(
        FakeRoomLink(detail()).apply { settingsGate = CompletableDeferred() },
    ) { viewModel, link ->
        viewModel.editSettings()
        viewModel.saveShownSettings()
        runCurrent()
        viewModel.dismissSettings()
        viewModel.editSettings()
        assertNull("no new dialog from the old settings", viewModel.uiState.value.editingSettings)

        link.settingsGate!!.complete(Unit)
        runCurrent()
        viewModel.editSettings()
        assertTrue(viewModel.uiState.value.editingSettings != null)
    }

    @Test
    fun `a settings change reaches the page, the next Watch and the ear at once`() = test { viewModel, link ->
        link.emit(snapshot(paused = false, position = 600.0, connected = listOf(1, 2)))
        runCurrent()
        val before = viewModel.shownPage
        // The re-read that follows cannot help: the event has to be enough.
        link.roomRead = ApiResult.Failure(AppError.Network)

        link.emit(settingsChanged(mode = "1080p_8mbps", subtitleTrack = 0))
        runCurrent()

        val page = viewModel.shownPage
        assertTrue(page.settingsLine, page.settingsLine.startsWith("1080p — best quality"))
        assertEquals(PlaybackMode.P1080Mbps8, watched(viewModel).single().mode)
        // An open player hears it too, over the request it was opened with.
        val playerRoom = viewModel.uiState.value.toPlayerRoom(before.playRequest, viewModel.actions())
        assertEquals(PlaybackMode.P1080Mbps8 to 0, playerRoom.request.mode to playerRoom.request.subtitleTypeIndex)
        assertEquals(2L, playerRoom.settingsVersion)
        assertEquals(
            "Quality changed to 1080p — best quality. Subtitles changed to English",
            viewModel.uiState.value.sync.notice?.text,
        )
    }

    @Test
    fun `a settings change missed while the link was down is caught up on reconnect`() = test { viewModel, link ->
        link.emit(snapshot(paused = false, position = 600.0, connected = listOf(1, 2)))
        runCurrent()
        val missed = settingsChanged(subtitleTrack = 0).settings!!
        link.room = detail().withSettings(missed)
        reconnect(link)
        link.emit(snapshot(paused = false, position = 601.0, connected = listOf(1, 2), settings = missed))
        runCurrent()

        assertEquals(0, viewModel.shownPage.playRequest.subtitleTypeIndex)
        // Once, though both the read and the snapshot bring it.
        assertEquals(RoomNotice("Subtitles changed to English", id = 1), viewModel.uiState.value.sync.notice)
    }

    @Test
    fun `what the room answers counts also when its movie's tracks cannot be read`() = test { viewModel, link ->
        link.emit(snapshot(paused = false, position = 600.0, connected = listOf(1, 2)))
        runCurrent()
        val opened = viewModel.shownPage.playRequest
        link.room = detail().withSettings(settingsChanged(subtitleTrack = 0).settings!!)
        technicalDetails = null
        reconnect(link)
        // From a server that puts no settings in it.
        link.emit(snapshot(paused = false, position = 601.0, connected = listOf(1, 2)))
        runCurrent()

        val played = viewModel.uiState.value.toPlayerRoom(opened, viewModel.actions()).playback
        assertEquals(2L to 0, played.settingsVersion to played.subtitleTypeIndex)
    }

    @Test
    fun `a settings change made before the first snapshot is caught up with it`() = test { viewModel, link ->
        link.roomRead = ApiResult.Failure(AppError.Network)
        val missed = settingsChanged(subtitleTrack = 0).settings!!
        link.emit(snapshot(paused = false, position = 600.0, connected = listOf(1, 2), settings = missed))
        runCurrent()

        assertEquals(0, viewModel.shownPage.playRequest.subtitleTypeIndex)
    }

    @Test
    fun `the player gets the server's subtitle number whatever the last read said`() {
        fun assertPlayed(roomRead: ApiResult.Failure?) = test(
            FakeRoomLink(detail()).apply { this.roomRead = roomRead },
        ) { viewModel, link ->
            val opened = VideoPlayRequest(
                media = PlaybackMediaRef.Movie(1),
                title = "Heat",
                posterUrl = null,
                mimeType = "video/x-matroska",
                mode = PlaybackMode.Remux,
                audioTypeIndex = null,
                subtitleTypeIndex = 1,
                resumeAtSec = null,
                durationSec = null,
                watchRoomId = 7,
            )
            if (roomRead != null) {
                val unknown = viewModel.uiState.value.toPlayerRoom(opened, viewModel.actions()).playback
                assertNull("no subtitles before the room has said which", unknown.subtitleTypeIndex)
            }
            // From here on no read succeeds: the file was replaced and these tracks are the old ones.
            link.roomRead = ApiResult.Failure(AppError.Network)
            link.emit(snapshot(paused = false, position = 600.0, connected = listOf(1, 2)))
            link.emit(settingsChanged(mode = "720p_3mbps", subtitleTrack = 9))
            runCurrent()

            val played = viewModel.uiState.value.toPlayerRoom(opened, viewModel.actions()).playback
            assertEquals(PlaybackMode.P720Mbps3 to 9, played.mode to played.subtitleTypeIndex)
        }
        assertPlayed(roomRead = null)
        // Restarted into the player, without a page to go by.
        assertPlayed(roomRead = ApiResult.Failure(AppError.Network))
    }

    @Test
    fun `the repair of a replaced file is announced with the new file's tracks`() = test { viewModel, link ->
        link.emit(snapshot(paused = false, position = 600.0, connected = listOf(1, 2)))
        runCurrent()
        technicalDetails = technicalDetailsJson(
            subtitles = listOf(subtitleJson(id = 8, language = "fra"), subtitleJson(id = 9, language = "spa")),
        )
        link.room = detail().copy(subtitleTrack = 1, settingsVersion = 2)

        link.emit(settingsChanged(subtitleTrack = 1))
        runCurrent()

        assertEquals("Subtitles changed to Spanish", viewModel.uiState.value.sync.notice?.text)
    }

    @Test
    fun `a press on Save counts for the choices on screen, not for those of a file read since`() = test { viewModel, link ->
        viewModel.editSettings()
        val shown = viewModel.uiState.value.editingSettings!!.settings
        viewModel.dismissSettings()
        technicalDetails = technicalDetailsJson(subtitles = listOf(subtitleJson(id = 8), subtitleJson(id = 9)))
        viewModel.editSettings()
        runCurrent()
        assertEquals("the new file's tracks", 3, viewModel.uiState.value.editingSettings!!.settings.subtitleTracks.size)

        viewModel.saveSettings(shown)
        runCurrent()
        assertTrue(link.settingsSent.isEmpty())

        viewModel.saveShownSettings()
        runCurrent()
        assertEquals(1, link.settingsSent.size)
    }

    @Test
    fun `a save's answer counts by its version, not by when it comes`() {
        for ((saved, shown) in listOf(2L to PlaybackMode.P720Mbps3, 4L to PlaybackMode.P1080Mbps8)) {
            test(FakeRoomLink(detail()).apply { settingsGate = CompletableDeferred() }) { viewModel, link ->
                link.savedVersion = saved
                link.emit(snapshot(paused = false, position = 600.0, connected = listOf(1, 2)))
                viewModel.editSettings()
                viewModel.selectMode(PlaybackMode.P1080Mbps8)
                viewModel.saveShownSettings()
                runCurrent()
                // The owner's other device saves too, and its event outruns the answer.
                link.roomRead = ApiResult.Failure(AppError.Network)
                link.emit(settingsChanged(mode = "720p_3mbps", version = 3))
                link.settingsGate!!.complete(Unit)
                runCurrent()

                assertEquals("saved as $saved", shown, viewModel.shownPage.playRequest.mode)
            }
        }
    }

    @Test
    fun `a repair that changes nothing by name reaches the player without a notice`() = test { viewModel, link ->
        link.emit(snapshot(paused = false, position = 600.0, connected = listOf(1, 2)))
        runCurrent()
        val opened = viewModel.shownPage.playRequest

        link.emit(settingsChanged())
        runCurrent()

        assertEquals(2L, viewModel.uiState.value.toPlayerRoom(opened, viewModel.actions()).settingsVersion)
        assertNull(viewModel.uiState.value.sync.notice)
    }
}

private fun WatchRoomViewModel.saveShownSettings() = saveSettings(uiState.value.editingSettings!!.settings)
