package com.igloo.blindpenguincoder.feature.library

import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.data.repository.TestHttp
import com.igloo.blindpenguincoder.feature.shared.PagedState
import com.igloo.blindpenguincoder.feature.shared.TAB_SWITCH_DEBOUNCE_MS
import com.igloo.blindpenguincoder.playback.model.MusicPlayRequest
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.request.HttpRequestData
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy

/** Records what a library pane actually asked the backend for, so the paging can be asserted. */
internal class RoutedHttp {
    val paths = mutableListOf<String>()
    val libraryPages = mutableListOf<String>()
    val likedPages = mutableListOf<String>()

    /** `"genreId:page"` per request, so the path and the cursor assert together. */
    val genrePages = mutableListOf<String>()
    val perPages = mutableListOf<String>()
    val sorts = mutableListOf<String>()
    lateinit var test: TestHttp
}

/**
 * Routes one library's endpoints under `/api/[resource]` — stats, genres, the library, one
 * genre's list and, where [liked] is given, the liked list; any other request fails the test.
 *
 * The mock engine is put on the caller's test scheduler so a response and the view model share
 * one clock; on its production default a real thread hop escapes `runTest` and every assertion
 * would read state that has not been written yet.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.routedLibraryHttp(
    resource: String,
    stats: MockRequestHandler,
    genres: MockRequestHandler,
    library: MockRequestHandler,
    genreList: MockRequestHandler,
    liked: MockRequestHandler?,
): RoutedHttp {
    val routed = RoutedHttp()
    val genreListPath = Regex("/api/$resource/genres/(\\d+)/$resource")
    fun recordListParams(request: HttpRequestData) {
        routed.perPages += request.url.parameters["per_page"].orEmpty()
        routed.sorts += request.url.parameters["sort"].orEmpty()
    }
    routed.test = TestHttp(UnconfinedTestDispatcher(testScheduler)) { request ->
        val path = request.url.encodedPath
        routed.paths += path
        val genreId = genreListPath.matchEntire(path)?.groupValues?.get(1)
        when {
            path == "/api/$resource/stats" -> stats(request)
            path == "/api/$resource/genres" -> genres(request)
            path == "/api/$resource/library" -> {
                routed.libraryPages += request.page()
                recordListParams(request)
                library(request)
            }
            liked != null && path == "/api/$resource/liked" -> {
                routed.likedPages += request.page()
                recordListParams(request)
                liked(request)
            }
            genreId != null -> {
                routed.genrePages += "$genreId:${request.page()}"
                recordListParams(request)
                genreList(request)
            }
            else -> error("unexpected request to $path")
        }
    }
    return routed
}

/**
 * A tab taking focus and being stayed on: [select], plus the debounce it waits out. Tests
 * about the debounce itself select and drive the clock themselves.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.afterTabDebounce(select: () -> Unit) {
    select()
    // Past the debounce and no further: `advanceUntilIdle` here would run the virtual clock
    // into the client's request timeout in the tests that deliberately hold a response open.
    advanceTimeBy(TAB_SWITCH_DEBOUNCE_MS + 1)
}

internal fun TestScope.landOn(model: LibraryViewModel, tab: LibraryTab) = afterTabDebounce { model.selectTab(tab) }

internal fun LibraryUiState.gridIds(): List<Long> =
    (paged.content as IglooRailState.Loaded).items.map { it.id }

internal fun HttpRequestData.page(): String = url.parameters["page"].orEmpty()

/** The rows a loaded list holds; a test that reads them has already driven the list to Loaded. */
internal fun <T> PagedState<T>.items(): List<T> = (content as IglooRailState.Loaded).items

/** Collects a pane's play requests for the rest of the test; cancel the job when done. */
internal fun TestScope.collectPlayRequests(
    playRequests: Flow<MusicPlayRequest>,
): Pair<MutableList<MusicPlayRequest>, Job> {
    val requests = mutableListOf<MusicPlayRequest>()
    val job = launch(UnconfinedTestDispatcher(testScheduler)) { playRequests.collect { requests += it } }
    return requests to job
}
