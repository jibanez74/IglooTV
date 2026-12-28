package com.igloo.blindpenguincoder.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.map
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.core.network.withApiBaseUrl
import com.igloo.blindpenguincoder.data.model.SearchPageData
import com.igloo.blindpenguincoder.data.model.TrackListItem
import com.igloo.blindpenguincoder.data.repository.SearchRepository
import com.igloo.blindpenguincoder.feature.movies.toPosterItem
import com.igloo.blindpenguincoder.feature.music.AlbumCardUi
import com.igloo.blindpenguincoder.feature.music.MusicianCardUi
import com.igloo.blindpenguincoder.feature.music.TracksEntry
import com.igloo.blindpenguincoder.feature.music.toCardUi
import com.igloo.blindpenguincoder.feature.music.trackListPlayRequest
import com.igloo.blindpenguincoder.feature.shared.FIRST_PAGE
import com.igloo.blindpenguincoder.feature.shared.LoadedPage
import com.igloo.blindpenguincoder.feature.shared.PagedLoader
import com.igloo.blindpenguincoder.feature.shared.PagedState
import com.igloo.blindpenguincoder.feature.shared.PosterItem
import com.igloo.blindpenguincoder.feature.shared.TabbedPagers
import com.igloo.blindpenguincoder.feature.shared.loadedItems
import com.igloo.blindpenguincoder.feature.shared.pageNumberedPage
import com.igloo.blindpenguincoder.feature.shared.previousPage
import com.igloo.blindpenguincoder.feature.shows.toPosterItem
import com.igloo.blindpenguincoder.playback.model.MusicPlayRequest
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

enum class VoiceSearchPhase { Idle, Starting, Listening }

data class SearchUiState(
    val query: String = "",
    /** The trimmed query the results belong to; blank until the first search is sent. */
    val searched: String = "",
    val tab: SearchTab = SearchTab.All,
    val all: PagedState<SearchSectionUi> = PagedState(),
    val movies: PagedState<PosterItem> = PagedState(),
    val shows: PagedState<PosterItem> = PagedState(),
    val albums: PagedState<AlbumCardUi> = PagedState(),
    val musicians: PagedState<MusicianCardUi> = PagedState(),
    val tracks: PagedState<TracksEntry> = PagedState(),
    val voicePhase: VoiceSearchPhase = VoiceSearchPhase.Idle,
    val voiceNotice: String? = null,
) {
    val voiceActive: Boolean get() = voicePhase != VoiceSearchPhase.Idle

    val selected: PagedState<*>
        get() = when (tab) {
            SearchTab.All -> all
            SearchTab.Movies -> movies
            SearchTab.Shows -> shows
            SearchTab.Albums -> albums
            SearchTab.Musicians -> musicians
            SearchTab.Tracks -> tracks
        }
}

data class SearchActions(
    val onQueryChange: (String) -> Unit,
    val onSearchNow: () -> Unit,
    val onClear: () -> Unit,
    val onVoiceSearch: (VoiceSearchEvent) -> Unit,
    /** Debounced by the view model: a d-pad slide focuses every tab on the way. */
    val onSelectTab: (SearchTab) -> Unit,
    val onPressTab: (SearchTab) -> Unit,
    val onRetryFirstPage: () -> Unit,
    val onRetryAppend: () -> Unit,
    val onLoadMore: () -> Unit,
    val onPlayTrack: (Long) -> Unit,
    val onToggleLike: (Long) -> Unit,
)

/**
 * §11.6. A row's Play queues the rows shown from the pressed one, as the web's search page does.
 */
class SearchViewModel(
    private val search: SearchRepository,
    private val serverUrl: ServerUrlProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val playRequestChannel = Channel<MusicPlayRequest>(Channel.CONFLATED)
    val playRequests: Flow<MusicPlayRequest> = playRequestChannel.receiveAsFlow()

    private val searched: String get() = _uiState.value.searched

    private fun <T, R> loader(
        read: (SearchUiState) -> PagedState<R>,
        write: (SearchUiState, PagedState<R>) -> SearchUiState,
        id: (T) -> Long,
        present: (List<T>) -> List<R>,
        fetch: suspend (page: Long) -> ApiResult<LoadedPage<Long, T>>,
    ) = PagedLoader(
        scope = viewModelScope,
        state = _uiState,
        read = read,
        write = write,
        id = id,
        present = present,
        firstCursor = FIRST_PAGE,
        fetch = fetch,
        before = ::previousPage,
        ranked = true,
    )

    private fun <T, R> SearchPageData<T>.toLoadedPage(page: Long, present: (T) -> R): LoadedPage<Long, R> =
        pageNumberedPage(results.map(present), page, total, totalPages)

    private val allLoader = loader<SearchSectionUi, SearchSectionUi>(
        read = { it.all },
        write = { state, paged -> state.copy(all = paged) },
        id = { it.kind.ordinal.toLong() },
        present = { it },
        fetch = {
            search.searchAll(searched).withApiBaseUrl(serverUrl).map { (data, apiBaseUrl) ->
                val sections = data.toSections(apiBaseUrl)
                LoadedPage(sections, sections.totalMatches(), nextCursor = null)
            }
        },
    )

    private val moviesLoader = loader<PosterItem, PosterItem>(
        read = { it.movies },
        write = { state, paged -> state.copy(movies = paged) },
        id = { it.id },
        present = { it },
        fetch = { page ->
            search.searchMovies(searched, page).withApiBaseUrl(serverUrl).map { (data, apiBaseUrl) ->
                data.toLoadedPage(page) { movie -> movie.toPosterItem(apiBaseUrl) }
            }
        },
    )

    private val showsLoader = loader<PosterItem, PosterItem>(
        read = { it.shows },
        write = { state, paged -> state.copy(shows = paged) },
        id = { it.id },
        present = { it },
        fetch = { page ->
            search.searchShows(searched, page).withApiBaseUrl(serverUrl).map { (data, apiBaseUrl) ->
                data.toLoadedPage(page) { show -> show.toPosterItem(apiBaseUrl) }
            }
        },
    )

    private val albumsLoader = loader<AlbumCardUi, AlbumCardUi>(
        read = { it.albums },
        write = { state, paged -> state.copy(albums = paged) },
        id = { it.id },
        present = { it },
        fetch = { page ->
            search.searchAlbums(searched, page).map { it.toLoadedPage(page) { album -> album.toCardUi() } }
        },
    )

    private val musiciansLoader = loader<MusicianCardUi, MusicianCardUi>(
        read = { it.musicians },
        write = { state, paged -> state.copy(musicians = paged) },
        id = { it.id },
        present = { it },
        fetch = { page ->
            search.searchMusicians(searched, page).map { it.toLoadedPage(page) { musician -> musician.toCardUi() } }
        },
    )

    private val tracksLoader = loader<TrackListItem, TracksEntry>(
        read = { it.tracks },
        write = { state, paged -> state.copy(tracks = paged) },
        id = { it.id },
        present = { tracks -> tracks.map { it.toSearchEntry() } },
        fetch = { page -> search.searchTracks(searched, page).map { it.toLoadedPage(page) { track -> track } } },
    )

    private val tabs = TabbedPagers(
        scope = viewModelScope,
        state = _uiState,
        tabOf = { it.tab },
        withTab = { state, tab -> state.copy(tab = tab) },
        loaders = mapOf(
            SearchTab.All to allLoader,
            SearchTab.Movies to moviesLoader,
            SearchTab.Shows to showsLoader,
            SearchTab.Albums to albumsLoader,
            SearchTab.Musicians to musiciansLoader,
            SearchTab.Tracks to tracksLoader,
        ),
        canLoad = { searched.isNotBlank() },
    )

    private var debounceJob: Job? = null

    /**
     * Null exactly while no attempt is active. A keystroke or Clear drops it, so an outcome that
     * still arrives can't touch text the user has since replaced.
     */
    private var queryBeforeVoice: String? = null

    fun onQueryChange(text: String) {
        queryBeforeVoice = null
        _uiState.update { it.copy(query = text, voicePhase = VoiceSearchPhase.Idle, voiceNotice = null) }
        scheduleSearch(text)
    }

    private fun scheduleSearch(text: String) {
        debounceJob?.cancel()
        val trimmed = text.trim()
        when {
            trimmed.isEmpty() -> clearResults()
            trimmed == searched -> Unit
            else -> debounceJob = viewModelScope.launch {
                delay(SEARCH_DEBOUNCE_MS)
                submit(trimmed)
            }
        }
    }

    /**
     * A query already answered is left alone, so results on screen never bounce through a skeleton.
     */
    fun searchNow() {
        debounceJob?.cancel()
        val trimmed = _uiState.value.query.trim()
        when {
            trimmed.isEmpty() -> Unit
            trimmed != searched -> submit(trimmed)
            tabs.selected.paged.content is IglooRailState.Error ->
                tabs.selected.loadFirstPage(userInitiated = true)
        }
    }

    /**
     * Partial guesses show in the field without searching. With no attempt active (a keystroke or
     * Clear ended it), every event is dropped: the field and the header are the user's.
     */
    fun onVoiceSearch(event: VoiceSearchEvent) {
        when (event) {
            VoiceSearchEvent.Starting -> if (!_uiState.value.voiceActive) {
                debounceJob?.cancel()
                queryBeforeVoice = _uiState.value.query
                _uiState.update { it.copy(voicePhase = VoiceSearchPhase.Starting, voiceNotice = null) }
            }

            VoiceSearchEvent.Listening -> if (_uiState.value.voicePhase == VoiceSearchPhase.Starting) {
                _uiState.update { it.copy(voicePhase = VoiceSearchPhase.Listening) }
            }

            is VoiceSearchEvent.Partial -> if (_uiState.value.voicePhase == VoiceSearchPhase.Listening) {
                _uiState.update { it.copy(query = event.text) }
            }

            is VoiceSearchEvent.Done -> {
                val restored = queryBeforeVoice ?: return
                val outcome = event.outcome
                val heard = (outcome as? VoiceSearchOutcome.Recognized)?.text
                queryBeforeVoice = null
                _uiState.update {
                    it.copy(
                        voicePhase = VoiceSearchPhase.Idle,
                        voiceNotice = outcome.toNotice(),
                        query = heard ?: restored,
                    )
                }
                if (heard != null) searchNow() else scheduleSearch(restored)
            }
        }
    }

    fun clear() {
        debounceJob?.cancel()
        queryBeforeVoice = null
        _uiState.update { it.copy(query = "", voicePhase = VoiceSearchPhase.Idle, voiceNotice = null) }
        clearResults()
    }

    fun selectTab(tab: SearchTab) = tabs.select(tab)

    fun pressTab(tab: SearchTab) = tabs.press(tab)

    fun retryFirstPage() = tabs.retryFirstPage()

    fun loadMore() = tabs.loadMore()

    fun retryAppend() = tabs.retryAppend()

    fun playTrack(id: Long) {
        val shown = when (_uiState.value.tab) {
            SearchTab.Tracks -> tracksLoader.loaded
            else -> _uiState.value.all.loadedItems().orEmpty()
                .filterIsInstance<SearchSectionUi.Tracks>().firstOrNull()?.tracks.orEmpty()
        }
        trackListPlayRequest(shown, id)?.let { playRequestChannel.trySend(it) }
    }

    private fun submit(trimmed: String) {
        resetResults { it.copy(searched = trimmed) }
        tabs.selected.ensureLoaded()
    }

    private fun clearResults() {
        // Back to All as well: the prompt draws no strip, so a category kept selected under it
        // would send the next search to a tab the user cannot see (found on the Shield).
        resetResults { it.copy(searched = "", tab = SearchTab.All) }
    }

    /** A tab focus still waiting out its debounce belonged to the old query, so it goes too. */
    private fun resetResults(withQuery: (SearchUiState) -> SearchUiState) {
        val reset = tabs.resetAll()
        _uiState.update { reset(withQuery(it)) }
    }
}

/** A word typed on the on-screen keyboard is one request; results appear with the keyboard up. */
internal const val SEARCH_DEBOUNCE_MS = 400L

fun SearchViewModel.actions(onToggleLike: (Long) -> Unit): SearchActions = SearchActions(
    onQueryChange = ::onQueryChange,
    onSearchNow = ::searchNow,
    onClear = ::clear,
    onVoiceSearch = ::onVoiceSearch,
    onSelectTab = ::selectTab,
    onPressTab = ::pressTab,
    onRetryFirstPage = ::retryFirstPage,
    onRetryAppend = ::retryAppend,
    onLoadMore = ::loadMore,
    onPlayTrack = ::playTrack,
    onToggleLike = onToggleLike,
)
