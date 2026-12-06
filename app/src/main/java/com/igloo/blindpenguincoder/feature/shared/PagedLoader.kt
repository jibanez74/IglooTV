package com.igloo.blindpenguincoder.feature.shared

import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.ui.orKeepContent
import com.igloo.blindpenguincoder.feature.auth.toLibraryDisplayMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class LoadedPage<T>(
    val rows: List<T>,
    val total: Long,
    val nextCursor: Long,
    val append: AppendState,
)

internal fun <T> pageNumberedPage(rows: List<T>, page: Long, total: Long, totalPages: Long): LoadedPage<T> =
    LoadedPage(rows, total, page + 1, pageAppendState(page, totalPages, rows.isEmpty()))

/**
 * [present] derives what the list draws from every loaded row (a track list adds letter headings),
 * which is why an append re-presents the whole list rather than growing it.
 */
class PagedLoader<S, T, R>(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<S>,
    private val read: (S) -> PagedState<R>,
    private val write: (S, PagedState<R>) -> S,
    private val id: (T) -> Long,
    private val present: (List<T>) -> List<R>,
    private val firstCursor: Long,
    private val fetch: suspend (cursor: Long) -> ApiResult<LoadedPage<T>>,
    private val onFirstPageStarted: (S, userInitiated: Boolean) -> S = { s, _ -> s },
    private val onFirstPageLoaded: (S) -> S = { it },
    private val onFirstPageFailed: (S, message: String, hadContent: Boolean) -> S = { s, _, _ -> s },
) {
    /** The next `page` (1-based) or the next `offset`, whichever the endpoint pages by. */
    private var cursor = firstCursor
    private val seenIds = mutableSetOf<Long>()
    private var job: Job? = null
    private var generation = 0

    var loaded: List<T> = emptyList()
        private set

    val paged: PagedState<R> get() = read(state.value)
    val isLoaded: Boolean get() = paged.content is IglooRailState.Loaded
    private val isBusy: Boolean get() = job?.isActive == true

    private fun update(transform: (PagedState<R>) -> PagedState<R>, then: (S) -> S = { it }) {
        state.update { current -> then(write(current, transform(read(current)))) }
    }

    fun ensureLoaded() {
        if (paged.content !is IglooRailState.Loading) return
        if (isBusy) return
        loadFirstPage(userInitiated = false)
    }

    fun loadFirstPage(userInitiated: Boolean) {
        job?.cancel()
        val startedIn = ++generation
        update({ it.copy(append = it.append.resetIfLoading()) }) {
            onFirstPageStarted(it, userInitiated)
        }
        job = scope.launch {
            val result = fetch(firstCursor)
            if (startedIn != generation) return@launch
            when (result) {
                is ApiResult.Success -> {
                    val page = result.value
                    cursor = page.nextCursor
                    seenIds.clear()
                    seenIds += page.rows.map(id)
                    loaded = page.rows
                    update({
                        it.copy(
                            content = IglooRailState.Loaded(present(loaded)),
                            append = page.append,
                            total = page.total,
                            contentGeneration = it.contentGeneration + 1,
                        )
                    }, onFirstPageLoaded)
                }

                is ApiResult.Failure -> {
                    val message = result.error.toLibraryDisplayMessage()
                    val hadContent = isLoaded
                    update({
                        it.copy(
                            content = IglooRailState.Error(message).orKeepContent(it.content),
                            append = it.append.resetIfLoading(),
                        )
                    }) {
                        onFirstPageFailed(it, message, hadContent)
                    }
                }
            }
        }
    }

    /** The prefetch; every idempotence guard lives here, not in the composable. */
    fun loadMore() {
        if (isBusy || !isLoaded || paged.append != AppendState.Idle) return
        appendNextPage()
    }

    fun retryAppend() {
        if (isBusy || paged.append !is AppendState.Error) return
        appendNextPage()
    }

    /**
     * Generations stay monotonic so a screen's memory of them never meets a repeat. Returned as a
     * state change so a view model resetting several lists emits once.
     */
    fun reset(): (S) -> S {
        job?.cancel()
        job = null
        generation += 1
        cursor = firstCursor
        seenIds.clear()
        loaded = emptyList()
        return { current ->
            val paged = read(current)
            write(
                current,
                PagedState(
                    appendGeneration = paged.appendGeneration,
                    // Rows or an error card giving way to a skeleton is a replacement the screen
                    // must re-anchor on, exactly as a page landing is: the focused node disposes.
                    contentGeneration = if (paged.content !is IglooRailState.Loading) paged.contentGeneration + 1 else paged.contentGeneration,
                ),
            )
        }
    }

    private fun appendNextPage() {
        val startedIn = generation
        update({ it.copy(append = AppendState.Loading) })
        job = scope.launch {
            val result = fetch(cursor)
            // A refresh can land between the request and its response; appending then would
            // resurrect a page belonging to a list that no longer exists.
            if (startedIn != generation) return@launch
            when (result) {
                is ApiResult.Success -> {
                    val page = result.value
                    val fresh = page.rows.filterNot { id(it) in seenIds }
                    // A library mid-rescan can return a page of ids already on screen; back off,
                    // or the prefetch chases every remaining page at line rate with nothing
                    // growing.
                    if (fresh.isEmpty() && page.append == AppendState.Idle) {
                        delay(DUPLICATE_PAGE_BACKOFF_MS)
                        if (startedIn != generation) return@launch
                    }
                    cursor = page.nextCursor
                    seenIds += fresh.map(id)
                    loaded = loaded + fresh
                    update({
                        it.copy(
                            content = IglooRailState.Loaded(present(loaded)),
                            append = page.append,
                            total = page.total,
                            appendGeneration = it.appendGeneration + 1,
                        )
                    })
                }

                is ApiResult.Failure -> update({
                    it.copy(append = AppendState.Error(result.error.toLibraryDisplayMessage()))
                })
            }
        }
    }
}

class TabbedPagers<Tab, S>(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<S>,
    private val tabOf: (S) -> Tab,
    private val withTab: (S, Tab) -> S,
    private val loaders: Map<Tab, PagedLoader<S, *, *>>,
    private val canLoad: () -> Boolean = { true },
) {
    private var tabJob: Job? = null

    val selected: PagedLoader<S, *, *> get() = loaders.getValue(tabOf(state.value))

    fun select(tab: Tab) {
        tabJob?.cancel()
        state.update { withTab(it, tab) }
        val loader = loaders.getValue(tab)
        if (loader.isLoaded || !canLoad()) return
        tabJob = scope.launch {
            delay(TAB_SWITCH_DEBOUNCE_MS)
            loader.ensureLoaded()
        }
    }

    fun press(tab: Tab) {
        tabJob?.cancel()
        state.update { withTab(it, tab) }
        if (canLoad()) loaders.getValue(tab).ensureLoaded()
    }

    fun retryFirstPage() {
        if (canLoad()) selected.loadFirstPage(userInitiated = true)
    }

    fun loadMore() = selected.loadMore()

    fun retryAppend() = selected.retryAppend()

    fun resetAll(): (S) -> S {
        tabJob?.cancel()
        val resets = loaders.values.map { it.reset() }
        return { current -> resets.fold(current) { next, reset -> reset(next) } }
    }
}
