package com.igloo.blindpenguincoder.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.ui.orKeepContent
import com.igloo.blindpenguincoder.data.api.MAX_LIBRARY_PER_PAGE
import com.igloo.blindpenguincoder.data.model.SortOrder
import com.igloo.blindpenguincoder.feature.auth.toLibraryDisplayMessage
import com.igloo.blindpenguincoder.feature.shared.AppendState
import com.igloo.blindpenguincoder.feature.shared.DUPLICATE_PAGE_BACKOFF_MS
import com.igloo.blindpenguincoder.feature.shared.FIRST_PAGE
import com.igloo.blindpenguincoder.feature.shared.PagedState
import com.igloo.blindpenguincoder.feature.shared.PosterItem
import com.igloo.blindpenguincoder.feature.shared.TAB_SWITCH_DEBOUNCE_MS
import com.igloo.blindpenguincoder.feature.shared.pageAppendState
import com.igloo.blindpenguincoder.feature.shared.resetIfLoading
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The backend clamps `per_page` at [MAX_LIBRARY_PER_PAGE] and offers only a sort direction. */
class LibraryViewModel(
    private val source: LibrarySource,
    private val serverUrl: ServerUrlProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState(kind = source.kind, tabs = source.tabs))
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private var nextPage = FIRST_PAGE

    /** The page-1 tab, genre and sort the grid actually shows; appends page these. */
    private var committedTab: LibraryTab = LibraryTab.All
    private var committedGenre: LibraryFilter.Genre? = null
    private var committedSort: SortOrder = SortOrder.Ascending

    /** Restored beside the reverted tab when a switch fails (the switch blanks the shown count). */
    private var committedTotal: Long? = null

    /**
     * Required, not defensive: paging a library mid-scan repeats ids, and a duplicate key
     * crashes `LazyVerticalGrid`.
     */
    private val seenIds = mutableSetOf<Long>()

    private var pageJob: Job? = null

    private var pendingDebounceTab: LibraryTab? = null

    // refresh() fires on every lifecycle START; overlapping responses would race.
    private var statsJob: Job? = null
    private var genresJob: Job? = null

    /** Guards a response that resumed past its last suspension point and can't be cancelled. */
    private var generation = 0

    /** Unlike Home's refresh this keeps a loaded grid: a TV waking from standby keeps its place. */
    fun refresh() {
        loadStats()
        loadGenres()
        if (_uiState.value.paged.content !is IglooRailState.Loaded) {
            loadFirstPage(userInitiated = false)
        }
    }

    /**
     * The loaded grid stays on screen while page 1 is in flight: skeletons would dispose the
     * focused cell and drop focus onto the shell's fallback.
     */
    fun reload() {
        if (_uiState.value.refreshing) return
        // Page one goes first: on the Genres placeholder the genre list landing is what fetches.
        val onThePlaceholder = _uiState.value.filter == null
        loadFirstPage(userInitiated = true)
        loadStats()
        loadGenres(userInitiated = onThePlaceholder)
    }

    /**
     * Debounced by [TAB_SWITCH_DEBOUNCE_MS]: a tab the d-pad only passes over must not request,
     * flip the Refreshing label, or re-announce the count.
     */
    fun selectTab(tab: LibraryTab) = switchTab(tab, delayMs = TAB_SWITCH_DEBOUNCE_MS)

    /** A deliberate press (TalkBack click, retry after a revert), so it skips the debounce. */
    fun pressTab(tab: LibraryTab) {
        if (tab == committedTab) return
        if (tab == _uiState.value.tab && pendingDebounceTab != tab) return
        switchTab(tab, delayMs = 0L)
    }

    private fun switchTab(tab: LibraryTab, delayMs: Long) {
        if (tab !in _uiState.value.tabs) return
        val pendingPress = delayMs == 0L && pendingDebounceTab == tab
        if (tab == _uiState.value.tab && !pendingPress) return
        if (tab != _uiState.value.tab) {
            _uiState.update {
                it.copy(
                    tab = tab,
                    genre = if (tab == LibraryTab.Genres) {
                        it.genre.resolveAgainst(it.genres)
                    } else {
                        it.genre
                    },
                )
            }
        }
        loadFirstPage(userInitiated = true, delayMs = delayMs)
    }

    fun selectGenre(genre: LibraryFilter.Genre) {
        val state = _uiState.value
        if (state.tab == LibraryTab.Genres && state.genre?.id == genre.id) return
        _uiState.update { it.copy(tab = LibraryTab.Genres, genre = genre) }
        loadFirstPage(userInitiated = true)
    }

    fun toggleSort() {
        // Flipping the label here would claim a direction the committed grid is not in.
        if (_uiState.value.filter == null) return
        _uiState.update {
            it.copy(
                sort = when (it.sort) {
                    SortOrder.Ascending -> SortOrder.Descending
                    SortOrder.Descending -> SortOrder.Ascending
                },
            )
        }
        loadFirstPage(userInitiated = true)
    }

    /** Re-reads a shown Liked grid silently, as the details overlay is still open above it. */
    fun onLikeCommitted() {
        val state = _uiState.value
        if (state.tab != LibraryTab.Liked) return
        if (state.paged.content !is IglooRailState.Loaded) return
        loadFirstPage(userInitiated = false, silent = true)
    }

    fun retryFirstPage() {
        loadFirstPage(userInitiated = true)
    }

    /**
     * The prefetch trigger can re-fire for the same page (focus, recomposition, resize), so every
     * idempotency guard lives here rather than in the composable.
     */
    fun loadMore() {
        if (pageJob?.isActive == true) return
        val paged = _uiState.value.paged
        if (paged.content !is IglooRailState.Loaded) return
        if (paged.append != AppendState.Idle) return
        appendNextPage()
    }

    fun retryAppend() {
        if (pageJob?.isActive == true) return
        if (_uiState.value.paged.append !is AppendState.Error) return
        appendNextPage()
    }

    /**
     * [silent] (the Liked reconcile under the overlay) must not bump
     * [PagedState.contentGeneration]: the shell stays composed beneath the overlay.
     */
    private fun loadFirstPage(
        userInitiated: Boolean,
        silent: Boolean = false,
        delayMs: Long = 0L,
    ) {
        // Before the endpoint check: a page that resumed past its last suspension point would
        // otherwise still commit, or on failure revert the tab that just took focus.
        pageJob?.cancel()
        pendingDebounceTab = null
        val startedIn = ++generation
        val requested = _uiState.value
        val tab = requested.tab
        val genre = requested.genre
        val sort = requested.sort
        val filter = requested.filter ?: run {
            _uiState.update { it.withTailSettled().copy(refreshing = false) }
            return
        }
        if (delayMs == 0L) applyFirstPageRequestState(userInitiated, silent)
        else pendingDebounceTab = tab
        pageJob = viewModelScope.launch {
            if (delayMs > 0L) {
                delay(delayMs)
                if (startedIn != generation) return@launch
                pendingDebounceTab = null
                applyFirstPageRequestState(userInitiated, silent)
            }
            val result = fetchPage(filter, sort, FIRST_PAGE)
            if (startedIn != generation) return@launch
            when (result) {
                is ApiResult.Success -> {
                    val apiBaseUrl = apiBaseUrlOrNull() ?: return@launch
                    val items = result.value.toPosterItems(apiBaseUrl)
                    nextPage = FIRST_PAGE + 1
                    seenIds.clear()
                    seenIds += items.map { it.id }
                    committedTab = tab
                    committedGenre = genre
                    committedSort = sort
                    committedTotal = result.value.total
                    _uiState.update {
                        it.copy(
                            paged = it.paged.copy(
                                total = result.value.total,
                                content = IglooRailState.Loaded(items),
                                append = result.value.appendStateFor(FIRST_PAGE),
                                contentGeneration = if (silent) {
                                    it.paged.contentGeneration
                                } else {
                                    it.paged.contentGeneration + 1
                                },
                            ),
                            refreshing = false,
                            notice = if (silent) it.notice else null,
                            silentReconcileGeneration = if (silent) {
                                it.silentReconcileGeneration + 1
                            } else {
                                it.silentReconcileGeneration
                            },
                        )
                    }
                }
                is ApiResult.Failure -> {
                    if (silent) return@launch
                    val message = result.error.toLibraryDisplayMessage()
                    _uiState.update {
                        val hadContent = it.paged.content is IglooRailState.Loaded
                        it.copy(
                            // A tab must never claim a list the grid isn't in.
                            tab = committedTab,
                            genre = when {
                                committedTab != LibraryTab.Genres -> committedGenre
                                // Reviving a genre the list dropped would strand the tab with no
                                // chip to change it.
                                it.genres.none { listed -> listed.id == committedGenre?.id } ->
                                    null
                                else -> committedGenre
                            },
                            sort = committedSort,
                            paged = it.paged.copy(
                                total = committedTotal,
                                content = IglooRailState.Error(message)
                                    .orKeepContent(it.paged.content),
                                append = it.paged.append.resetIfLoading(),
                            ),
                            refreshing = false,
                            notice = message.takeIf { _ -> hadContent },
                        )
                    }
                }
            }
        }
    }

    /**
     * A request for a different list also blanks the count, so the header never pairs the new
     * section's noun with the old number for a round trip.
     */
    private fun applyFirstPageRequestState(userInitiated: Boolean, silent: Boolean) {
        when {
            silent -> _uiState.update { it.withTailSettled().copy(refreshing = false) }
            userInitiated -> _uiState.update {
                val settled = it.withTailSettled()
                settled.copy(
                    paged = if (it.isSwitching()) settled.paged.copy(total = null) else settled.paged,
                    refreshing = true,
                    notice = null,
                )
            }
            else -> _uiState.update {
                if (it.isSwitching()) it.copy(paged = it.paged.copy(total = null)) else it
            }
        }
    }

    /** A genre is compared by id: a genres refresh can rename the tag of the very same list. */
    private fun LibraryUiState.isSwitching(): Boolean {
        val requested = filter
        val committed = filterFor(committedTab, committedGenre)
        return if (requested is LibraryFilter.Genre && committed is LibraryFilter.Genre) {
            requested.id != committed.id
        } else {
            requested != committed
        }
    }

    private fun appendNextPage() {
        val page = nextPage
        val startedIn = generation
        // Appends page the committed list, never a requested switch that hasn't landed.
        val filter = filterFor(committedTab, committedGenre) ?: return
        _uiState.update { it.copy(paged = it.paged.copy(append = AppendState.Loading)) }
        pageJob = viewModelScope.launch {
            val result = fetchPage(filter, committedSort, page)
            // A refresh can land in between; appending would resurrect a list that is gone.
            if (startedIn != generation) return@launch
            when (result) {
                is ApiResult.Success -> {
                    val apiBaseUrl = apiBaseUrlOrNull() ?: return@launch
                    val fresh = result.value
                        .toPosterItems(apiBaseUrl)
                        .filterNot { it.id in seenIds }
                    val tail = result.value.appendStateFor(page)
                    // A page of only duplicates (library mid-rescan): without the pause the
                    // prefetch would chase every remaining page at line rate.
                    if (fresh.isEmpty() && tail == AppendState.Idle) {
                        delay(DUPLICATE_PAGE_BACKOFF_MS)
                        if (startedIn != generation) return@launch
                    }
                    val loaded = _uiState.value.paged.content as? IglooRailState.Loaded
                        ?: return@launch
                    // The cursor moves only once the write below is guaranteed.
                    nextPage = page + 1
                    seenIds += fresh.map { it.id }
                    committedTotal = result.value.total
                    _uiState.update {
                        it.copy(
                            paged = it.paged.copy(
                                total = result.value.total,
                                content = IglooRailState.Loaded(loaded.items + fresh),
                                append = tail,
                                appendGeneration = it.paged.appendGeneration + 1,
                            ),
                        )
                    }
                }
                is ApiResult.Failure -> _uiState.update {
                    val failed = AppendState.Error(result.error.toLibraryDisplayMessage())
                    it.copy(paged = it.paged.copy(append = failed))
                }
            }
        }
    }

    private suspend fun fetchPage(
        filter: LibraryFilter,
        sort: SortOrder,
        page: Long,
    ): ApiResult<LibraryPage> = when (filter) {
        LibraryFilter.All -> source.all(page, MAX_LIBRARY_PER_PAGE, sort)
        LibraryFilter.Liked -> {
            val liked = checkNotNull(source.liked) { "${source.kind} keeps no liked list" }
            liked(page, MAX_LIBRARY_PER_PAGE, sort)
        }
        is LibraryFilter.Genre -> source.genre(filter.id, page, MAX_LIBRARY_PER_PAGE, sort)
    }

    /**
     * A failed re-read leaves the shown number alone. The stat is library-wide, so a slow
     * response must never overwrite a filtered count.
     */
    private fun loadStats() {
        statsJob?.cancel()
        statsJob = viewModelScope.launch {
            val result = source.total()
            if (result is ApiResult.Success) {
                if (committedTab == LibraryTab.All) committedTotal = result.value
                _uiState.update {
                    if (it.tab == LibraryTab.All && committedTab == LibraryTab.All) {
                        it.copy(paged = it.paged.copy(total = result.value))
                    } else {
                        it
                    }
                }
            }
        }
    }

    /**
     * Failures keep whatever was shown and never report; a success is authoritative, even empty.
     * Either outcome settles [LibraryUiState.genresLoaded].
     */
    private fun loadGenres(userInitiated: Boolean = false) {
        genresJob?.cancel()
        if (userInitiated) _uiState.update { it.copy(refreshing = true, notice = null) }
        genresJob = viewModelScope.launch {
            val result = apiBaseUrlOrNull()?.let { source.genres(it) }
            if (result !is ApiResult.Success) {
                _uiState.update { it.copy(genresLoaded = true) }
                if (userInitiated) clearRefreshing()
                return@launch
            }
            val previousGenreId = _uiState.value.genre?.id
            _uiState.update {
                it.copy(
                    genres = result.value,
                    genre = it.genre.resolveAgainst(result.value),
                    genresLoaded = true,
                )
            }
            val resolved = _uiState.value
            if (
                resolved.tab == LibraryTab.Genres &&
                resolved.genre != null &&
                resolved.genre.id != previousGenreId
            ) {
                loadFirstPage(userInitiated = userInitiated)
            } else if (userInitiated) {
                clearRefreshing()
            }
        }
    }

    private fun clearRefreshing() = _uiState.update { it.copy(refreshing = false) }

    /** Failures never call this, so only a successful empty list clears the remembered choice. */
    private fun LibraryFilter.Genre?.resolveAgainst(
        genres: List<LibraryGenre>,
    ): LibraryFilter.Genre? {
        if (genres.isEmpty()) return null
        val match = genres.firstOrNull { it.id == this?.id } ?: genres.first()
        return LibraryFilter.Genre(match.id, match.tag)
    }

    /** The address clears only during session teardown; a late response must not crash. */
    private fun apiBaseUrlOrNull(): String? = serverUrl.current.value?.apiBaseUrl

    /** A superseded request's Loading tail must not outlive the request it belonged to. */
    private fun LibraryUiState.withTailSettled(): LibraryUiState =
        copy(paged = paged.copy(append = paged.append.resetIfLoading()))

    private fun LibraryPage.appendStateFor(page: Long): AppendState =
        pageAppendState(page, totalPages, rows.isEmpty())

    private fun LibraryPage.toPosterItems(apiBaseUrl: String): List<PosterItem> =
        rows.map { it.toPosterItem(apiBaseUrl) }
}

fun LibraryViewModel.actions(): LibraryActions = LibraryActions(
    onRefresh = ::reload,
    onRetryFirstPage = ::retryFirstPage,
    onRetryAppend = ::retryAppend,
    onLoadMore = ::loadMore,
    onSelectTab = ::selectTab,
    onPressTab = ::pressTab,
    onSelectGenre = ::selectGenre,
    onToggleSort = ::toggleSort,
)
