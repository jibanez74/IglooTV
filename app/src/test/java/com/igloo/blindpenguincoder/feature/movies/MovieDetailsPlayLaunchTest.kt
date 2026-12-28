package com.igloo.blindpenguincoder.feature.movies

import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.repository.audioStreamJson
import com.igloo.blindpenguincoder.data.repository.jsonResponse
import com.igloo.blindpenguincoder.data.repository.movieDetailsJson
import com.igloo.blindpenguincoder.data.repository.technicalDetailsJson
import com.igloo.blindpenguincoder.data.repository.videoStreamJson
import com.igloo.blindpenguincoder.data.repository.watchProgressJson
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.http.HttpStatusCode

@OptIn(ExperimentalCoroutinesApi::class)
class MovieDetailsPlayLaunchTest : MovieDetailsTestHarness() {
    /** A fixture whose default track the automatic audio conversion does not cover. */
    private val truehdTechnical: MockRequestHandler = {
        jsonResponse(technicalDetailsJson(audioStreams = listOf(audioStreamJson(codec = "truehd"))))
    }

    private suspend fun MovieDetailsViewModel.awaitTracksResolved() {
        uiState.first {
            (it.details as? DetailsState.Loaded)
                ?.value?.playbackSettings?.selectedAudioId != null
        }
    }

    private suspend fun MovieDetailsViewModel.requestAndAwaitLaunch() =
        kotlinx.coroutines.coroutineScope {
            val launch = async { playRequests.first() }
            requestPlayback()
            launch.await()
        }

    @Test
    fun `nothing launches before the details load`() = runTest {
        val viewModel = viewModel(routedHttp())

        viewModel.requestPlayback()
        assertNull(viewModel.uiState.value.playbackNotice)
    }

    @Test
    fun `a playable movie launches with the resolved tracks and resume position`() = runTest {
        val progress = watchProgressJson(progressSec = 1800.0, durationSec = 10200.0)
        val viewModel = viewModel(routedHttp(progress = { jsonResponse(progress) }))
        viewModel.open(1)
        viewModel.awaitTracksResolved()

        val request = viewModel.requestAndAwaitLaunch()

        assertEquals(PlaybackMediaRef.Movie(1), request.media)
        assertEquals("Heat", request.title)
        assertEquals("video/x-matroska", request.mimeType)
        assertEquals(PlaybackMode.Direct, request.mode)
        assertEquals(0, request.audioTypeIndex)
        assertNull(request.subtitleTypeIndex)
        assertEquals(1800.0, request.resumeAtSec)
        assertEquals(10200.0, request.durationSec)
        assertNull(viewModel.uiState.value.playbackNotice)
    }

    @Test
    fun `an undecodable audio track blocks the launch onto the details notice`() = runTest {
        val viewModel = viewModel(routedHttp(technical = truehdTechnical)) { _, _ -> false }
        viewModel.open(1)
        viewModel.awaitTracksResolved()

        viewModel.requestPlayback()

        val notice = requireNotNull(viewModel.uiState.value.playbackNotice)
        assertTrue(notice.contains("Dolby TrueHD"))
        assertTrue(notice.contains("English · 5.1 surround"))
        assertTrue(notice.contains("Playback Settings"))
    }

    @Test
    fun `an undecodable video blocks a direct launch onto the details notice`() = runTest {
        val technical = technicalDetailsJson(
            mimeType = "video/x-msvideo",
            videoStreams = listOf(videoStreamJson(codec = "msmpeg4v3", width = 512, height = 384)),
        )
        val viewModel = viewModel(routedHttp(technical = { jsonResponse(technical) }), canPlayVideoMime = { false })
        viewModel.open(1)
        viewModel.awaitTracksResolved()

        viewModel.requestPlayback()

        val notice = requireNotNull(viewModel.uiState.value.playbackNotice)
        assertTrue(notice.contains("DivX 3"))
        assertTrue(notice.contains("Playback Settings"))
    }

    /**
     * DTS-family tracks are the engine's Remux conversion's to handle, so the gate lets them by.
     */
    @Test
    fun `a dts track launches under direct even with no decoder or passthrough`() = runTest {
        // The fixture's default track is DTS-HD MA 5.1.
        val viewModel = viewModel(routedHttp()) { _, _ -> false }
        viewModel.open(1)
        viewModel.awaitTracksResolved()

        val request = viewModel.requestAndAwaitLaunch()

        assertEquals(PlaybackMode.Direct, request.mode)
        assertEquals("dts", request.selectedAudioTrack?.codec)
        assertNull(viewModel.uiState.value.playbackNotice)
    }

    @Test
    fun `an HLS mode launches carrying the profile the user chose`() = runTest {
        val viewModel = viewModel(routedHttp())
        viewModel.open(1)
        viewModel.awaitTracksResolved()
        viewModel.selectPlaybackMode(PlaybackMode.P1080Mbps8)

        val request = viewModel.requestAndAwaitLaunch()

        assertEquals(PlaybackMode.P1080Mbps8, request.mode)
        assertNull(viewModel.uiState.value.playbackNotice)
    }

    @Test
    fun `a refusal stays on the page and closing the page drops it`() = runTest {
        val viewModel = viewModel(routedHttp(technical = truehdTechnical)) { _, _ -> false }
        viewModel.open(1)
        viewModel.awaitTracksResolved()
        viewModel.requestPlayback()
        assertTrue(requireNotNull(viewModel.uiState.value.playbackNotice).contains("Dolby TrueHD"))
        assertNull(viewModel.uiState.value.mutationNotice)

        viewModel.close()

        assertNull(viewModel.uiState.value.playbackNotice)
        assertNull(viewModel.uiState.value.mutationNotice)
    }

    @Test
    fun `a failed preparation stays on the page and closing the page drops it`() = runTest {
        val http = routedHttp(
            technical = { jsonResponse("""{"error":true,"message":"Probe failed"}""", HttpStatusCode.InternalServerError) },
        )
        val viewModel = viewModel(http) { _, _ -> true }
        viewModel.open(1)
        advanceUntilIdle()
        viewModel.requestPlayback()
        advanceUntilIdle()

        val notice = requireNotNull(viewModel.uiState.value.playbackNotice)
        assertTrue(notice.contains("Press Play to retry preparation."))
        assertNull(viewModel.uiState.value.mutationNotice)

        viewModel.close()

        assertNull(viewModel.uiState.value.playbackNotice)
    }

    @Test
    fun `one pending Play intent launches once after required reads arrive in any order`() =
        runTest {
            val orders = listOf(
                listOf("details", "technical", "progress"),
                listOf("progress", "details", "technical"),
                listOf("technical", "progress", "details"),
            )
            for (order in orders) {
                val gates = mapOf(
                    "details" to CompletableDeferred<Unit>(),
                    "technical" to CompletableDeferred(),
                    "progress" to CompletableDeferred(),
                )
                val http = routedHttp(
                    details = {
                        gates.getValue("details").await()
                        jsonResponse(movieDetailsJson())
                    },
                    technical = {
                        gates.getValue("technical").await()
                        jsonResponse(technicalDetailsJson())
                    },
                    progress = {
                        gates.getValue("progress").await()
                        jsonResponse(watchProgressJson(progressSec = 900.0, durationSec = 7200.0))
                    },
                )
                val viewModel = viewModel(http)
                val launches = mutableListOf<com.igloo.blindpenguincoder.playback.model.VideoPlayRequest>()
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.playRequests.collect { launches += it }
                }

                viewModel.open(1)
                viewModel.requestPlayback()
                viewModel.requestPlayback()
                order.forEachIndexed { index, read ->
                    gates.getValue(read).complete(Unit)
                    // Drain only currently runnable work. Advancing virtual time while another
                    // response is intentionally gated would fire the client's request timeout.
                    runCurrent()
                    if (index == order.lastIndex && launches.isEmpty()) {
                        error("No launch for $order; state=${viewModel.uiState.value}")
                    }
                    assertEquals(
                        "order=$order completed=$read",
                        if (index == order.lastIndex) 1 else 0,
                        launches.size,
                    )
                }
                assertEquals(900.0, launches.single().resumeAtSec)
            }
        }

    @Test
    fun `cached failed reads retry together and only fresh responses can launch`() = runTest {
        var technicalAttempts = 0
        var progressAttempts = 0
        val releaseTechnicalRetry = CompletableDeferred<Unit>()
        val releaseProgressRetry = CompletableDeferred<Unit>()
        val http = routedHttp(
            technical = {
                technicalAttempts += 1
                when (technicalAttempts) {
                    1 -> jsonResponse(technicalDetailsJson())
                    2 -> jsonResponse(
                        """{"error":true,"message":"Probe failed"}""",
                        HttpStatusCode.InternalServerError,
                    )
                    else -> {
                        releaseTechnicalRetry.await()
                        jsonResponse(
                            technicalDetailsJson(audioStreams = listOf(audioStreamJson(id = 99, language = "spa"))),
                        )
                    }
                }
            },
            progress = {
                progressAttempts += 1
                when (progressAttempts) {
                    1 -> jsonResponse(watchProgressJson(progressSec = 1800.0, durationSec = 7200.0))
                    2 -> jsonResponse(
                        """{"error":true,"message":"Progress failed"}""",
                        HttpStatusCode.InternalServerError,
                    )
                    else -> {
                        releaseProgressRetry.await()
                        jsonResponse(watchProgressJson(progressSec = 3600.0, durationSec = 7200.0))
                    }
                }
            },
        )
        val viewModel = viewModel(http) { _, _ -> true }
        val launches = mutableListOf<com.igloo.blindpenguincoder.playback.model.VideoPlayRequest>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.playRequests.collect { launches += it }
        }

        viewModel.open(1)
        advanceUntilIdle()
        viewModel.refresh()
        advanceUntilIdle()

        assertEquals(2, technicalAttempts)
        assertEquals(2, progressAttempts)
        viewModel.requestPlayback()
        runCurrent()

        assertTrue(launches.isEmpty())
        assertEquals(3, technicalAttempts)
        assertEquals(3, progressAttempts)

        releaseTechnicalRetry.complete(Unit)
        runCurrent()
        assertTrue(launches.isEmpty())

        releaseProgressRetry.complete(Unit)
        runCurrent()
        assertEquals(3, technicalAttempts)
        assertEquals(3, progressAttempts)
        assertEquals(1, launches.size)
        assertEquals(3600.0, launches.single().resumeAtSec)
        assertEquals("Spanish · 5.1 surround", launches.single().selectedAudioTrack?.label)
    }

    // §11.8.3
    @Test
    fun `a movie launches with its trailers and every play asks for its own list`() = runTest {
        var asked = 0
        val http = routedHttp(
            preroll = {
                asked += 1
                jsonResponse(if (asked == 1) prerollJson("first", "second") else prerollJson("third"))
            },
        )
        val viewModel = viewModel(http)
        viewModel.open(1)
        viewModel.awaitTracksResolved()

        val first = viewModel.requestAndAwaitLaunch()
        val second = viewModel.requestAndAwaitLaunch()

        assertEquals(listOf("first", "second"), first.preroll.map { it.youtubeKey })
        assertEquals(listOf("third"), second.preroll.map { it.youtubeKey })
    }

    @Test
    fun `a failed trailer list never holds the movie`() = runTest {
        val http = routedHttp(preroll = { jsonResponse("""{"error":true,"message":"x"}""", HttpStatusCode.InternalServerError) })
        val viewModel = viewModel(http)
        viewModel.open(1)
        viewModel.awaitTracksResolved()

        val request = viewModel.requestAndAwaitLaunch()

        assertTrue(request.preroll.isEmpty())
        assertNull(viewModel.uiState.value.playbackNotice)
    }

    @Test
    fun `a slow trailer list holds the movie for three seconds at most`() = runTest {
        val http = routedHttp(preroll = { CompletableDeferred<Unit>().await(); error("never answers") })
        val viewModel = viewModel(http)
        val launches = mutableListOf<com.igloo.blindpenguincoder.playback.model.VideoPlayRequest>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.playRequests.collect { launches += it }
        }
        viewModel.open(1)
        viewModel.awaitTracksResolved()

        viewModel.requestPlayback()
        advanceTimeBy(2_900)
        assertTrue(launches.isEmpty())

        advanceTimeBy(200)
        assertTrue(launches.single().preroll.isEmpty())
    }

    @Test
    fun `a refresh that asks for the trailers again does not extend the wait`() = runTest {
        val releaseTechnical = CompletableDeferred<Unit>()
        val http = routedHttp(
            technical = {
                releaseTechnical.await()
                jsonResponse(technicalDetailsJson())
            },
            preroll = { CompletableDeferred<Unit>().await(); error("never answers") },
        )
        val viewModel = viewModel(http)
        val launches = mutableListOf<com.igloo.blindpenguincoder.playback.model.VideoPlayRequest>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.playRequests.collect { launches += it }
        }
        viewModel.open(1)
        viewModel.requestPlayback()
        advanceTimeBy(3_100)

        viewModel.refresh()
        releaseTechnical.complete(Unit)
        runCurrent()

        assertTrue(launches.single().preroll.isEmpty())
    }
}
