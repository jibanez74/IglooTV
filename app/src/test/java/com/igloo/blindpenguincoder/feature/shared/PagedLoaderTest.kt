package com.igloo.blindpenguincoder.feature.shared

import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.AppError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A library that changes between two pages, as a scan changes it. */
@OptIn(ExperimentalCoroutinesApi::class)
class PagedLoaderTest {

    private class Library(var ids: List<Long>) {
        val requested = mutableListOf<Long>()
        var failing = emptySet<Long>()
        var beforeRequest: (Long) -> Unit = {}

        fun page(number: Long): ApiResult<LoadedPage<Long, Long>> {
            beforeRequest(number)
            requested += number
            if (number in failing) return ApiResult.Failure(AppError.Network)
            val rows = ids.drop(((number - 1) * PER_PAGE).toInt()).take(PER_PAGE)
            val totalPages = (ids.size + PER_PAGE - 1L) / PER_PAGE
            return ApiResult.Success(pageNumberedPage(rows, number, ids.size.toLong(), totalPages))
        }
    }

    private fun TestScope.loaderOver(library: Library): PagedLoader<PagedState<Long>, Long, Long, Long> {
        val loader = PagedLoader<PagedState<Long>, Long, Long, Long>(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            state = MutableStateFlow(PagedState()),
            read = { it },
            write = { _, paged -> paged },
            id = { it },
            present = { it },
            firstCursor = FIRST_PAGE,
            fetch = library::page,
            before = ::previousPage,
        )
        loader.ensureLoaded()
        return loader
    }

    @Test
    fun `rows a deletion pulled onto a loaded page are still listed, in order`() = runTest {
        val library = Library((1L..16L).toList())
        val loader = loaderOver(library)

        library.ids -= listOf(1L, 2L)
        loader.loadMore()

        assertEquals((1L..10L).toList(), loader.loaded)
        assertEquals(listOf(1L, 2L, 1L), library.requested)

        loader.loadMore()
        loader.loadMore()
        assertEquals((1L..16L).toList(), loader.loaded)
        assertEquals(AppendState.End, loader.paged.append)
    }

    @Test
    fun `it reads back over as many pages as the deletion emptied`() = runTest {
        val library = Library((1L..20L).toList())
        val loader = loaderOver(library)
        loader.loadMore()
        loader.loadMore()

        library.ids -= (1L..10L).toSet()
        loader.loadMore()

        assertEquals((1L..20L).toList(), loader.loaded)
        assertEquals(listOf(4L, 3L, 2L, 1L), library.requested.takeLast(4))
        assertEquals(AppendState.End, loader.paged.append)
    }

    @Test
    fun `a deletion that an addition hides from the count is found too`() = runTest {
        val library = Library((1L..12L).toList())
        val loader = loaderOver(library)

        library.ids = library.ids - listOf(1L, 2L) + listOf(13L, 14L)
        loader.loadMore()

        assertEquals((1L..10L).toList(), loader.loaded)
        assertEquals(12L, loader.paged.total)
    }

    @Test
    fun `rows an addition pushed down are not listed twice`() = runTest {
        val library = Library((1L..12L).toList())
        val loader = loaderOver(library)

        library.ids = listOf(101L, 102L) + library.ids
        loader.loadMore()
        loader.loadMore()

        assertEquals((1L..10L).toList(), loader.loaded)
        assertEquals(listOf(1L, 2L, 3L, 2L), library.requested)
    }

    @Test
    fun `a library that changes during the read back is read again, not joined up wrong`() = runTest {
        val library = Library((1L..10L).toList())
        val loader = loaderOver(library)

        library.ids -= listOf(1L, 2L)
        library.beforeRequest = { number -> if (number == 1L) library.ids = listOf(100L) + (3L..10L) }
        loader.loadMore()
        advanceUntilIdle()
        assertEquals((1L..4L).toList(), loader.loaded)
        assertEquals(AppendState.Idle, loader.paged.append)
        assertEquals(1, loader.paged.appendGeneration)

        loader.loadMore()
        loader.loadMore()
        assertEquals((1L..4L) + listOf(100L) + (5L..10L), loader.loaded)
        assertEquals(AppendState.End, loader.paged.append)
    }

    @Test
    fun `a read back that fails leaves the page to Retry, which reads back again`() = runTest {
        val library = Library((1L..12L).toList())
        val loader = loaderOver(library)

        library.ids -= 1L
        library.failing = setOf(1L)
        loader.loadMore()
        assertEquals((1L..4L).toList(), loader.loaded)
        assertTrue(loader.paged.append is AppendState.Error)

        library.failing = emptySet()
        loader.retryAppend()
        assertEquals((1L..9L).toList(), loader.loaded)
        assertEquals(11L, loader.paged.total)
    }

    private companion object {
        const val PER_PAGE = 4
    }
}
