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

/** [nextCursor] is where the following page starts, or null on the last one. */
class LoadedPage<C : Any, T>(
    val rows: List<T>,
    val total: Long,
    val nextCursor: C?,
) {
    val append: AppendState get() = if (nextCursor == null) AppendState.End else AppendState.Idle
}

/**
 * `total_pages` is authoritative, but an empty page stops the list regardless: a library
 * shrinking between requests can return nothing for page N while still claiming more exist.
 */
internal fun <T> pageNumberedPage(rows: List<T>, page: Long, total: Long, totalPages: Long): LoadedPage<Long, T> =
    LoadedPage(rows, total, nextCursor = (page + 1).takeIf { page < totalPages && rows.isNotEmpty() })

internal fun previousPage(page: Long): Long? = (page - 1).takeIf { it >= FIRST_PAGE }

/**
 * Joins the pages of an endless list, so that each row is listed once.
 *
 * A page number counts rows, so deleting loaded rows pulls the next ones onto a page already read. A
 * changed total gives that away: then read back through [before] to a page that starts with a loaded
 * row. A cursor that names a place needs none of it. In a [ranked] list the rows left can trade
 * places too, so a loaded row marks no border and everything is read back.
 *
 * Until the server has such cursors for every list (Igloo#546), a row can still be left out: when a
 * change leaves the total the same, or when the library changes while the server puts one answer
 * together, because it counts the rows and reads them in two steps.
 */
internal class PageJoiner<C : Any, T>(
    private val id: (T) -> Long,
    private val before: (C) -> C?,
    private val ranked: Boolean = false,
) {
    private val seenIds = mutableSetOf<Long>()

    /** Of the joined pages. Null once an answer differs, so that a retry still reads back. */
    private var total: Long? = null

    fun restart(first: LoadedPage<C, T>) {
        seenIds.clear()
        add(first)
    }

    fun add(page: LoadedPage<C, T>) {
        seenIds += page.rows.map(id)
        total = page.total
    }

    /** The page at [cursor] with the rows missed before it and without the loaded ones. */
    tailrec suspend fun fetchUnseen(
        cursor: C,
        fetch: suspend (C) -> ApiResult<LoadedPage<C, T>>,
    ): ApiResult<LoadedPage<C, T>> {
        val page = when (val result = fetch(cursor)) {
            is ApiResult.Success -> result.value
            is ApiResult.Failure -> return result
        }
        var rows = page.rows
        if (page.total != total) {
            total = null
            var earlier = before(cursor)
            while (earlier != null && (ranked || rows.firstOrNull()?.let { id(it) in seenIds } != true)) {
                val readBack = when (val result = fetch(earlier)) {
                    is ApiResult.Success -> result.value
                    is ApiResult.Failure -> return result
                }
                // Pages from before and after a change do not join up.
                if (readBack.total != page.total) {
                    delay(DUPLICATE_PAGE_BACKOFF_MS)
                    return fetchUnseen(cursor, fetch)
                }
                rows = readBack.rows + rows
                earlier = before(earlier)
            }
        }
        val unseen = rows.distinctBy(id).filterNot { id(it) in seenIds }
        // With no rows to show for it, back off before the idle tail asks again.
        if (unseen.isEmpty() && page.append == AppendState.Idle) delay(DUPLICATE_PAGE_BACKOFF_MS)
        return ApiResult.Success(LoadedPage(unseen, page.total, page.nextCursor))
    }
}

internal fun <T> PagedState<T>.withFirstPage(page: LoadedPage<*, *>, items: List<T>, silent: Boolean = false) =
    copy(
        content = IglooRailState.Loaded(items),
        append = page.append,
        total = page.total,
        contentGeneration = if (silent) contentGeneration else contentGeneration + 1,
    )

internal fun <T> PagedState<T>.withAppend(page: LoadedPage<*, *>, items: List<T>) = copy(
    content = IglooRailState.Loaded(items),
    append = page.append,
    total = page.total,
    appendGeneration = appendGeneration + 1,
)

/**
 * [present] derives what the list draws from every loaded row (a track list adds letter headings),
 * which is why an append re-presents the whole list rather than growing it.
 */
class PagedLoader<S, C : Any, T, R>(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<S>,
    private val read: (S) -> PagedState<R>,
    private val write: (S, PagedState<R>) -> S,
    id: (T) -> Long,
    private val present: (List<T>) -> List<R>,
    private val firstCursor: C,
    private val fetch: suspend (cursor: C) -> ApiResult<LoadedPage<C, T>>,
    /** [previousPage] for an endpoint that pages by number, see [PageJoiner]. */
    before: (C) -> C?,
    ranked: Boolean = false,
    private val onFirstPageStarted: (S, userInitiated: Boolean) -> S = { s, _ -> s },
    private val onFirstPageLoaded: (S) -> S = { it },
    private val onFirstPageFailed: (S, message: String, hadContent: Boolean) -> S = { s, _, _ -> s },
) {
    /** Null once the last page is loaded. */
    var cursor: C? = firstCursor
        private set
    private val pages = PageJoiner(id, before, ranked)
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
                    pages.restart(page)
                    loaded = page.rows
                    update({ it.withFirstPage(page, present(loaded)) }, onFirstPageLoaded)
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
        val next = cursor ?: return
        val startedIn = generation
        update({ it.copy(append = AppendState.Loading) })
        job = scope.launch {
            val result = pages.fetchUnseen(next, fetch)
            // A refresh can land between the request and its response; appending then would
            // resurrect a page belonging to a list that no longer exists.
            if (startedIn != generation) return@launch
            when (result) {
                is ApiResult.Success -> {
                    val page = result.value
                    cursor = page.nextCursor
                    pages.add(page)
                    loaded = loaded + page.rows
                    update({ it.withAppend(page, present(loaded)) })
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
    private val loaders: Map<Tab, PagedLoader<S, *, *, *>>,
    private val canLoad: () -> Boolean = { true },
) {
    private var tabJob: Job? = null

    val selected: PagedLoader<S, *, *, *> get() = loaders.getValue(tabOf(state.value))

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
