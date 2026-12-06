package com.igloo.blindpenguincoder.feature.watchrooms

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.data.model.CreateWatchRoomRequest
import com.igloo.blindpenguincoder.data.repository.WatchRoomRepository
import com.igloo.blindpenguincoder.feature.auth.toFailureNotice
import com.igloo.blindpenguincoder.feature.movies.WatchRoomPresets
import com.igloo.blindpenguincoder.playback.hls.capacityRetryDelayMs
import com.igloo.blindpenguincoder.playback.model.HLS_WAITING_FOR_CAPACITY_MESSAGE
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WatchTogetherUiState(
    val movieId: Long? = null,
    // A creation can outlive the dialog (§9.3).
    val shown: Boolean = false,
    val title: String = "",
    val presets: WatchRoomPresets? = null,
    val people: IglooRailState<RoomMemberUi> = IglooRailState.Loading,
    val selected: Set<Long> = emptySet(),
    // Dismissal does not clear it; only its answer does.
    val creating: Boolean = false,
    val pendingText: String = CREATING_ROOM,
    val hint: String? = null,
)

data class WatchTogetherActions(
    val onToggle: (userId: Long) -> Unit,
    val onCreate: () -> Unit,
    val onRetry: () -> Unit,
    val onDismiss: () -> Unit,
)

data class CreatedRoom(val movieId: Long, val roomId: Long)

// §11.10.3. The server refuses with 503 and Retry-After while its transcode pool is full; that is
// waited out on the HLS manifest's own budget.
class WatchTogetherViewModel(
    private val rooms: WatchRoomRepository,
    private val serverUrl: ServerUrlProvider,
    private val onNotice: (movieId: Long, notice: String) -> Unit,
) : ViewModel() {

    private val _uiState = MutableStateFlow(WatchTogetherUiState())
    val uiState: StateFlow<WatchTogetherUiState> = _uiState.asStateFlow()

    private val createdChannel = Channel<CreatedRoom>(Channel.CONFLATED)
    val createdRooms: Flow<CreatedRoom> = createdChannel.receiveAsFlow()

    private var peopleJob: Job? = null

    // On another movie's page the dialog stays shut: the host only draws it over its own movie.
    fun open(movieId: Long, title: String, presets: WatchRoomPresets) {
        val state = _uiState.value
        if (state.creating) {
            if (state.movieId == movieId) {
                _uiState.update { it.copy(shown = true) }
            } else {
                onNotice(movieId, creationUnderWayNotice(state.title))
            }
            return
        }
        _uiState.value = WatchTogetherUiState(movieId = movieId, shown = true, title = title, presets = presets)
        loadPeople()
    }

    fun dismiss() {
        if (_uiState.value.creating) {
            _uiState.update { it.copy(shown = false) }
            return
        }
        peopleJob?.cancel()
        _uiState.value = WatchTogetherUiState()
    }

    fun toggle(userId: Long) {
        _uiState.update {
            it.copy(
                selected = if (userId in it.selected) it.selected - userId else it.selected + userId,
                hint = null,
            )
        }
    }

    fun retry() = loadPeople()

    fun create() {
        val state = _uiState.value
        val movieId = state.movieId ?: return
        val presets = state.presets ?: return
        if (state.creating) return
        if (state.selected.isEmpty()) {
            _uiState.update { it.copy(hint = NOBODY_INVITED_HINT) }
            return
        }
        val invited = orderedSelection(state.people, state.selected)
        _uiState.update { it.copy(creating = true) }
        viewModelScope.launch {
            val request = CreateWatchRoomRequest(
                movieId = movieId,
                mode = presets.mode.wireId,
                audioTrack = presets.audioTrack,
                subtitleTrack = presets.subtitleTrack,
                invitedUserIds = invited,
            )
            var capacityWaits = 0
            while (true) {
                when (val result = rooms.create(request)) {
                    is ApiResult.Success -> {
                        _uiState.value = WatchTogetherUiState()
                        createdChannel.trySend(CreatedRoom(movieId, result.value))
                        return@launch
                    }
                    is ApiResult.Failure -> {
                        val busy = (result.error as? AppError.Api)?.takeIf { it.status == SERVER_FULL_STATUS }
                        val wait = busy?.let { capacityRetryDelayMs(++capacityWaits, it.retryAfterSec) }
                        if (wait == null) {
                            _uiState.value = WatchTogetherUiState()
                            onNotice(movieId, result.error.toFailureNotice("create the watch room"))
                            return@launch
                        }
                        _uiState.update { it.copy(pendingText = HLS_WAITING_FOR_CAPACITY_MESSAGE) }
                        delay(wait)
                        _uiState.update { it.copy(pendingText = CREATING_ROOM) }
                    }
                }
            }
        }
    }

    private fun loadPeople() {
        peopleJob?.cancel()
        _uiState.update { it.copy(people = IglooRailState.Loading) }
        peopleJob = viewModelScope.launch {
            val people = rooms.invitablePeople(serverUrl)
            _uiState.update { it.copy(people = people) }
        }
    }
}

fun WatchTogetherViewModel.actions() = WatchTogetherActions(
    onToggle = ::toggle,
    onCreate = ::create,
    onRetry = ::retry,
    onDismiss = ::dismiss,
)

internal const val WATCH_TOGETHER_UNAVAILABLE_NOTICE =
    "Watch Together needs this movie's track details, which haven't loaded. Try again in a moment."

internal fun creationUnderWayNotice(title: String) =
    "A watch room for $title is still being created. Try again once it's ready."

// The web's words.
internal const val NOBODY_INVITED_HINT = "Select at least one person to invite."

private const val CREATING_ROOM = "Creating room…"
private const val SERVER_FULL_STATUS = 503
