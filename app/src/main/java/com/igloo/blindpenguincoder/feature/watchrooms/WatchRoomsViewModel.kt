package com.igloo.blindpenguincoder.feature.watchrooms

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.core.network.withServerAddress
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.ui.orKeepContent
import com.igloo.blindpenguincoder.data.repository.WatchRoomRepository
import com.igloo.blindpenguincoder.feature.auth.toLibraryDisplayMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WatchRoomsUiState(
    val rooms: IglooRailState<WatchRoomUi> = IglooRailState.Loading,
    val refreshing: Boolean = false,
    val notice: String? = null,
    val contentGeneration: Int = 0,
    // A re-read nobody pressed for: focus moves only if its room is gone.
    val reconcileGeneration: Int = 0,
)

data class WatchRoomsActions(
    val onShown: () -> Unit,
    val onRefresh: () -> Unit,
)

// §11.10. The server pushes nothing on room creation, so the pane re-reads whenever it comes on
// screen; the host's start effect leaves it alone.
class WatchRoomsViewModel(
    private val rooms: WatchRoomRepository,
    private val serverUrl: ServerUrlProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(WatchRoomsUiState())
    val uiState: StateFlow<WatchRoomsUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private val goneDuringLoad = mutableSetOf<Long>()

    // A failure here is silent: nobody asked, and bad wifi as the TV wakes is not news.
    fun onShown() {
        if (loadJob?.isActive == true) return
        load(userInitiated = false)
    }

    // Content stays on screen, since blanking would dispose the focused node. Supersedes a
    // background read, which would land without the focus move the press is owed.
    fun refresh() {
        if (_uiState.value.refreshing) return
        load(userInitiated = true)
    }

    fun onRoomGone(roomId: Long, notice: String) {
        if (loadJob?.isActive == true) goneDuringLoad += roomId
        _uiState.update { state ->
            val rooms = state.rooms as? IglooRailState.Loaded ?: return@update state.copy(notice = notice)
            state.copy(
                rooms = IglooRailState.Loaded(rooms.items.filterNot { it.id == roomId }),
                notice = notice,
                reconcileGeneration = state.reconcileGeneration + 1,
            )
        }
    }

    private fun load(userInitiated: Boolean) {
        loadJob?.cancel()
        goneDuringLoad.clear()
        if (userInitiated) _uiState.update { it.copy(refreshing = true, notice = null) }
        loadJob = viewModelScope.launch {
            val result = rooms.watchRooms().withServerAddress(serverUrl)
            _uiState.update { state ->
                val hadRooms = state.rooms is IglooRailState.Loaded
                when (result) {
                    is ApiResult.Success -> {
                        val (list, server) = result.value
                        val replaces = userInitiated || !hadRooms
                        val current = list.filterNot { it.id in goneDuringLoad }
                        val keepNotice = current.size != list.size
                        goneDuringLoad.clear()
                        state.copy(
                            rooms = IglooRailState.Loaded(current.map { it.toWatchRoomUi(server) }),
                            refreshing = false,
                            notice = if (keepNotice) state.notice else null,
                            contentGeneration = state.contentGeneration + if (replaces) 1 else 0,
                            reconcileGeneration = state.reconcileGeneration + if (replaces) 0 else 1,
                        )
                    }

                    is ApiResult.Failure -> {
                        val message = result.error.toLibraryDisplayMessage()
                        state.copy(
                            rooms = IglooRailState.Error(message).orKeepContent(state.rooms),
                            refreshing = false,
                            // With rooms still on screen, a failure is a notice, not a second
                            // Retry.
                            notice = if (userInitiated && hadRooms) message else state.notice,
                        )
                    }
                }
            }
        }
    }
}

fun WatchRoomsViewModel.actions() = WatchRoomsActions(onShown = ::onShown, onRefresh = ::refresh)
