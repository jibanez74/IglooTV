package com.igloo.blindpenguincoder.feature.watchrooms

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.core.network.withServerAddress
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.data.model.MovieTechnicalDetailsData
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.model.WatchRoomClientEvent
import com.igloo.blindpenguincoder.data.model.WatchRoomCommandType
import com.igloo.blindpenguincoder.data.model.WatchRoomDetail
import com.igloo.blindpenguincoder.data.model.WatchRoomEventType
import com.igloo.blindpenguincoder.data.model.WatchRoomSettings
import com.igloo.blindpenguincoder.data.repository.MovieRepository
import com.igloo.blindpenguincoder.data.repository.RoomSocket
import com.igloo.blindpenguincoder.data.repository.WatchRoomLink
import com.igloo.blindpenguincoder.feature.auth.toFailureNotice
import com.igloo.blindpenguincoder.feature.movies.PlaybackSettingsUi
import com.igloo.blindpenguincoder.feature.movies.roomPlaybackSettings
import com.igloo.blindpenguincoder.feature.player.PlayerRoom
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.ReadOnlyDetailsLoader
import com.igloo.blindpenguincoder.feature.shared.map
import com.igloo.blindpenguincoder.playback.model.RoomPlayhead
import com.igloo.blindpenguincoder.playback.model.TransportCommand
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import com.igloo.blindpenguincoder.playback.model.followRoom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class WatchRoomUiState(
    val openRoomId: Long? = null,
    val details: DetailsState<WatchRoomPageUi> = DetailsState.Loading,
    val sync: WatchRoomSync,
    // Decided at the Watch press.
    val startPlaying: Boolean = false,
    // The room's clock starts at this player's first frame, not at the press.
    val startingAlone: Boolean = false,
    val confirmingClose: Boolean = false,
    val closing: Boolean = false,
    val confirmingLeave: Boolean = false,
    val leaving: Boolean = false,
    val editing: EditInviteesUi? = null,
    val editingSettings: EditRoomSettingsUi? = null,
    // The movie's file was replaced, which stopped the room until [WatchRoomActions.onReopen].
    val fileChanged: Boolean = false,
    val notice: String? = null,
) {
    val dialogOpen: Boolean get() = confirmingClose || confirmingLeave || editing != null || editingSettings != null

    /** Where the player has to be; null while it is the one to start the room. */
    val followedPlayhead: RoomPlayhead? get() = sync.playhead.takeUnless { startingAlone }
}

data class EditInviteesUi(
    val people: IglooRailState<RoomMemberUi> = IglooRailState.Loading,
    val selected: Set<Long>,
    // Save is inert until the checks differ.
    val initial: Set<Long>,
    val saving: Boolean = false,
) {
    val changed: Boolean get() = selected != initial
}

data class WatchRoomActions(
    val onWatch: () -> Unit,
    val onReopen: () -> Unit,
    val onRetry: () -> Unit,
    val onRequestClose: () -> Unit,
    val onDismissClose: () -> Unit,
    val onConfirmClose: () -> Unit,
    val onRequestLeave: () -> Unit,
    val onDismissLeave: () -> Unit,
    val onConfirmLeave: () -> Unit,
    val onEditInvitees: () -> Unit,
    val onToggleInvitee: (userId: Long) -> Unit,
    val onSaveInvitees: () -> Unit,
    val onRetryInvitees: () -> Unit,
    val onDismissEdit: () -> Unit,
    val onEditSettings: () -> Unit,
    val onSelectRoomMode: (PlaybackMode) -> Unit,
    val onSelectRoomAudio: (streamId: Long) -> Unit,
    val onSelectRoomSubtitle: (streamId: Long?) -> Unit,
    val onSaveSettings: (PlaybackSettingsUi) -> Unit,
    val onDismissSettings: () -> Unit,
    val onForeground: () -> Unit,
    val onBackground: () -> Unit,
    val onTransport: (command: TransportCommand, positionSec: Double) -> Unit,
    val onPlaybackStarted: (positionSec: Double) -> Unit,
    val onPlayerRepaired: () -> Unit,
    val hasLeft: (seenGeneration: Long, positionSec: Double) -> Boolean,
    val clock: () -> Long,
)

// §11.10.1. The link reconnects on the web's schedule while open and foregrounded; the background
// disconnects, as the web's page hide does.
class WatchRoomViewModel(
    private val link: WatchRoomLink,
    private val movies: MovieRepository,
    private val serverUrl: ServerUrlProvider,
    private val selfId: Long,
    private val onRoomGone: (roomId: Long, notice: String) -> Unit,
    val clock: () -> Long,
) : ViewModel() {

    private val loader = ReadOnlyDetailsLoader(
        scope = viewModelScope,
        createState = { id: Long? -> PageState(id) },
        openId = PageState::id,
        details = PageState::details,
        withDetails = { state, details -> state.copy(details = details) },
        fetch = { id ->
            fetchSource(id).also { if (it is ApiResult.Failure) source?.technical?.let(::announceSettings) }
        },
        toUi = { it },
    )
    private val room = MutableStateFlow(WatchRoomUiState(sync = WatchRoomSync(selfId)))

    val uiState: StateFlow<WatchRoomUiState> = combine(room, loader.uiState) { room, page ->
        room.copy(openRoomId = page.id, details = page.details.map { it.toPageUi(room.sync.confirmed.settings) })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, room.value)

    init {
        viewModelScope.launch {
            loader.uiState.collect { state ->
                val loaded = (state.details as? DetailsState.Loaded)?.value ?: return@collect
                followMembers(loaded.room.owner.id, loaded.room.members.map { it.id }.toSet())
                announceSettings(loaded.technical)
                followTracks(loaded.technical)
            }
        }
    }

    private val playRequestChannel = Channel<VideoPlayRequest>(Channel.CONFLATED)

    val playRequests: Flow<VideoPlayRequest> = playRequestChannel.receiveAsFlow()

    private var connectJob: Job? = null
    private var inviteesJob: Job? = null
    private var savingInvitees = false
    private var savingSettings = false
    // The tracks the settings dialog lists: what is saved is what its rows say.
    private var settingsTracks: MovieTechnicalDetailsData? = null
    private var announcedSettings: WatchRoomSettings? = null
    // After a drop or a return from the background, the next snapshot is a reconnect: re-read.
    private var roomSeen = false
    private var socket: RoomSocket? = null
    private val sendLock = Mutex()
    private var heldSeekJob: Job? = null
    private var foreground = true

    private val openId: Long? get() = loader.uiState.value.id

    private val source: WatchRoomSource? get() = (loader.uiState.value.details as? DetailsState.Loaded)?.value

    private val page: WatchRoomPageUi? get() = source?.toPageUi(room.value.sync.confirmed.settings)

    fun open(roomId: Long) {
        reset()
        roomSeen = false
        loader.open(roomId)
        if (foreground) connect(roomId)
    }

    // Not through [leave], after which the host would close the room's screen.
    fun reopen() {
        openId?.let(::open)
    }

    // The socket closing is how the others learn this viewer left.
    fun leave() {
        reset()
        loader.close()
    }

    private fun reset() {
        inviteesJob?.cancel()
        disconnect()
        announcedSettings = null
        room.value = WatchRoomUiState(sync = WatchRoomSync(selfId))
    }

    fun retry() = loader.retry()

    fun onForeground() {
        foreground = true
        val id = openId ?: return
        if (connectJob?.isActive != true && !room.value.fileChanged) connect(id)
    }

    fun onBackground() {
        foreground = false
        disconnect()
    }

    // A paused room with others is joined paused so this press doesn't start it for everyone.
    fun watch() {
        val page = page ?: return
        val sync = room.value.sync.withoutOwn()
        val playhead = sync.playhead ?: return
        val startingAlone = sync.pausedAlone
        room.update {
            it.copy(sync = sync, startPlaying = !playhead.paused || startingAlone, startingAlone = startingAlone)
        }
        playRequestChannel.trySend(
            page.playRequest.copy(resumeAtSec = playhead.positionAt(clock()).takeIf { it > 0.0 }),
        )
    }

    // A run of seeks goes out as one once it settles, so the others aren't dragged through every
    // step.
    fun onTransport(command: TransportCommand, positionSec: Double) {
        if (command is TransportCommand.SeekTo) {
            room.update { it.copy(sync = it.sync.onSeekHeld(positionSec, clock())) }
            heldSeekJob?.cancel()
            heldSeekJob = viewModelScope.launch {
                delay(ROOM_SEEK_SETTLE_MS)
                sendHeldSeek()
            }
            return
        }
        sendHeldSeek()
        send(if (command == TransportCommand.Play) WatchRoomCommandType.Play else WatchRoomCommandType.Pause, positionSec)
    }

    fun onPlaybackStarted(positionSec: Double) {
        if (!room.value.startingAlone) return
        room.update { it.copy(startingAlone = false) }
        send(WatchRoomCommandType.Play, positionSec)
    }

    fun onPlayerRepaired() = room.update { it.copy(sync = it.sync.copy(own = null), startingAlone = false) }

    fun hasLeft(seenGeneration: Long, positionSec: Double): Boolean {
        val state = room.value
        val playhead = state.followedPlayhead ?: return false
        return state.sync.followGeneration != seenGeneration &&
            followRoom(positionSec, playhead, clock()).seekToSec != null
    }

    fun requestClose() {
        if (room.value.closing) return
        room.update { it.copy(confirmingClose = true, notice = null) }
    }

    // §9.3: pending outlives the modal; the request runs on.
    fun dismissClose() {
        room.update { it.copy(confirmingClose = false) }
    }

    fun confirmClose() {
        val id = openId ?: return
        if (room.value.closing) return
        room.update { it.copy(closing = true) }
        viewModelScope.launch {
            when (val result = link.delete(id)) {
                is ApiResult.Success -> roomGone(id, closedNotice())
                // Already gone (movie deleted, or closed on another device): the same end.
                is ApiResult.Failure if result.error.isNotFound() -> roomGone(id, closedNotice())
                // A failure for a room already left (and another opened) is not this page's news.
                is ApiResult.Failure -> if (openId == id) {
                    room.update {
                        it.copy(
                            closing = false,
                            confirmingClose = false,
                            notice = result.error.toFailureNotice("close the room"),
                        )
                    }
                }
            }
        }
    }

    fun requestLeave() {
        if (room.value.leaving) return
        room.update { it.copy(confirmingLeave = true, notice = null) }
    }

    fun dismissLeave() {
        room.update { it.copy(confirmingLeave = false) }
    }

    fun confirmLeave() {
        val id = openId ?: return
        if (room.value.leaving) return
        room.update { it.copy(leaving = true) }
        viewModelScope.launch {
            when (val result = link.leave(id)) {
                is ApiResult.Success -> roomGone(id, leftNotice())
                is ApiResult.Failure if result.error.isNotFound() -> roomGone(id, closedNotice())
                // Already not a member (left on another device).
                is ApiResult.Failure if result.error.isRoomGone() -> roomGone(id, leftNotice())
                is ApiResult.Failure -> if (openId == id) {
                    room.update {
                        it.copy(
                            leaving = false,
                            confirmingLeave = false,
                            notice = result.error.toFailureNotice("leave the room"),
                        )
                    }
                }
            }
        }
    }

    fun editInvitees() {
        val page = page ?: return
        // A save still out answers first: reopening now would start from the old list.
        if (!page.isOwner || room.value.editing != null || savingInvitees) return
        val invitees = page.members.map { it.id }.filter { it != page.ownerId }.toSet()
        room.update { it.copy(editing = EditInviteesUi(selected = invitees, initial = invitees), notice = null) }
        loadInvitees()
    }

    fun retryInvitees() = loadInvitees()

    fun toggleInvitee(userId: Long) {
        room.update { state ->
            val editing = state.editing?.takeUnless { it.saving } ?: return@update state
            val selected = if (userId in editing.selected) editing.selected - userId else editing.selected + userId
            state.copy(editing = editing.copy(selected = selected))
        }
    }

    // §9.3
    fun dismissEdit() {
        inviteesJob?.cancel()
        room.update { it.copy(editing = null) }
    }

    // §9.3: a failure closes the dialog and says why on the page.
    fun saveInvitees() {
        val id = openId ?: return
        val editing = room.value.editing ?: return
        if (editing.saving || !editing.changed) return
        val invited = orderedSelection(editing.people, editing.selected)
        room.update { it.copy(editing = editing.copy(saving = true)) }
        savingInvitees = true
        viewModelScope.launch {
            val result = link.updateMembers(id, invited)
            savingInvitees = false
            if (openId != id) return@launch
            when (result) {
                is ApiResult.Success -> {
                    room.update { it.copy(editing = null) }
                    loader.refresh()
                }
                is ApiResult.Failure if result.error.isNotFound() -> roomGone(id, closedNotice())
                is ApiResult.Failure -> room.update {
                    it.copy(editing = null, notice = result.error.toFailureNotice("update the invitees"))
                }
            }
        }
    }

    fun editSettings() {
        val source = source ?: return
        val settings = room.value.sync.confirmed.settings ?: return
        // A save still out answers first.
        if (!source.room.isOwner || room.value.editingSettings != null || savingSettings) return
        settingsTracks = source.technical
        room.update {
            it.copy(editingSettings = EditRoomSettingsUi(roomSettingsOn(source.technical, settings)), notice = null)
        }
        // The room may need new settings because its movie's file was replaced: [followTracks].
        loader.refresh()
    }

    private fun roomSettingsOn(technical: MovieTechnicalDetailsData, settings: WatchRoomSettings) =
        roomPlaybackSettings(technical, RoomChoices(technical, settings).selection)

    private fun followTracks(technical: MovieTechnicalDetailsData) {
        if (technical == settingsTracks) return
        room.update { state ->
            val settings = state.sync.confirmed.settings ?: return@update state
            val editing = state.editingSettings?.takeUnless { it.saving } ?: return@update state
            settingsTracks = technical
            state.copy(editingSettings = editing.copy(settings = roomSettingsOn(technical, settings)))
        }
    }

    fun selectMode(mode: PlaybackMode) = editSelection { withRoomMode(it, mode) }

    fun selectAudio(streamId: Long) = editSelection { withRoomAudio(it, streamId) }

    fun selectSubtitle(streamId: Long?) = editSelection { withRoomSubtitle(it, streamId) }

    private fun editSelection(change: PlaybackSettingsUi.(MovieTechnicalDetailsData) -> PlaybackSettingsUi) {
        val technical = settingsTracks ?: return
        room.update { state ->
            val editing = state.editingSettings?.takeUnless { it.saving } ?: return@update state
            state.copy(editingSettings = editing.copy(settings = editing.settings.change(technical)))
        }
    }

    // §9.3
    fun dismissSettings() {
        room.update { it.copy(editingSettings = null) }
    }

    // §9.3: a failure closes the dialog and says why on the page. [shown] is what the owner saw: the
    // tracks of another file can have replaced it before the next frame.
    fun saveSettings(shown: PlaybackSettingsUi) {
        val source = source ?: return
        val id = source.room.id
        val technical = settingsTracks ?: return
        val editing = room.value.editingSettings ?: return
        if (editing.saving || editing.settings != shown) return
        room.update { it.copy(editingSettings = editing.copy(saving = true)) }
        savingSettings = true
        viewModelScope.launch {
            val saved = link.updateSettings(id, editing.settings.toRoomRequest(technical))
            val failure = (saved as? ApiResult.Failure)?.error
            // A server without the route answers as for a room that is gone, so ask for the room.
            val missing = failure?.isRouteOrRoomMissing() == true
            val roomRead = if (missing) link.watchRoom(id) else null
            savingSettings = false
            if (openId != id) return@launch
            when {
                failure?.isConflict() == true -> {
                    room.update { it.copy(editingSettings = null, notice = ROOM_FILE_REPLACED_NOTICE) }
                    loader.refresh()
                }
                saved is ApiResult.Success -> {
                    val known = room.value.sync.confirmed.settings
                    told(saved.value)
                    room.update { it.copy(editingSettings = null) }
                    if (hasOtherSettingsThan(known)) loader.refresh()
                }
                roomRead is ApiResult.Failure && roomRead.error.isRoomGone() -> roomGone(id, closedNotice())
                else -> room.update {
                    it.copy(
                        editingSettings = null,
                        notice = if (roomRead is ApiResult.Success) {
                            ROOM_SETTINGS_UNSUPPORTED_NOTICE
                        } else {
                            (saved as ApiResult.Failure).error.toFailureNotice("change the room's settings")
                        },
                    )
                }
            }
        }
    }

    private fun told(answer: WatchRoomDetail) = room.update {
        it.copy(sync = it.sync.withSettings(answer.settings, answer.stream, clock()))
    }

    // Each new settings are followed by one read: they may be for a new file, with its own tracks.
    private fun hasOtherSettingsThan(known: WatchRoomSettings?) = known != null && room.value.sync.confirmed.settings != known

    // After the read that follows a change, also a failed one: a repair of the room for a replaced
    // file names that file's tracks.
    private fun announceSettings(technical: MovieTechnicalDetailsData) {
        val known = announcedSettings
        val next = room.value.sync.confirmed.settings ?: return
        announcedSettings = next
        if (known == null || known == next) return
        val change = RoomChoices(technical, known).changeTo(RoomChoices(technical, next))
        room.update { it.copy(sync = it.sync.withNotice(change)) }
    }

    // The PUT replaces the whole list, so follow other devices' member changes or a save would undo
    // them. The owner's own choices in the dialog are kept.
    private fun followMembers(ownerId: Long, memberIds: Set<Long>) {
        room.update { state ->
            val editing = state.editing ?: return@update state
            val invitees = memberIds - ownerId
            val gone = editing.initial - invitees
            val added = invitees - editing.initial
            if (gone.isEmpty() && added.isEmpty()) return@update state
            state.copy(
                editing = editing.copy(
                    initial = editing.initial - gone + added,
                    selected = editing.selected - gone + added,
                ),
            )
        }
    }

    private fun loadInvitees() {
        inviteesJob?.cancel()
        room.update { state -> state.copy(editing = state.editing?.copy(people = IglooRailState.Loading)) }
        inviteesJob = viewModelScope.launch {
            val people = link.invitablePeople(serverUrl)
            room.update { state -> state.copy(editing = state.editing?.copy(people = people)) }
        }
    }

    private fun connect(roomId: Long) {
        connectJob?.cancel()
        connectJob = viewModelScope.launch {
            var attempt = 0
            while (true) {
                when (val joined = link.join(roomId)) {
                    is ApiResult.Failure -> when {
                        joined.error == AppError.Unauthorized -> return@launch
                        joined.error.isRoomGone() -> {
                            // A reconnect's join can be refused before this viewer's own leave
                            // answers.
                            roomGone(roomId, if (room.value.leaving) leftNotice() else ROOM_UNAVAILABLE_NOTICE)
                            return@launch
                        }
                        else -> Unit
                    }
                    is ApiResult.Success -> try {
                        link.connect(roomId) { connected ->
                            socket = connected
                            connected.events.collect { event ->
                                var reconnected = false
                                when (event.type) {
                                    WatchRoomEventType.RoomDeleted -> {
                                        // Before the hang-up that follows reads as a dropped link.
                                        roomGone(roomId, closedNotice())
                                        return@collect
                                    }
                                    WatchRoomEventType.RoomAccessRevoked -> {
                                        // The server tells the leaver's own sockets before it
                                        // answers the leave.
                                        roomGone(roomId, if (room.value.leaving) leftNotice() else removedNotice())
                                        return@collect
                                    }
                                    WatchRoomEventType.MovieFileChanged -> {
                                        stopForChangedFile()
                                        return@collect
                                    }
                                    WatchRoomEventType.MembersChanged -> {
                                        val ownerId = page?.ownerId
                                        val members = event.members
                                        if (ownerId != null && members != null) {
                                            followMembers(ownerId, members.map { it.id }.toSet())
                                        }
                                        loader.refresh()
                                    }
                                    WatchRoomEventType.RoomSnapshot -> {
                                        attempt = 0
                                        // A member change made during a drop or the background
                                        // never reached this TV.
                                        reconnected = roomSeen
                                        roomSeen = true
                                    }
                                    else -> Unit
                                }
                                val known = room.value.sync.confirmed.settings
                                val step = room.value.sync.onEvent(event, clock())
                                room.update { state ->
                                    state.copy(
                                        sync = step.sync,
                                        // Someone else moved the room first, or it is no longer
                                        // this viewer's alone: this player's first frame must not
                                        // drag it back.
                                        startingAlone = state.startingAlone && when (event.type) {
                                            WatchRoomEventType.PlaybackChanged -> false
                                            WatchRoomEventType.RoomSnapshot -> step.sync.pausedAlone
                                            else -> true
                                        },
                                    )
                                }
                                step.send?.let { deliver(connected, it) }
                                if (reconnected || hasOtherSettingsThan(known)) loader.refresh()
                            }
                        }
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        // Every disconnect is retried; a deletion has already left the room above.
                    } finally {
                        socket = null
                    }
                }
                room.update { it.copy(sync = it.sync.onDisconnected()) }
                delay(roomReconnectDelayMs(attempt++))
            }
        }
    }

    private fun disconnect() {
        heldSeekJob?.cancel()
        heldSeekJob = null
        connectJob?.cancel()
        connectJob = null
        socket = null
        room.update { it.copy(sync = it.sync.onDisconnected().copy(heldSeekSec = null)) }
    }

    // Before the hang-up that follows reads as a dropped link. The room and its settings stay.
    private fun stopForChangedFile() {
        disconnect()
        room.update {
            it.copy(
                fileChanged = true,
                notice = ROOM_FILE_CHANGED_NOTICE,
                sync = it.sync.copy(connectedUserIds = emptyList()),
            )
        }
    }

    private fun sendHeldSeek() {
        heldSeekJob?.cancel()
        heldSeekJob = null
        val target = room.value.sync.heldSeekSec ?: return
        send(WatchRoomCommandType.Seek, target)
    }

    private fun send(type: WatchRoomCommandType, positionSec: Double) {
        val step = room.value.sync.onLocalCommand(type, positionSec, clock())
        room.update { it.copy(sync = step.sync) }
        val command = step.send ?: return
        socket?.let { deliver(it, command) }
    }

    // A press's send must be under way before the next press's begins.
    private fun deliver(target: RoomSocket, command: WatchRoomClientEvent) {
        viewModelScope.launch {
            sendLock.withLock {
                try {
                    target.send(command)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    // The link is going down; the reconnect's snapshot settles the room.
                }
            }
        }
    }

    private fun roomGone(roomId: Long, notice: String) {
        if (openId != roomId) return
        leave()
        onRoomGone(roomId, notice)
    }

    private fun closedNotice(): String = page?.title
        ?.let { "The watch room for $it was closed." } ?: "The watch room was closed."

    private fun leftNotice(): String = page?.title
        ?.let { "You left the watch room for $it." } ?: "You left the watch room."

    // The server does not say whether the owner removed this user or they left elsewhere.
    private fun removedNotice(): String = page?.title
        ?.let { "You're no longer in the watch room for $it." } ?: "You're no longer in this watch room."

    private suspend fun fetchSource(id: Long): ApiResult<WatchRoomSource> = coroutineScope {
        when (val detail = link.watchRoom(id)) {
            is ApiResult.Failure -> detail
            is ApiResult.Success -> {
                val room = detail.value
                // The player does not wait for the names of the tracks, which can fail to come.
                if (openId == id) told(room)
                val movie = async { movies.movieDetails(room.movieId) }
                val technical = async { movies.movieTechnicalDetails(room.movieId) }
                // The movie's own page only lends the backdrop and runtime; the room plays without
                // it.
                val movieValue = (movie.await() as? ApiResult.Success)?.value?.movie
                when (val tech = technical.await().withServerAddress(serverUrl)) {
                    is ApiResult.Failure -> tech
                    is ApiResult.Success -> ApiResult.Success(
                        WatchRoomSource(room, movieValue, tech.value.first, tech.value.second),
                    )
                }
            }
        }
    }

    private data class PageState(
        val id: Long?,
        val details: DetailsState<WatchRoomSource> = DetailsState.Loading,
    )
}

fun WatchRoomViewModel.actions() = WatchRoomActions(
    onWatch = ::watch,
    onReopen = ::reopen,
    onRetry = ::retry,
    onRequestClose = ::requestClose,
    onDismissClose = ::dismissClose,
    onConfirmClose = ::confirmClose,
    onRequestLeave = ::requestLeave,
    onDismissLeave = ::dismissLeave,
    onConfirmLeave = ::confirmLeave,
    onEditInvitees = ::editInvitees,
    onToggleInvitee = ::toggleInvitee,
    onSaveInvitees = ::saveInvitees,
    onRetryInvitees = ::retryInvitees,
    onDismissEdit = ::dismissEdit,
    onEditSettings = ::editSettings,
    onSelectRoomMode = ::selectMode,
    onSelectRoomAudio = ::selectAudio,
    onSelectRoomSubtitle = ::selectSubtitle,
    onSaveSettings = ::saveSettings,
    onDismissSettings = ::dismissSettings,
    onForeground = ::onForeground,
    onBackground = ::onBackground,
    onTransport = ::onTransport,
    onPlaybackStarted = ::onPlaybackStarted,
    onPlayerRepaired = ::onPlayerRepaired,
    hasLeft = ::hasLeft,
    clock = clock,
)

// 403 is the server's word for both a room that does not exist and one this user is not in.
private fun AppError.isRoomGone() = this is AppError.Api && (status == 403 || status == 404)

private fun AppError.isNotFound() = this is AppError.Api && status == 404

private fun AppError.isConflict() = this is AppError.Api && status == 409

private fun AppError.isRouteOrRoomMissing() = this is AppError.Api && (status == 404 || status == 405)

internal const val ROOM_SETTINGS_UNSUPPORTED_NOTICE =
    "This Igloo server can't change a room's settings yet. Update the server, or close the room and create a new one."

internal const val ROOM_FILE_REPLACED_NOTICE =
    "This movie's file was replaced. Open the room's settings and choose again."

internal const val ROOM_FILE_CHANGED_NOTICE =
    "This movie's file has changed. It was changed on the server, so playback stopped for everyone. " +
        "Open the room again to play the new version from the beginning."

internal const val ROOM_UNAVAILABLE_NOTICE = "This room no longer exists or you were not invited."

internal const val ROOM_SEEK_SETTLE_MS = 400L

// §11.10.2. [playing] stands in until the room is read, as after a restart of the app; the server's
// settings can be known before that. Its own subtitles are from before the restart.
fun WatchRoomUiState.toPlayerRoom(playing: VideoPlayRequest, actions: WatchRoomActions): PlayerRoom {
    val settings = sync.confirmed.settings
    val chosen = (details as? DetailsState.Loaded)?.value?.playRequest
        ?: settings?.let(playing::withSettings)
        ?: playing.copy(subtitleTypeIndex = null)
    return PlayerRoom(
        playhead = followedPlayhead,
        confirmed = sync.confirmed.playhead,
        request = chosen,
        stream = sync.confirmed.stream,
        followGeneration = sync.followGeneration,
        settingsVersion = settings?.version ?: 0,
        notice = sync.notice,
        startPlaying = startPlaying,
        clock = actions.clock,
        hasLeft = actions.hasLeft,
        onTransport = actions.onTransport,
        onPlaybackStarted = actions.onPlaybackStarted,
        onRepaired = actions.onPlayerRepaired,
    )
}
