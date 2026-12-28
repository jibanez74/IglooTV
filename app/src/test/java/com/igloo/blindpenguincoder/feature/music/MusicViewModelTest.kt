package com.igloo.blindpenguincoder.feature.music

import com.igloo.blindpenguincoder.MainDispatcherRule
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.data.api.TracksCursor
import com.igloo.blindpenguincoder.data.repository.TestHttp
import com.igloo.blindpenguincoder.data.repository.albumsJson
import com.igloo.blindpenguincoder.data.repository.jsonResponse
import com.igloo.blindpenguincoder.data.repository.musicStatsJson
import com.igloo.blindpenguincoder.data.repository.musiciansJson
import com.igloo.blindpenguincoder.data.repository.serverError
import com.igloo.blindpenguincoder.data.repository.shuffleTracksJson
import com.igloo.blindpenguincoder.data.repository.simpleAlbumJson
import com.igloo.blindpenguincoder.data.repository.simpleMusicianJson
import com.igloo.blindpenguincoder.data.repository.trackListItemJson
import com.igloo.blindpenguincoder.data.repository.tracksJson
import com.igloo.blindpenguincoder.feature.library.afterTabDebounce
import com.igloo.blindpenguincoder.feature.library.collectPlayRequests
import com.igloo.blindpenguincoder.feature.library.items
import com.igloo.blindpenguincoder.feature.shared.AppendState
import com.igloo.blindpenguincoder.feature.shared.TAB_SWITCH_DEBOUNCE_MS
import com.igloo.blindpenguincoder.playback.model.MusicQueueSource
import io.ktor.client.engine.mock.MockRequestHandler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The grids page by `page`/`per_page`, the track list by cursor. */
@OptIn(ExperimentalCoroutinesApi::class)
class MusicViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private class RoutedHttp {
        val musicianPages = mutableListOf<String>()
        val albumPages = mutableListOf<String>()
        val trackCursors = mutableListOf<String>()
        val perPages = mutableListOf<String>()
        var shuffleCalls = 0
        var statsCalls = 0
        lateinit var test: TestHttp
    }

    private fun TestScope.routedHttp(
        musicians: MockRequestHandler =
            { jsonResponse(musiciansPage(1, totalPages = 1, ids = 1L..3L)) },
        albums: MockRequestHandler = { jsonResponse(albumsPage(1, totalPages = 1, ids = 1L..3L)) },
        tracks: MockRequestHandler =
            { jsonResponse(tracksPage(ids = 1L..3L, total = 3)) },
        shuffle: MockRequestHandler =
            { jsonResponse(shuffleTracksJson(trackListItemJson(id = 7, title = "Seven"))) },
    ): RoutedHttp {
        val routed = RoutedHttp()
        routed.test = TestHttp(UnconfinedTestDispatcher(testScheduler)) { request ->
            val path = request.url.encodedPath
            when (path) {
                "/api/music/stats" -> {
                    routed.statsCalls += 1
                    jsonResponse(musicStatsJson(albums = 90, tracks = 5, musicians = 60))
                }
                "/api/music/musicians" -> {
                    routed.musicianPages += request.url.parameters["page"].orEmpty()
                    routed.perPages += request.url.parameters["per_page"].orEmpty()
                    musicians(request)
                }
                "/api/music/albums" -> {
                    routed.albumPages += request.url.parameters["page"].orEmpty()
                    routed.perPages += request.url.parameters["per_page"].orEmpty()
                    albums(request)
                }
                "/api/music/tracks" -> {
                    routed.trackCursors += request.url.parameters["after"] ?: "no cursor"
                    tracks(request)
                }
                "/api/music/tracks/shuffle" -> {
                    routed.shuffleCalls += 1
                    shuffle(request)
                }
                else -> error("unexpected request to $path")
            }
        }
        return routed
    }

    private fun musiciansPage(number: Long, totalPages: Long, ids: LongRange) =
        musiciansJson(ids.map { simpleMusicianJson(id = it, name = "Musician $it") }, 60, number, 48, totalPages)

    private fun albumsPage(number: Long, totalPages: Long, ids: LongRange) =
        albumsJson(ids.map { simpleAlbumJson(id = it, title = "Album $it") }, 90, number, 48, totalPages)

    private fun tracksPage(ids: LongRange, total: Long, nextCursor: String? = null) =
        tracksJson(ids.map { trackListItemJson(id = it, title = "Track $it") }, total, nextCursor = nextCursor)

    /** The host's start effect fires the first load; `init` fetches nothing. */
    private fun loaded(http: RoutedHttp) = MusicViewModel(http.test.musicRepository).also { it.refresh() }

    private fun TestScope.landOn(model: MusicViewModel, tab: MusicTab) = afterTabDebounce { model.selectTab(tab) }

    /** A lambda bound to the wrong method would pass every other suite. */
    @Test
    fun `the pane's actions are bound to the view model's methods`() = runTest {
        val http = routedHttp(
            albums = { request ->
                val page = request.url.parameters["page"]!!.toLong()
                jsonResponse(albumsPage(page, totalPages = 2, ids = (page * 10)..(page * 10 + 2)))
            },
        )
        val model = loaded(http)
        val liked = mutableListOf<Long>()
        val actions = model.actions(onToggleLike = { liked += it })
        val (requests, job) = collectPlayRequests(model.playRequests)

        actions.onRefresh()
        assertEquals(listOf("1", "1"), http.musicianPages)
        assertEquals(2, http.statsCalls)

        actions.onRetryFirstPage()
        assertEquals(listOf("1", "1", "1"), http.musicianPages)

        actions.onPressTab(MusicTab.Albums)
        assertEquals(listOf("1"), http.albumPages)

        actions.onLoadMore()
        assertEquals(listOf("1", "2"), http.albumPages)

        afterTabDebounce { actions.onSelectTab(MusicTab.Tracks) }
        assertEquals(listOf(""), http.trackCursors)

        actions.onPlayTrack(2)
        assertEquals(2L, requests.single().let { it.tracks[it.startIndex].id })

        actions.onPlayAll()
        assertEquals(0, requests.last().startIndex)
        assertEquals(2, requests.size)

        actions.onShuffleAll()
        assertEquals(1, http.shuffleCalls)

        actions.onToggleLike(5)
        assertEquals(listOf(5L), liked)
        job.cancel()
    }

    @Test
    fun `start loads the stats and the selected tab only`() = runTest {
        val http = routedHttp()
        val model = loaded(http)

        assertEquals(1, http.statsCalls)
        assertEquals(listOf("1"), http.musicianPages)
        assertEquals(listOf("48"), http.perPages)
        assertTrue(http.albumPages.isEmpty())
        assertTrue(http.trackCursors.isEmpty())
        assertEquals(listOf(1L, 2L, 3L), model.uiState.value.musicians.items().map { it.id })
        assertEquals(60L, model.uiState.value.musicians.total)
        assertEquals(AppendState.End, model.uiState.value.musicians.append)
        assertTrue(model.uiState.value.albums.content is IglooRailState.Loading)
        assertEquals(90L, model.uiState.value.stats?.totalAlbums)
    }

    @Test
    fun `a second start keeps the pages and re-reads only the stats`() = runTest {
        val http = routedHttp()
        val model = loaded(http)

        model.refresh()

        assertEquals(2, http.statsCalls)
        assertEquals(listOf("1"), http.musicianPages)
    }

    @Test
    fun `a tab taking focus highlights at once but waits out the debounce before requesting`() = runTest {
        val http = routedHttp()
        val model = loaded(http)

        model.selectTab(MusicTab.Albums)
        assertEquals(MusicTab.Albums, model.uiState.value.tab)
        advanceTimeBy(TAB_SWITCH_DEBOUNCE_MS - 1)
        assertTrue(http.albumPages.isEmpty())

        advanceTimeBy(2)
        assertEquals(listOf("1"), http.albumPages)
        assertEquals(listOf(1L, 2L, 3L), model.uiState.value.albums.items().map { it.id })
    }

    @Test
    fun `a tab crossed on the way to another requests nothing`() = runTest {
        val http = routedHttp()
        val model = loaded(http)

        model.selectTab(MusicTab.Albums)
        advanceTimeBy(TAB_SWITCH_DEBOUNCE_MS / 2)
        landOn(model, MusicTab.Tracks)

        assertTrue(http.albumPages.isEmpty())
        assertEquals(listOf(""), http.trackCursors)
    }

    @Test
    fun `a press loads at once and a loaded tab is never re-requested`() = runTest {
        val http = routedHttp()
        val model = loaded(http)

        model.pressTab(MusicTab.Tracks)
        assertEquals(listOf(""), http.trackCursors)

        landOn(model, MusicTab.Musicians)
        landOn(model, MusicTab.Tracks)
        model.pressTab(MusicTab.Musicians)

        assertEquals(listOf("1"), http.musicianPages)
        assertEquals(listOf(""), http.trackCursors)
        assertEquals(MusicTab.Musicians, model.uiState.value.tab)
    }

    @Test
    fun `a failed first page is an error card on that tab and Retry re-requests it`() = runTest {
        var fail = true
        val http = routedHttp(albums = {
            if (fail) serverError()
            else jsonResponse(albumsPage(1, totalPages = 1, ids = 5L..6L))
        })
        val model = loaded(http)

        landOn(model, MusicTab.Albums)
        assertTrue(model.uiState.value.albums.content is IglooRailState.Error)
        assertEquals(listOf(1L, 2L, 3L), model.uiState.value.musicians.items().map { it.id })
        assertNull(model.uiState.value.notice)

        fail = false
        model.retryFirstPage()

        assertEquals(listOf("1", "1"), http.albumPages)
        assertEquals(listOf(5L, 6L), model.uiState.value.albums.items().map { it.id })
        assertEquals(1, model.uiState.value.albums.contentGeneration)
    }

    @Test
    fun `load more pages the selected grid by page and dedupes and ends at the last page`() = runTest {
        val http = routedHttp(musicians = {
            when (it.url.parameters["page"]) {
                "1" -> jsonResponse(musiciansPage(1, totalPages = 2, ids = 1L..3L))
                else -> jsonResponse(musiciansPage(2, totalPages = 2, ids = 3L..5L))
            }
        })
        val model = loaded(http)
        assertEquals(AppendState.Idle, model.uiState.value.musicians.append)

        model.loadMore()
        model.loadMore()

        assertEquals(listOf("1", "2"), http.musicianPages)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), model.uiState.value.musicians.items().map { it.id })
        assertEquals(AppendState.End, model.uiState.value.musicians.append)
        assertEquals(1, model.uiState.value.musicians.appendGeneration)
    }

    @Test
    fun `the track list pages by cursor and rebuilds its letter headers across the boundary`() = runTest {
        val http = routedHttp(tracks = {
            when (it.url.parameters["after"]) {
                "" -> jsonResponse(tracksJson(listOf(trackListItemJson(1, "Abbey Road"), trackListItemJson(2, "Across")), 4, nextCursor = "2:Across"))
                else -> jsonResponse(tracksJson(listOf(trackListItemJson(3, "Act"), trackListItemJson(4, "Blackbird")), 4))
            }
        })
        val model = loaded(http)
        model.pressTab(MusicTab.Tracks)

        model.loadMore()

        assertEquals(listOf("", "2:Across"), http.trackCursors)
        val entries = model.uiState.value.tracks.items()
        assertEquals(
            listOf("A", "Abbey Road", "Across", "Act", "B", "Blackbird"),
            entries.map { if (it is TracksEntry.Letter) it.letter else (it as TracksEntry.Track).track.title },
        )
        assertEquals(AppendState.End, model.uiState.value.tracks.append)
        assertEquals(4L, model.uiState.value.tracks.total)
    }

    @Test
    fun `the count is never fewer than the tracks on screen when some were deleted since`() = runTest {
        val http = routedHttp(tracks = {
            when (it.url.parameters["after"]) {
                "" -> jsonResponse(tracksPage(ids = 1L..3L, total = 6, nextCursor = "3:Track 3"))
                else -> jsonResponse(tracksPage(ids = 4L..6L, total = 3))
            }
        })
        val model = loaded(http)
        model.pressTab(MusicTab.Tracks)

        model.loadMore()

        // A cursor keeps its place, so the changed total asks for nothing again.
        assertEquals(listOf("", "3:Track 3"), http.trackCursors)
        assertEquals(6, model.uiState.value.selectedLoadedCount)
        assertEquals(6L, model.uiState.value.selectedTotal)
    }

    /** Before Igloo#494 the server ignored `after` and sent no `next_cursor`. */
    @Test
    fun `an older server without cursors still lists every track`() = runTest {
        val http = routedHttp(tracks = {
            val offset = requireNotNull(it.url.parameters["offset"]).toLong()
            val ids = (offset + 1)..minOf(offset + 3, 7)
            jsonResponse(tracksJson(ids.map { id -> trackListItemJson(id, "Track $id") }, total = 7, hasMore = ids.last < 7))
        })
        val model = loaded(http)
        model.pressTab(MusicTab.Tracks)
        val (requests, job) = collectPlayRequests(model.playRequests)

        model.loadMore()
        model.playAll()
        assertEquals(TracksCursor(offset = 6), (requests.single().source as MusicQueueSource.LibraryInOrder).next)

        model.loadMore()
        assertEquals(7, model.uiState.value.selectedLoadedCount)
        assertEquals(AppendState.End, model.uiState.value.tracks.append)
        job.cancel()
    }

    @Test
    fun `a failed append keeps the pages and becomes a Retry tail`() = runTest {
        val http = routedHttp(musicians = {
            when (it.url.parameters["page"]) {
                "1" -> jsonResponse(musiciansPage(1, totalPages = 2, ids = 1L..3L))
                else -> serverError()
            }
        })
        val model = loaded(http)

        model.loadMore()

        assertEquals(listOf(1L, 2L, 3L), model.uiState.value.musicians.items().map { it.id })
        assertTrue(model.uiState.value.musicians.append is AppendState.Error)

        model.retryAppend()
        assertEquals(listOf("1", "2", "2"), http.musicianPages)
    }

    @Test
    fun `refresh keeps the content on screen and reports a failure as a notice`() = runTest {
        var calls = 0
        val http = routedHttp(musicians = {
            calls += 1
            if (calls == 1) jsonResponse(musiciansPage(1, totalPages = 1, ids = 1L..3L))
            else serverError()
        })
        val model = loaded(http)

        model.reload()

        assertEquals(listOf(1L, 2L, 3L), model.uiState.value.musicians.items().map { it.id })
        assertTrue(model.uiState.value.notice != null)
        assertFalse(model.uiState.value.refreshing)
        assertEquals(2, http.statsCalls)
    }

    @Test
    fun `a row's play queues the loaded list from that row`() = runTest {
        val http = routedHttp()
        val model = loaded(http)
        model.pressTab(MusicTab.Tracks)
        val (requests, job) = collectPlayRequests(model.playRequests)

        model.playTrack(2)

        val request = requests.single()
        assertEquals(MusicQueueSource.TrackList, request.source)
        assertEquals(1, request.startIndex)
        assertEquals(listOf(1L, 2L, 3L), request.tracks.map { it.id })
        job.cancel()
    }

    @Test
    fun `play all queues the loaded rows and continues from their cursor`() = runTest {
        val http = routedHttp(tracks = { jsonResponse(tracksPage(ids = 1L..3L, total = 120, nextCursor = "3:Track 3")) })
        val model = loaded(http)
        model.pressTab(MusicTab.Tracks)
        val (requests, job) = collectPlayRequests(model.playRequests)

        model.playAll()

        assertEquals(MusicQueueSource.LibraryInOrder(TracksCursor("3:Track 3", offset = 3), total = 120), requests.single().source)
        assertEquals(listOf(1L, 2L, 3L), requests.single().tracks.map { it.id })
        job.cancel()
    }

    @Test
    fun `shuffle all fetches a batch, shows the wait, and launches the shuffle queue`() = runTest {
        val http = routedHttp()
        val model = loaded(http)
        val (requests, job) = collectPlayRequests(model.playRequests)

        model.shuffleAll()

        assertEquals(1, http.shuffleCalls)
        assertFalse(model.uiState.value.shufflePending)
        assertEquals(MusicQueueSource.LibraryShuffle, requests.single().source)
        assertEquals(listOf(7L), requests.single().tracks.map { it.id })
        job.cancel()
    }

    @Test
    fun `an empty shuffle batch or a failure is a notice, never a player`() = runTest {
        var empty = true
        val http = routedHttp(shuffle = {
            if (empty) jsonResponse(shuffleTracksJson())
            else serverError()
        })
        val model = loaded(http)
        val (requests, job) = collectPlayRequests(model.playRequests)

        model.shuffleAll()
        assertEquals("No tracks to shuffle.", model.uiState.value.notice)

        empty = false
        model.shuffleAll()
        assertTrue(model.uiState.value.notice!!.startsWith("Couldn't start shuffle"))
        assertTrue(requests.isEmpty())
        job.cancel()
    }
}
