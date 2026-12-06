package com.igloo.blindpenguincoder.feature.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.data.repository.MusicRepository
import com.igloo.blindpenguincoder.feature.auth.toFailureNotice
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// [likedIds] is null until seeded; Like is inert until then because the POST is a server-side
// toggle and flipping an unknown value would be a guess.
data class TrackLikesUiState(
    val likedIds: Set<Long>? = null,
    val pendingIds: Set<Long> = emptySet(),
    val notice: String? = null,
) {
    fun isLiked(id: Long): Boolean? = likedIds?.contains(id)
}

class TrackLikesViewModel(
    private val music: MusicRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TrackLikesUiState())
    val uiState: StateFlow<TrackLikesUiState> = _uiState.asStateFlow()

    private var seedJob: Job? = null

    // Each press is one toggle POST.
    private val queuedPresses = mutableMapOf<Long, Int>()
    private val workers = mutableMapOf<Long, Job>()

    private val reseedAfterDrain = mutableSetOf<Long>()

    fun refresh() {
        seedJob?.cancel()
        seedJob = viewModelScope.launch { seed() }
    }

    fun toggle(id: Long) {
        val liked = _uiState.value.likedIds ?: return
        _uiState.update {
            it.copy(
                likedIds = if (id in liked) liked - id else liked + id,
                pendingIds = it.pendingIds + id,
                notice = null,
            )
        }
        queuedPresses[id] = (queuedPresses[id] ?: 0) + 1
        startWorker(id)
    }

    private fun startWorker(id: Long) {
        if (workers[id]?.isActive == true) return
        workers[id] = viewModelScope.launch {
            while ((queuedPresses[id] ?: 0) > 0) {
                queuedPresses[id] = queuedPresses.getValue(id) - 1
                when (val result = music.toggleTrackLike(id)) {
                    is ApiResult.Success -> {
                        // The response is truth only once every accepted press is written;
                        // mid-queue it is stale.
                        if ((queuedPresses[id] ?: 0) == 0) {
                            _uiState.update {
                                val liked = it.likedIds ?: return@update it
                                it.copy(
                                    likedIds = if (result.value.isLiked) liked + id else liked - id,
                                )
                            }
                        }
                    }

                    is ApiResult.Failure -> {
                        reseedAfterDrain += id
                        _uiState.update {
                            it.copy(
                                notice = result.error.toFailureNotice("update like status"),
                            )
                        }
                    }
                }
            }
            queuedPresses.remove(id)
            workers.remove(id)
            _uiState.update { it.copy(pendingIds = it.pendingIds - id) }
            // A failure may have left a flip the server never applied, and there is no per-track
            // read, so re-read the whole set.
            if (reseedAfterDrain.remove(id)) {
                seedJob?.cancel()
                seedJob = launch { seed() }
            }
        }
    }

    private suspend fun seed() {
        when (val result = music.likedTrackIds()) {
            is ApiResult.Success -> _uiState.update { state ->
                // A press accepted while the read was in flight owns its value until its write
                // settles.
                val pending = state.pendingIds
                val shownPending = state.likedIds.orEmpty().filter { it in pending }
                state.copy(likedIds = result.value.filterNot { it in pending }.toSet() + shownPending)
            }

            is ApiResult.Failure -> Unit
        }
    }
}
