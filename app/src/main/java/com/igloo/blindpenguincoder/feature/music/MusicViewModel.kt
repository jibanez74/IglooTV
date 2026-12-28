package com.igloo.blindpenguincoder.feature.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.map
import com.igloo.blindpenguincoder.data.api.MAX_LIBRARY_PER_PAGE
import com.igloo.blindpenguincoder.data.api.TracksCursor
import com.igloo.blindpenguincoder.data.api.next
import com.igloo.blindpenguincoder.data.model.MusicStats
import com.igloo.blindpenguincoder.data.model.TrackListItem
import com.igloo.blindpenguincoder.data.repository.MusicRepository
import com.igloo.blindpenguincoder.feature.auth.toFailureNotice
import com.igloo.blindpenguincoder.feature.shared.FIRST_PAGE
import com.igloo.blindpenguincoder.feature.shared.LoadedPage
import com.igloo.blindpenguincoder.feature.shared.PagedLoader
import com.igloo.blindpenguincoder.feature.shared.PagedState
import com.igloo.blindpenguincoder.feature.shared.TabbedPagers
import com.igloo.blindpenguincoder.feature.shared.loadedItems
import com.igloo.blindpenguincoder.feature.shared.pageNumberedPage
import com.igloo.blindpenguincoder.feature.shared.previousPage
import com.igloo.blindpenguincoder.playback.model.MusicPlayRequest
import com.igloo.blindpenguincoder.playback.queue.MusicQueueController
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// §11.5
enum class MusicTab { Musicians, Albums, Tracks }

data class MusicUiState(
    val tab: MusicTab = MusicTab.Musicians,
    val musicians: PagedState<MusicianCardUi> = PagedState(),
    val albums: PagedState<AlbumCardUi> = PagedState(),
    val tracks: PagedState<TracksEntry> = PagedState(),
    val stats: MusicStats? = null,
    val refreshing: Boolean = false,
    val notice: String? = null,
    val shufflePending: Boolean = false,
) {
    // Rows deleted since they were loaded stay on screen, so the list can hold more than the server.
    val selectedTotal: Long?
        get() = when (tab) {
            MusicTab.Musicians -> musicians.total ?: stats?.totalMusicians
            MusicTab.Albums -> albums.total ?: stats?.totalAlbums
            MusicTab.Tracks -> tracks.total ?: stats?.totalTracks
        }?.coerceAtLeast(selectedLoadedCount?.toLong() ?: 0)

    // Rows only, never the letter headers.
    val selectedLoadedCount: Int?
        get() = when (tab) {
            MusicTab.Musicians -> musicians.loadedItems()?.size
            MusicTab.Albums -> albums.loadedItems()?.size
            MusicTab.Tracks -> tracks.loadedItems()?.count { it is TracksEntry.Track }
        }
}

class MusicViewModel(
    private val music: MusicRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(MusicUiState())
    val uiState: StateFlow<MusicUiState> = _uiState.asStateFlow()

    private val playRequestChannel = Channel<MusicPlayRequest>(Channel.CONFLATED)
    val playRequests: Flow<MusicPlayRequest> = playRequestChannel.receiveAsFlow()

    private fun <C : Any, T, R> pager(
        read: (MusicUiState) -> PagedState<R>,
        write: (MusicUiState, PagedState<R>) -> MusicUiState,
        present: (List<T>) -> List<R>,
        firstCursor: C,
        fetch: suspend (cursor: C) -> ApiResult<LoadedPage<C, T>>,
        id: (T) -> Long,
        before: (C) -> C?,
    ) = PagedLoader(
        scope = viewModelScope,
        state = _uiState,
        read = read,
        write = write,
        id = id,
        present = present,
        firstCursor = firstCursor,
        fetch = fetch,
        before = before,
        onFirstPageStarted = { state, userInitiated ->
            if (userInitiated) state.copy(refreshing = true, notice = null) else state
        },
        onFirstPageLoaded = { it.copy(refreshing = false, notice = null) },
        // With content still on screen, a failure is a notice, not a second Retry.
        onFirstPageFailed = { state, message, hadContent ->
            state.copy(refreshing = false, notice = message.takeIf { hadContent })
        },
    )

    private val musiciansPager = pager<Long, MusicianCardUi, MusicianCardUi>(
        read = { it.musicians },
        write = { state, paged -> state.copy(musicians = paged) },
        id = { it.id },
        present = { it },
        firstCursor = FIRST_PAGE,
        before = ::previousPage,
        fetch = { page ->
            music.musicians(page, MAX_LIBRARY_PER_PAGE).map { data ->
                pageNumberedPage(data.musicians.map { it.toCardUi() }, page, data.total, data.totalPages)
            }
        },
    )

    private val albumsPager = pager<Long, AlbumCardUi, AlbumCardUi>(
        read = { it.albums },
        write = { state, paged -> state.copy(albums = paged) },
        id = { it.id },
        present = { it },
        firstCursor = FIRST_PAGE,
        before = ::previousPage,
        fetch = { page ->
            music.albums(page, MAX_LIBRARY_PER_PAGE).map { data ->
                pageNumberedPage(data.albums.map { it.toCardUi() }, page, data.total, data.totalPages)
            }
        },
    )

    private val tracksPager = pager<TracksCursor, TrackListItem, TracksEntry>(
        read = { it.tracks },
        write = { state, paged -> state.copy(tracks = paged) },
        id = { it.id },
        present = ::tracksEntries,
        firstCursor = TracksCursor(),
        before = { null },
        fetch = { cursor ->
            music.tracks(TRACKS_PAGE_SIZE, cursor).map { LoadedPage(it.tracks, it.total, it.next(cursor)) }
        },
    )

    private val tabs = TabbedPagers(
        scope = viewModelScope,
        state = _uiState,
        tabOf = { it.tab },
        withTab = { state, tab -> state.copy(tab = tab) },
        loaders = mapOf(
            MusicTab.Musicians to musiciansPager,
            MusicTab.Albums to albumsPager,
            MusicTab.Tracks to tracksPager,
        ),
    )

    private var statsJob: Job? = null
    private var shuffleJob: Job? = null

    // Keeps every loaded tab: a TV waking from standby must not drop the pages the user scrolled.
    fun refresh() {
        loadStats()
        tabs.selected.ensureLoaded()
    }

    fun reload() {
        if (_uiState.value.refreshing) return
        tabs.selected.loadFirstPage(userInitiated = true)
        loadStats()
    }

    fun selectTab(tab: MusicTab) = tabs.select(tab)

    fun pressTab(tab: MusicTab) = tabs.press(tab)

    fun retryFirstPage() = tabs.retryFirstPage()

    fun loadMore() = tabs.loadMore()

    fun retryAppend() = tabs.retryAppend()

    fun playTrack(id: Long) {
        trackListPlayRequest(tracksPager.loaded, id)?.let { playRequestChannel.trySend(it) }
    }

    fun playAll() {
        val loaded = tracksPager.loaded
        val total = _uiState.value.tracks.total ?: loaded.size.toLong()
        playAllRequest(loaded, tracksPager.cursor, total)?.let { playRequestChannel.trySend(it) }
    }

    fun shuffleAll() {
        if (shuffleJob?.isActive == true) {
            shuffleJob?.cancel()
            _uiState.update { it.copy(shufflePending = false) }
            return
        }
        _uiState.update { it.copy(shufflePending = true, notice = null) }
        shuffleJob = viewModelScope.launch {
            val result = music.shuffleTracks(MusicQueueController.BATCH_SIZE.toLong(), emptyList())
            _uiState.update { it.copy(shufflePending = false) }
            when (result) {
                is ApiResult.Success -> {
                    val request = shuffleAllRequest(result.value.tracks)
                    if (request == null) {
                        _uiState.update { it.copy(notice = "No tracks to shuffle.") }
                    } else {
                        playRequestChannel.trySend(request)
                    }
                }

                is ApiResult.Failure -> _uiState.update {
                    it.copy(notice = result.error.toFailureNotice("start shuffle"))
                }
            }
        }
    }

    // A failed re-read keeps the shown counts rather than blanking them on a flaky wake.
    private fun loadStats() {
        statsJob?.cancel()
        statsJob = viewModelScope.launch {
            val result = music.musicStats()
            if (result is ApiResult.Success) _uiState.update { it.copy(stats = result.value) }
        }
    }

    private companion object {
        const val TRACKS_PAGE_SIZE = 50L
    }
}

fun MusicViewModel.actions(onToggleLike: (Long) -> Unit): MusicActions = MusicActions(
    onRefresh = ::reload,
    onRetryFirstPage = ::retryFirstPage,
    onRetryAppend = ::retryAppend,
    onLoadMore = ::loadMore,
    onSelectTab = ::selectTab,
    onPressTab = ::pressTab,
    onPlayTrack = ::playTrack,
    onPlayAll = ::playAll,
    onShuffleAll = ::shuffleAll,
    onToggleLike = onToggleLike,
)
