@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import android.graphics.Typeface
import android.os.SystemClock
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.igloo.blindpenguincoder.ReleaseOnMainRule
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.model.WatchRoomStream
import com.igloo.blindpenguincoder.onMain
import com.igloo.blindpenguincoder.playback.hls.HLS_CAPACITY_RETRY_MAX_ATTEMPTS
import com.igloo.blindpenguincoder.playback.hls.HLS_SEEK_SETTLE_MS
import com.igloo.blindpenguincoder.playback.hls.HLS_SESSION_LOST_MAX_ATTEMPTS
import com.igloo.blindpenguincoder.playback.hls.HlsManifestResult
import com.igloo.blindpenguincoder.playback.hls.HlsSessionApi
import com.igloo.blindpenguincoder.playback.hls.HlsSessionSpec
import com.igloo.blindpenguincoder.playback.model.HlsAudioProfile
import com.igloo.blindpenguincoder.playback.model.PLAYBACK_FILE_CHANGED_MESSAGE
import com.igloo.blindpenguincoder.playback.model.PlayableAudioTrack
import com.igloo.blindpenguincoder.playback.model.PlayableSubtitleTrack
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.model.RoomPlayback
import com.igloo.blindpenguincoder.playback.model.SUBTITLES_UNAVAILABLE_MESSAGE
import com.igloo.blindpenguincoder.playback.model.TrackOption
import com.igloo.blindpenguincoder.playback.model.TransportCommand
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import com.igloo.blindpenguincoder.playback.model.VideoPlayerEvent
import com.igloo.blindpenguincoder.readOnMain
import com.igloo.blindpenguincoder.testVideoPlayRequest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Every URL points at TEST-NET (RFC 5737), which never answers, so a prepared source holds in
// BUFFERING and no assertion depends on decoding a frame.
@RunWith(AndroidJUnit4::class)
class ExoVideoPlayerEngineTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @get:Rule
    val releases = ReleaseOnMainRule()

    // Tracked first, so it is cancelled only after every engine has been released.
    private val stopScope = releases.track({ it.cancel() }) {
        CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }

    private class FakeHlsApi(private val pathPrefix: String = "") : HlsSessionApi {
        val fetched = mutableListOf<HlsSessionSpec>()
        val fetchedAtMs = mutableListOf<Long>()
        val stopped = mutableListOf<String>()
        val subtitleUrls = mutableListOf<String>()
        val queuedResults = ArrayDeque<HlsManifestResult>()
        var result: HlsManifestResult = HlsManifestResult.Ready("remux", 0.0)
        var throwOnFetch: (() -> Nothing)? = null
        var suspendedResult: CompletableDeferred<HlsManifestResult>? = null

        override suspend fun fetchHlsManifest(
            spec: HlsSessionSpec,
            keepalive: Boolean,
        ): HlsManifestResult {
            fetched += spec
            fetchedAtMs += SystemClock.elapsedRealtime()
            throwOnFetch?.invoke()
            return suspendedResult?.await() ?: queuedResults.removeFirstOrNull() ?: result
        }

        override suspend fun stopHlsSession(media: PlaybackMediaRef, sessionUuid: String) {
            stopped += sessionUuid
        }

        override fun hlsPlaylistUrl(spec: HlsSessionSpec): String =
            "https://203.0.113.1$pathPrefix/movies/${spec.media.id}/hls/${spec.profileId}/playlist.m3u8"

        override fun subtitleStreamUrl(media: PlaybackMediaRef, trackIndex: Int, startSec: Double): String {
            val query = if (startSec > 0.0) "?start=$startSec" else ""
            return "https://203.0.113.1$pathPrefix/movies/${media.id}/subtitles/$trackIndex/stream.mkv$query"
                .also { subtitleUrls += it }
        }
    }

    private fun playRequest(
        mode: PlaybackMode = PlaybackMode.Direct,
        videoCodec: String? = null,
        audioTracks: List<PlayableAudioTrack> = listOf(
            PlayableAudioTrack(label = "English · Surround", codec = "eac3", isDefault = true),
            PlayableAudioTrack(label = "Spanish · Stereo", codec = "aac"),
        ),
        subtitleTypeIndex: Int? = null,
        subtitleTracks: List<PlayableSubtitleTrack> = listOf(PlayableSubtitleTrack(label = "English")),
    ) = testVideoPlayRequest(
        mode = mode,
        videoCodec = videoCodec,
        subtitleTypeIndex = subtitleTypeIndex,
        audioTracks = audioTracks,
        subtitleTracks = subtitleTracks,
    )

    private fun engine(
        request: VideoPlayRequest = playRequest(),
        api: FakeHlsApi = FakeHlsApi(),
        canPlayAudioMime: (String, Int?) -> Boolean = { _, _ -> true },
        canPlayVideoMime: (String) -> Boolean = { true },
        hlsDataSourceFactory: DataSource.Factory = DefaultHttpDataSource.Factory(),
        progressiveDataSourceFactory: DataSource.Factory = DefaultHttpDataSource.Factory(),
    ): VideoPlayerEngine = releases.track({ it.release() }) {
        ExoVideoPlayerEngine(
            context = context,
            request = request,
            services = VideoPlaybackServices(
                progressiveDataSourceFactory = progressiveDataSourceFactory,
                hlsDataSourceFactory = hlsDataSourceFactory,
                directStreamUrl = { "https://203.0.113.1/movies/${it.id}/stream" },
                hlsSessionApi = api,
                canPlayVideoMime = canPlayVideoMime,
                canPlayAudioMime = canPlayAudioMime,
                stopScope = stopScope,
            ),
        )
    }

    private fun VideoPlayerEngine.errors(): List<VideoPlayerEvent.Error> =
        events.replayCache.filterIsInstance<VideoPlayerEvent.Error>()

    private fun VideoPlayerEngine.refusals(): List<String> =
        events.replayCache.filterIsInstance<VideoPlayerEvent.ModeRefused>().map { it.message }

    @Test
    fun aResumeOverHlsRewindsBeforeItsStartButAReconstructionDoesNot() {
        // A backend resume point lands mid-sentence, so the session starts a little before it.
        val resumeApi = FakeHlsApi()
        val resuming = engine(playRequest(mode = PlaybackMode.Remux), resumeApi)
        onMain { resuming.startPlayback(600.0, initialPlayWhenReady = true, rewindOnResume = true) }
        waitFor("the resume manifest") { resumeApi.fetched.isNotEmpty() }
        assertEquals(590, resumeApi.fetched.single().startSec)

        // A rebuilt engine knows this visit's playhead; rewinding again walks the movie backwards.
        val rebuiltApi = FakeHlsApi()
        val rebuilt = engine(playRequest(mode = PlaybackMode.Remux), rebuiltApi)
        onMain { rebuilt.startPlayback(600.0, initialPlayWhenReady = true, rewindOnResume = false) }
        waitFor("the reconstruction manifest") { rebuiltApi.fetched.isNotEmpty() }
        assertEquals(600, rebuiltApi.fetched.single().startSec)
    }

    @Test
    fun aCopiedSessionTellsTheServerWhereItPlaysFrom() {
        val api = FakeHlsApi()
        val engine = engine(playRequest(mode = PlaybackMode.Remux), api)
        onMain { engine.startPlayback(600.4, initialPlayWhenReady = false, rewindOnResume = false) }
        waitFor("the copied session") { api.fetched.size == 1 }
        assertEquals(1, api.fetched.single().playOffsetSec)

        onMain { engine.selectPlaybackMode(PlaybackMode.P1080Mbps8.name) }
        waitFor("the transcode") { api.fetched.size == 2 }
        assertNull(api.fetched.last().playOffsetSec)
    }

    @Test
    fun theSessionNamesAConcreteAudioOrdinalEvenWithNoExplicitChoice() {
        val api = FakeHlsApi()
        val engine = engine(playRequest(mode = PlaybackMode.Remux), api)

        onMain { engine.startPlayback(null, initialPlayWhenReady = true, rewindOnResume = true) }
        waitFor("the manifest") { api.fetched.isNotEmpty() }

        // The default track, resolved: the backend requires an ordinal for a movie with audio.
        assertEquals(0, api.fetched.single().audioTypeIndex)
        assertEquals(0, api.fetched.single().startSec)
        assertEquals("remux", api.fetched.single().profileId)
    }

    @Test
    fun aVideoOnlyMovieSendsNoAudioTrack() {
        val api = FakeHlsApi()
        val engine = engine(playRequest(mode = PlaybackMode.Remux, audioTracks = emptyList()), api)

        onMain { engine.startPlayback(null, initialPlayWhenReady = true, rewindOnResume = true) }
        waitFor("the manifest") { api.fetched.isNotEmpty() }

        assertNull(api.fetched.single().audioTypeIndex)
    }

    @Test
    fun onlySeeksOutsideTheProducedWindowRebaseTheSession() {
        val api = FakeHlsApi()
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 87.4)
        val engine = engine(playRequest(mode = PlaybackMode.Remux), api)
        onMain { engine.startPlayback(90.0, initialPlayWhenReady = false, rewindOnResume = false) }
        waitFor("the first manifest") { api.fetched.size == 1 }

        // The playhead sits at the session's actual start; a near-forward seek rides the
        // player and the server's segment long-poll.
        onMain { engine.seekTo(150.0) }
        instrumentation.waitForIdleSync()
        assertEquals(1, api.fetched.size)

        onMain { engine.seekTo(20.0) }
        waitFor("the backwards rebase") { api.fetched.size == 2 }
        assertEquals(20, api.fetched[1].startSec)

        onMain { engine.seekTo(1_000.0) }
        waitFor("the forward rebase") { api.fetched.size == 3 }
        assertEquals(1_000, api.fetched[2].startSec)
    }

    @Test
    fun aChangedFileEndsPlaybackWithItsMessageAndRetrysEngineAsksWithANewUuid() {
        val api = FakeHlsApi()
        val engine = engine(playRequest(mode = PlaybackMode.Remux), api)
        onMain { engine.startPlayback(600.0, initialPlayWhenReady = false, rewindOnResume = false) }
        waitFor("the first manifest") { api.fetched.size == 1 }
        api.result = HlsManifestResult.Failed(PLAYBACK_FILE_CHANGED_MESSAGE)

        onMain { engine.seekTo(3_600.0) }
        waitFor("the error") { engine.errors().isNotEmpty() }
        assertEquals(PLAYBACK_FILE_CHANGED_MESSAGE, engine.errors().single().message)
        assertEquals("one ask, no retry", 2, api.fetched.size)

        // Retry is a new engine at the last position: see VideoPlayerScreenTest.
        api.result = HlsManifestResult.Ready("remux", 600.0)
        val retry = engine(playRequest(mode = PlaybackMode.Remux), api)
        onMain { retry.startPlayback(600.0, initialPlayWhenReady = false, rewindOnResume = false) }
        waitFor("the retry's manifest") { api.fetched.size == 3 }
        val (began, refused, again) = api.fetched
        assertEquals(began.sessionUuid, refused.sessionUuid)
        assertNotEquals(began.sessionUuid, again.sessionUuid)
        assertEquals(600, again.startSec)
    }

    @Test
    fun aWatchRoomsSessionIsNeverRebasedOrRewound() {
        val api = FakeHlsApi()
        val engine = engine(playRequest(mode = PlaybackMode.Remux).copy(watchRoomId = 7), api)

        onMain { engine.startPlayback(600.0, initialPlayWhenReady = false, rewindOnResume = true) }
        waitFor("the room's manifest") { api.fetched.size == 1 }
        assertEquals(600, api.fetched.single().startSec)

        // The room's one session covers the movie from 0: far either way rides the player.
        onMain {
            engine.seekTo(20.0)
            engine.seekTo(5_000.0)
        }
        SystemClock.sleep(HLS_SEEK_SETTLE_MS * 2)
        instrumentation.waitForIdleSync()
        assertEquals(1, api.fetched.size)
    }

    @Test
    fun aRunOfStepsPastTheWindowRebasesOnceAtItsFinalTarget() {
        val api = FakeHlsApi()
        val engine = engine(playRequest(mode = PlaybackMode.Remux), api)
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = false) }
        waitFor("the first manifest") { api.fetched.size == 1 }

        // A held D-pad key. ExoPlayer reports each step's target as its position, so measuring
        // from there never crossed the window and left the player minutes past the encoder.
        onMain { (1..30).forEach { engine.seekTo(it * 10.0) } }
        waitFor("the settled rebase") { api.fetched.size == 2 }
        assertEquals(300, api.fetched[1].startSec)

        SystemClock.sleep(HLS_SEEK_SETTLE_MS * 2)
        instrumentation.waitForIdleSync()
        assertEquals(2, api.fetched.size)
    }

    @Test
    fun aStepBackIntoRangeDropsTheHeldRebase() {
        val api = FakeHlsApi()
        val engine = engine(playRequest(mode = PlaybackMode.Remux), api)
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = false) }
        waitFor("the first manifest") { api.fetched.size == 1 }

        onMain {
            engine.seekTo(1_000.0)
            engine.seekTo(60.0)
        }
        SystemClock.sleep(HLS_SEEK_SETTLE_MS * 2)
        instrumentation.waitForIdleSync()
        assertEquals(1, api.fetched.size)
    }

    @Test
    fun aSeekThePendingSessionCoversMovesWhereItsSourceIsPrepared() {
        val api = FakeHlsApi()
        val engine = engine(playRequest(mode = PlaybackMode.Remux), api)
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = false) }
        waitFor("the first manifest") { api.fetched.size == 1 }

        val preflight = CompletableDeferred<HlsManifestResult>()
        api.suspendedResult = preflight
        onMain { engine.seekTo(1_000.0) }
        waitFor("the pending rebase") { api.fetched.size == 2 }

        // A far seek against the frozen source; a near one must not be lost to the pending source.
        onMain { engine.seekTo(1_030.0) }
        preflight.complete(HlsManifestResult.Ready("remux", 1_000.0))
        waitFor("the source prepared at the moved target") {
            engine.events.replayCache
                .filterIsInstance<VideoPlayerEvent.Time>()
                .lastOrNull()
                ?.currentSec == 1_030.0
        }
        assertEquals(2, api.fetched.size)
    }

    @Test
    fun aFarSeekDuringAPendingSwitchKeepsTheSwitch() {
        val api = FakeHlsApi()
        val engine = engine(playRequest(mode = PlaybackMode.Remux), api)
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = false) }
        waitFor("the first manifest") { api.fetched.size == 1 }

        api.suspendedResult = CompletableDeferred()
        onMain { engine.selectPlaybackMode(PlaybackMode.P1080Mbps8.name) }
        waitFor("the pending switch") { api.fetched.size == 2 }

        api.suspendedResult = null
        onMain { engine.seekTo(3_000.0) }
        waitFor("the rebase") { api.fetched.size == 3 }
        assertEquals(3_000, api.fetched[2].startSec)
        assertEquals("1080p_8mbps", api.fetched[2].profileId)
    }

    @Test
    fun anHlsAudioSwitchIsANewSessionAtTheSamePositionAndReselectingIsInert() {
        val api = FakeHlsApi()
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 300.0)
        val engine = engine(playRequest(mode = PlaybackMode.Remux), api)
        onMain { engine.startPlayback(300.0, initialPlayWhenReady = false, rewindOnResume = false) }
        waitFor("the first manifest") { api.fetched.size == 1 }

        onMain { engine.selectAudioTrack("audio:1") }
        waitFor("the audio switch") { api.fetched.size == 2 }
        assertEquals(1, api.fetched[1].audioTypeIndex)
        assertEquals(300, api.fetched[1].startSec)

        // The mux carries one track; asking for the one already playing is not a new session.
        onMain { engine.selectAudioTrack("audio:1") }
        instrumentation.waitForIdleSync()
        assertEquals(2, api.fetched.size)
    }

    @Test
    fun theSystemsTransportIsHandedToTheScreenOnTheAbsoluteTimeline() {
        val engine = engine()
        onMain { engine.startPlayback(null, initialPlayWhenReady = true, rewindOnResume = true) }

        onMain {
            val session = (engine as ExoVideoPlayerEngine).sessionPlayer
            session.pause()
            session.seekTo(120_000)
            session.play()
        }

        assertEquals(
            listOf(
                TransportCommand.Pause,
                TransportCommand.SeekTo(120.0),
                TransportCommand.Play,
            ),
            engine.events.replayCache.filterIsInstance<VideoPlayerEvent.SessionTransport>().map { it.command },
        )
        assertEquals(
            listOf(true),
            engine.events.replayCache.filterIsInstance<VideoPlayerEvent.PlayWhenReadyChanged>()
                .map { it.playWhenReady }.distinct(),
        )
    }

    @Test
    fun leavingHlsForDirectEndsTheServerSessionAndReturningStartsAFreshOne() {
        val api = FakeHlsApi()
        val engine = engine(playRequest(mode = PlaybackMode.Remux), api)
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = true) }
        waitFor("the first manifest") { api.fetched.size == 1 }
        val firstUuid = api.fetched.single().sessionUuid

        onMain { engine.selectPlaybackMode(PlaybackMode.Direct.name) }
        waitFor("the stop") { api.stopped.isNotEmpty() }
        assertEquals(listOf(firstUuid), api.stopped)

        onMain { engine.selectPlaybackMode(PlaybackMode.P1080Mbps8.name) }
        waitFor("the second manifest") { api.fetched.size == 2 }
        assertEquals("1080p_8mbps", api.fetched[1].profileId)
        assertTrue(api.fetched[1].sessionUuid != firstUuid)
    }

    @Test
    fun theQualityLadderReportsTheEffectiveProfileWithoutRewritingTheRequest() {
        val api = FakeHlsApi()
        // The remux safety gate forced a transcode: the server answered with another profile.
        api.result = HlsManifestResult.Ready("1080p_8mbps", 0.0)
        val engine = engine(playRequest(mode = PlaybackMode.Remux), api)

        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = true) }
        waitFor("the quality options") {
            engine.events.replayCache.any { it is VideoPlayerEvent.QualityOptionsChanged }
        }

        val ladder = engine.events.replayCache
            .filterIsInstance<VideoPlayerEvent.QualityOptionsChanged>()
            .last()
        assertEquals(PlaybackMode.entries.size, ladder.options.size)
        assertEquals(PlaybackMode.P1080Mbps8.name, ladder.options.single { it.selected }.id)
        assertEquals(PlaybackMode.Remux, ladder.requestedMode)
    }

    @Test
    fun pendingQualityPublishesBeforePreflightThenSuccessCommitsAndFailureRollsBack() {
        val api = FakeHlsApi()
        val engine = engine(playRequest(), api)
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = true) }
        waitFor("the direct quality options") {
            engine.events.replayCache.any { it is VideoPlayerEvent.QualityOptionsChanged }
        }

        val firstPreflight = CompletableDeferred<HlsManifestResult>()
        api.suspendedResult = firstPreflight
        onMain { engine.selectPlaybackMode(PlaybackMode.P1080Mbps8.name) }
        waitFor("the suspended preflight") { api.fetched.size == 1 }

        val pending = engine.events.replayCache
            .filterIsInstance<VideoPlayerEvent.QualityOptionsChanged>()
            .last()
        assertEquals(PlaybackMode.P1080Mbps8, pending.requestedMode)
        assertEquals(PlaybackMode.Direct.name, pending.options.single { it.selected }.id)

        firstPreflight.complete(HlsManifestResult.Ready("1080p_8mbps", 0.0))
        waitFor("the committed quality") {
            engine.events.replayCache
                .filterIsInstance<VideoPlayerEvent.QualityOptionsChanged>()
                .last()
                .options
                .single { it.selected }
                .id == PlaybackMode.P1080Mbps8.name
        }

        val secondPreflight = CompletableDeferred<HlsManifestResult>()
        api.suspendedResult = secondPreflight
        onMain { engine.selectPlaybackMode(PlaybackMode.P720Mbps3.name) }
        waitFor("the second suspended preflight") { api.fetched.size == 2 }
        assertEquals(
            PlaybackMode.P720Mbps3,
            engine.events.replayCache
                .filterIsInstance<VideoPlayerEvent.QualityOptionsChanged>()
                .last()
                .requestedMode,
        )

        secondPreflight.complete(HlsManifestResult.Failed("The server refused the stream."))
        waitFor("the terminal failure") { engine.errors().isNotEmpty() }

        val events = engine.events.replayCache
        val errorIndex = events.indexOfLast { it is VideoPlayerEvent.Error }
        val rollbackIndex = events.indexOfLast {
            it is VideoPlayerEvent.QualityOptionsChanged &&
                it.requestedMode == PlaybackMode.P1080Mbps8
        }
        assertTrue("the committed request must be restored before the error", rollbackIndex in 0 until errorIndex)
        val rollback = events[rollbackIndex] as VideoPlayerEvent.QualityOptionsChanged
        assertEquals(PlaybackMode.P1080Mbps8.name, rollback.options.single { it.selected }.id)
    }

    @Test
    fun selectingTheEffectiveRowCancelsPendingWithoutRewritingTheCommittedRequest() {
        val api = FakeHlsApi()
        api.result = HlsManifestResult.Ready("1080p_8mbps", 0.0)
        val engine = engine(playRequest(mode = PlaybackMode.Remux), api)
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = true) }
        waitFor("the effective source") {
            engine.events.replayCache
                .filterIsInstance<VideoPlayerEvent.QualityOptionsChanged>()
                .lastOrNull()
                ?.options
                ?.single { it.selected }
                ?.id == PlaybackMode.P1080Mbps8.name
        }

        val preflight = CompletableDeferred<HlsManifestResult>()
        api.suspendedResult = preflight
        onMain { engine.selectPlaybackMode(PlaybackMode.P720Mbps3.name) }
        waitFor("the pending source") { api.fetched.size == 2 }
        onMain { engine.selectPlaybackMode(PlaybackMode.P1080Mbps8.name) }

        val restored = engine.events.replayCache
            .filterIsInstance<VideoPlayerEvent.QualityOptionsChanged>()
            .last()
        assertEquals(PlaybackMode.Remux, restored.requestedMode)
        assertEquals(PlaybackMode.P1080Mbps8.name, restored.options.single { it.selected }.id)

        preflight.complete(HlsManifestResult.Ready("720p_3mbps", 0.0))
        instrumentation.waitForIdleSync()
        val afterLateCompletion = engine.events.replayCache
            .filterIsInstance<VideoPlayerEvent.QualityOptionsChanged>()
            .last()
        assertEquals(restored, afterLateCompletion)
        assertTrue(engine.errors().isEmpty())
    }

    @Test
    fun switchingToDirectIsRefusedWhenThisTvCannotPlayTheSessionsAudioTrack() {
        val api = FakeHlsApi()
        val engine = engine(
            playRequest(
                mode = PlaybackMode.Remux,
                audioTracks = listOf(
                    PlayableAudioTrack(label = "English", codec = "truehd", isDefault = true),
                ),
            ),
            api,
            canPlayAudioMime = { _, _ -> false },
        )
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = true) }
        waitFor("the first manifest") { api.fetched.size == 1 }

        onMain { engine.selectPlaybackMode(PlaybackMode.Direct.name) }
        waitFor("the refusal") { engine.refusals().isNotEmpty() }

        assertTrue(engine.refusals().single().contains("Dolby TrueHD"))
        assertTrue(api.stopped.isEmpty())
        assertEquals(1, api.fetched.size)
        assertTrue(engine.errors().isEmpty())
        assertEquals(
            PlaybackMode.Remux,
            engine.events.replayCache
                .filterIsInstance<VideoPlayerEvent.QualityOptionsChanged>()
                .last()
                .requestedMode,
        )
    }

    @Test
    fun switchingToDirectIsRefusedWhenThisTvCannotDecodeTheVideo() {
        val api = FakeHlsApi()
        val engine = engine(
            playRequest(mode = PlaybackMode.Remux, videoCodec = "msmpeg4v3"),
            api,
            canPlayVideoMime = { false },
        )
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = true) }
        waitFor("the first manifest") { api.fetched.size == 1 }

        onMain { engine.selectPlaybackMode(PlaybackMode.Direct.name) }
        waitFor("the refusal") { engine.refusals().isNotEmpty() }

        assertTrue(engine.refusals().single().contains("DivX 3"))
        assertTrue(api.stopped.isEmpty())
        assertTrue(engine.errors().isEmpty())
    }

    @Test
    fun aPlayableTrackIsNeverRefused() {
        val api = FakeHlsApi()
        val engine = engine(playRequest(mode = PlaybackMode.Remux), api, canPlayAudioMime = { _, _ -> true })
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = true) }
        waitFor("the first manifest") { api.fetched.size == 1 }

        onMain { engine.selectPlaybackMode(PlaybackMode.Direct.name) }
        waitFor("the stop") { api.stopped.isNotEmpty() }

        assertTrue(engine.refusals().isEmpty())
    }

    private fun dtsTrack() = PlayableAudioTrack(
        label = "English · DTS-HD",
        codec = "dts",
        codecProfile = "DTS-HD MA",
        channels = 6,
        isDefault = true,
    )

    @Test
    fun aDirectRequestOverADtsTrackStartsARemuxSessionWithTheConversionPair() {
        val api = FakeHlsApi()
        val engine = engine(playRequest(mode = PlaybackMode.Direct, audioTracks = listOf(dtsTrack())), api)

        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = true) }
        waitFor("the manifest") { api.fetched.isNotEmpty() }

        assertEquals("remux", api.fetched.single().profileId)
        assertEquals(HlsAudioProfile.DolbyDigitalPlus, api.fetched.single().audioProfile)

        waitFor("the quality options") {
            engine.events.replayCache.any { it is VideoPlayerEvent.QualityOptionsChanged }
        }
        val ladder = engine.events.replayCache
            .filterIsInstance<VideoPlayerEvent.QualityOptionsChanged>()
            .last()
        assertEquals(PlaybackMode.Remux.name, ladder.options.single { it.selected }.id)
        assertEquals(PlaybackMode.Remux, ladder.requestedMode)

        onMain { engine.selectPlaybackMode(PlaybackMode.Direct.name) }
        instrumentation.waitForIdleSync()
        assertEquals(1, api.fetched.size)
        assertTrue(engine.refusals().isEmpty())
        assertTrue(api.stopped.isEmpty())
    }

    @Test
    fun aDirectRequestOverAReliableTrackNeverTouchesTheBackend() {
        val api = FakeHlsApi()
        val engine = engine(
            playRequest(
                mode = PlaybackMode.Direct,
                audioTracks = listOf(
                    PlayableAudioTrack(label = "English · Stereo", codec = "aac", channels = 2, isDefault = true),
                ),
            ),
            api,
        )

        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = true) }
        waitFor("the quality options") {
            engine.events.replayCache.any { it is VideoPlayerEvent.QualityOptionsChanged }
        }

        assertTrue(api.fetched.isEmpty())
        val ladder = engine.events.replayCache
            .filterIsInstance<VideoPlayerEvent.QualityOptionsChanged>()
            .last()
        assertEquals(PlaybackMode.Direct.name, ladder.options.single { it.selected }.id)
    }

    @Test
    fun aChosenQualityKeepsItsProfileAndAddsTheConversionForTheTrack() {
        val ladderApi = FakeHlsApi()
        ladderApi.result = HlsManifestResult.Ready("1080p_8mbps", 0.0)
        val ladder = engine(
            playRequest(mode = PlaybackMode.P1080Mbps8, audioTracks = listOf(dtsTrack())),
            ladderApi,
        )
        onMain { ladder.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = true) }
        waitFor("the ladder manifest") { ladderApi.fetched.isNotEmpty() }
        assertEquals("1080p_8mbps", ladderApi.fetched.single().profileId)
        assertEquals(HlsAudioProfile.DolbyDigitalPlus, ladderApi.fetched.single().audioProfile)

        val remuxApi = FakeHlsApi()
        val remux = engine(
            playRequest(
                mode = PlaybackMode.Remux,
                audioTracks = listOf(
                    PlayableAudioTrack(label = "English · 5.1", codec = "aac", channels = 6, isDefault = true),
                ),
            ),
            remuxApi,
        )
        onMain { remux.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = true) }
        waitFor("the remux manifest") { remuxApi.fetched.isNotEmpty() }
        assertEquals("remux", remuxApi.fetched.single().profileId)
        assertEquals(HlsAudioProfile.DolbyDigital, remuxApi.fetched.single().audioProfile)
    }

    @Test
    fun anHlsAudioSwitchRecomputesTheConversionPerTrack() {
        val api = FakeHlsApi()
        val engine = engine(
            playRequest(
                mode = PlaybackMode.Remux,
                audioTracks = listOf(
                    dtsTrack(),
                    PlayableAudioTrack(label = "Spanish · Stereo", codec = "aac", channels = 2),
                ),
            ),
            api,
        )
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = true) }
        waitFor("the first manifest") { api.fetched.size == 1 }
        assertEquals(HlsAudioProfile.DolbyDigitalPlus, api.fetched[0].audioProfile)

        onMain { engine.selectAudioTrack("audio:1") }
        waitFor("the switch to the stereo track") { api.fetched.size == 2 }
        assertNull(api.fetched[1].audioProfile)

        onMain { engine.selectAudioTrack("audio:0") }
        waitFor("the switch back") { api.fetched.size == 3 }
        assertEquals(HlsAudioProfile.DolbyDigitalPlus, api.fetched[2].audioProfile)
    }

    /** Ordinal 1 is the bitmap. */
    private fun mixedSubtitles() = listOf(
        PlayableSubtitleTrack(label = "English"),
        PlayableSubtitleTrack(label = "English · PGS"),
        PlayableSubtitleTrack(label = "Spanish"),
    )

    private fun selectedQualityId(engine: VideoPlayerEngine): String? =
        engine.events.replayCache
            .filterIsInstance<VideoPlayerEvent.QualityOptionsChanged>()
            .lastOrNull()
            ?.options
            ?.singleOrNull { it.selected }
            ?.id

    private fun selectionParameters(engine: VideoPlayerEngine): TrackSelectionParameters =
        readOnMain { (engine as ExoVideoPlayerEngine).currentTrackSelectionParameters }

    @Test
    fun switchingToHlsWithABitmapSubtitleKeepsItOn() {
        // An HLS session streams the original track next to the video, so a bitmap choice
        // renders there exactly as under Direct.
        val api = FakeHlsApi()
        val engine = engine(
            playRequest(subtitleTypeIndex = 1, subtitleTracks = mixedSubtitles()),
            api,
        )
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = true) }
        waitFor("the direct source") { selectedQualityId(engine) == PlaybackMode.Direct.name }

        onMain { engine.selectPlaybackMode(PlaybackMode.Remux.name) }
        waitFor("the committed remux source") { selectedQualityId(engine) == PlaybackMode.Remux.name }

        assertEquals(1, engine.currentSubtitleTypeIndex)
        assertFalse(selectionParameters(engine).disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
        assertEquals(listOf("https://203.0.113.1/movies/7/subtitles/1/stream.mkv"), api.subtitleUrls)
    }

    @Test
    fun reconstructingIntoHlsWithABitmapOrdinalStreamsIt() {
        val api = FakeHlsApi()
        api.result = HlsManifestResult.Ready("remux", 584.25)
        val engine = engine(
            playRequest(mode = PlaybackMode.Remux, subtitleTypeIndex = 1, subtitleTracks = mixedSubtitles()),
            api,
        )
        onMain { engine.startPlayback(590.0, initialPlayWhenReady = false, rewindOnResume = false) }
        waitFor("the committed remux source") { selectedQualityId(engine) == PlaybackMode.Remux.name }

        assertEquals(1, engine.currentSubtitleTypeIndex)
        assertFalse(selectionParameters(engine).disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
        // The stream's start is the session's actual start, which puts it on the same timeline.
        assertEquals(listOf("https://203.0.113.1/movies/7/subtitles/1/stream.mkv?start=584.25"), api.subtitleUrls)
    }

    @Test
    fun anHlsSessionWithoutSubtitlesStreamsNone() {
        val api = FakeHlsApi()
        val engine = engine(playRequest(mode = PlaybackMode.Remux, subtitleTracks = mixedSubtitles()), api)
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = false) }
        waitFor("the committed remux source") { selectedQualityId(engine) == PlaybackMode.Remux.name }

        assertNull(engine.currentSubtitleTypeIndex)
        assertTrue(selectionParameters(engine).disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
        assertTrue(api.subtitleUrls.isEmpty())
    }

    @Test
    fun returningToDirectReenablesTextForTheRememberedChoice() {
        // The override needs real track groups, which TEST-NET never produces (TrackOptionsTest
        // covers that leg); the engine owns keeping the ordinal and re-enabling the text type.
        val api = FakeHlsApi()
        val engine = engine(
            playRequest(mode = PlaybackMode.Remux, subtitleTypeIndex = 1, subtitleTracks = mixedSubtitles()),
            api,
        )
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = false) }
        waitFor("the committed remux source") { selectedQualityId(engine) == PlaybackMode.Remux.name }

        onMain { engine.selectPlaybackMode(PlaybackMode.Direct.name) }
        waitFor("the direct source") { selectedQualityId(engine) == PlaybackMode.Direct.name }

        assertEquals(1, engine.currentSubtitleTypeIndex)
        assertFalse(selectionParameters(engine).disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
    }

    @Test
    fun aTextOrdinalKeepsTextEnabledUnderHls() {
        val api = FakeHlsApi()
        val engine = engine(
            playRequest(mode = PlaybackMode.Remux, subtitleTypeIndex = 0, subtitleTracks = mixedSubtitles()),
            api,
        )
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = false) }
        waitFor("the committed remux source") { selectedQualityId(engine) == PlaybackMode.Remux.name }

        assertEquals(0, engine.currentSubtitleTypeIndex)
        assertFalse(selectionParameters(engine).disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
    }

    @Test
    fun anUnresolvableSubtitleOptionIdIsANoOp() {
        val engine = engine(playRequest(subtitleTypeIndex = 1, subtitleTracks = mixedSubtitles()))
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = true) }
        waitFor("the direct source") { selectedQualityId(engine) == PlaybackMode.Direct.name }

        onMain { engine.selectSubtitleTrack("5:0") }
        instrumentation.waitForIdleSync()
        assertEquals(1, engine.currentSubtitleTypeIndex)
    }

    @Test
    fun aRefusedManifestSurfacesItsMessageAndStopsEveryBackendPath() {
        val api = FakeHlsApi()
        api.result = HlsManifestResult.Failed("The server refused the stream (HTTP 500).")
        val engine = engine(playRequest(mode = PlaybackMode.Remux), api)

        onMain { engine.startPlayback(null, initialPlayWhenReady = true, rewindOnResume = true) }
        waitFor("the error") { engine.errors().isNotEmpty() }

        assertEquals("The server refused the stream (HTTP 500).", engine.errors().single().message)
        waitFor("the stop") { api.stopped.isNotEmpty() }
        onMain { engine.selectPlaybackMode(PlaybackMode.P720Mbps3.name) }
        instrumentation.waitForIdleSync()
        assertEquals(1, api.fetched.size)
    }

    @Test
    fun aProgrammingErrorInTheManifestPathReachesTheErrorSurfaceInsteadOfTheCrashHandler() {
        val api = FakeHlsApi()
        // What `serverUrl.require()` throws, and what the repository deliberately rethrows.
        api.throwOnFetch = { error("Server address requested before setup completed") }
        val engine = engine(playRequest(mode = PlaybackMode.Remux), api)

        onMain { engine.startPlayback(null, initialPlayWhenReady = true, rewindOnResume = true) }
        waitFor("the error") { engine.errors().isNotEmpty() }

        assertTrue(engine.errors().single().message.contains("Server address"))
    }

    // Every segment answers 500, as a session whose FFmpeg dies at one point in the film does.
    private fun segmentsFailWith500(failedAtMs: MutableList<Long>): DataSource.Factory = DataSource.Factory {
        object : DataSource {
            private var delegate: ByteArrayDataSource? = null

            override fun addTransferListener(transferListener: TransferListener) = Unit

            override fun open(dataSpec: DataSpec): Long {
                if (dataSpec.uri.path?.endsWith("playlist.m3u8") != true) {
                    synchronized(failedAtMs) { failedAtMs += SystemClock.elapsedRealtime() }
                    throw HttpDataSource.InvalidResponseCodeException(
                        500,
                        /* responseMessage= */ null,
                        /* cause= */ null,
                        emptyMap(),
                        dataSpec,
                        ByteArray(0),
                    )
                }
                val playlist = "#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-TARGETDURATION:4\n" +
                    "#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:4.0,\nsegment_0.m4s\n#EXT-X-ENDLIST\n"
                return ByteArrayDataSource(playlist.toByteArray()).also { delegate = it }.open(dataSpec)
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                requireNotNull(delegate).read(buffer, offset, length)

            override fun getUri() = delegate?.uri

            override fun close() {
                delegate?.close()
                delegate = null
            }
        }
    }

    @Test
    fun aFailureThatRepeatsAtOncePacesItsRecoveriesTwoSecondsApart() {
        // Recreating the session at once spent the whole recovery budget in well under a second
        // when the new session failed the same way, as one whose FFmpeg dies at a fixed point does.
        val api = FakeHlsApi(pathPrefix = "/api")
        val failedAtMs = mutableListOf<Long>()
        val engine = engine(
            playRequest(mode = PlaybackMode.Remux),
            api,
            hlsDataSourceFactory = segmentsFailWith500(failedAtMs),
        )

        onMain { engine.startPlayback(null, initialPlayWhenReady = true, rewindOnResume = true) }
        waitFor("the recoveries to run out", timeoutMs = 15_000) { engine.errors().isNotEmpty() }

        assertEquals(1 + HLS_SESSION_LOST_MAX_ATTEMPTS, api.fetched.size)
        // The first recovery of the incident runs at once: measured from the failure that set
        // it off, so the playlist load before it does not count.
        val firstFailureMs = synchronized(failedAtMs) { failedAtMs.first() }
        val firstRecoveryWaitMs = api.fetchedAtMs[1] - firstFailureMs
        assertTrue("first recovery waited $firstRecoveryWaitMs ms", firstRecoveryWaitMs < 1_000)
        val gaps = api.fetchedAtMs.zipWithNext { earlier, later -> later - earlier }
        gaps.drop(1).forEach { gap -> assertTrue("recoveries $gap ms apart", gap >= 1_900) }
    }

    private fun streamedSubtitleSelected(engine: VideoPlayerEngine): Boolean {
        var selected = false
        onMain {
            selected = (engine as ExoVideoPlayerEngine).currentTracks.groups.any {
                it.type == C.TRACK_TYPE_TEXT && it.isSelected &&
                    it.getTrackFormat(0).id?.startsWith("1:") == true
            }
        }
        return selected
    }

    private fun VideoPlayerEngine.subtitleRows(): List<TrackOption> =
        events.replayCache.filterIsInstance<VideoPlayerEvent.TracksChanged>().lastOrNull()?.subtitles.orEmpty()

    private fun VideoPlayerEngine.statusMessages(): List<String?> =
        events.replayCache.filterIsInstance<VideoPlayerEvent.StatusMessage>().map { it.message }

    private fun VideoPlayerEngine.latestTimeSec(): Double =
        events.replayCache.filterIsInstance<VideoPlayerEvent.Time>().lastOrNull()?.currentSec ?: 0.0

    private fun SubtitleFixtureServer.playlistRequests(): Int =
        synchronized(requests) { requests.count { it.endsWith("playlist.m3u8") } }

    private fun SubtitleFixtureServer.segmentRequests(): Int =
        synchronized(requests) { requests.count { it.endsWith(".m4s") } }

    private fun streamingEngine(
        server: SubtitleFixtureServer,
        api: FakeHlsApi,
        subtitleTypeIndex: Int?,
        room: RoomPlayback? = null,
    ): VideoPlayerEngine {
        val engine = engine(
            playRequest(mode = PlaybackMode.Remux, subtitleTypeIndex = subtitleTypeIndex, subtitleTracks = mixedSubtitles())
                .copy(watchRoomId = room?.let { 7 }),
            api,
            hlsDataSourceFactory = server.factory,
        )
        onMain { engine.startPlayback(null, initialPlayWhenReady = true, rewindOnResume = false, room = room) }
        return engine
    }

    @Test
    fun aChosenBitmapTrackStreamsNextToTheSessionAndIsTheSelectedText() {
        val server = SubtitleFixtureServer()
        val api = FakeHlsApi(pathPrefix = "/api")
        val engine = streamingEngine(server, api, subtitleTypeIndex = 0)

        waitFor("the streamed subtitle to be selected", timeoutMs = 15_000) { streamedSubtitleSelected(engine) }

        assertTrue(server.subtitleRequests(0) >= 1)
        assertEquals(listOf(true, false, false), engine.subtitleRows().map { it.selected })
        assertEquals(listOf("sub:0", "sub:1", "sub:2"), engine.subtitleRows().map { it.id })
        assertTrue("${engine.errors()}", engine.errors().isEmpty())
    }

    private fun VideoPlayerEngine.cueTexts(): List<String> {
        var texts = emptyList<String>()
        onMain { texts = (this as ExoVideoPlayerEngine).currentCues.mapNotNull { it.text?.toString() } }
        return texts
    }

    @Test
    fun aSubRipHardSpaceInADirectFileShowsAsOneAndKeepsTheStyling() {
        val engine = engine(
            playRequest(subtitleTypeIndex = 0),
            progressiveDataSourceFactory = SubtitleFixtureServer().factory,
        )
        onMain { engine.startPlayback(null, initialPlayWhenReady = false, rewindOnResume = false) }

        waitFor("the cue", timeoutMs = 15_000) { engine.cueTexts().isNotEmpty() }

        assertEquals(listOf("Ten 10\u00A0000"), engine.cueTexts())
        val text = readOnMain { (engine as ExoVideoPlayerEngine).currentCues.single().text as Spanned }
        val italic = text.getSpans(0, text.length, StyleSpan::class.java).single()
        assertEquals(Typeface.ITALIC, italic.style)
        assertEquals(4..10, text.getSpanStart(italic)..text.getSpanEnd(italic))
    }

    private fun directEngine(server: SubtitleFixtureServer, subtitleTypeIndex: Int?): VideoPlayerEngine {
        val engine = engine(
            playRequest(subtitleTypeIndex = subtitleTypeIndex, audioTracks = emptyList()),
            progressiveDataSourceFactory = server.factory,
        )
        onMain { engine.startPlayback(null, initialPlayWhenReady = true, rewindOnResume = false) }
        return engine
    }

    /** The file mixes SubRip, WebVTT (`D_WEBVTT/SUBTITLES`), ASS and WebVTT, in that order. */
    @Test
    fun directPlayOffersEveryTextTrackOfTheFileOnceInItsOrder() {
        val engine = directEngine(SubtitleFixtureServer("direct-webvtt.mkv"), subtitleTypeIndex = 1)
        waitFor("the WebVTT cue at 1.0 s", timeoutMs = 15_000) { engine.cueTexts().isNotEmpty() }

        assertEquals(listOf("Sign One"), engine.cueTexts())
        assertEquals(
            listOf("Spanish", "English · Signs · Default", "French", "German"),
            engine.subtitleRows().map { it.label },
        )
        assertEquals(listOf(false, true, false, false), engine.subtitleRows().map { it.selected })
        assertTrue("${engine.errors()}", engine.errors().isEmpty())
    }

    @Test
    fun aWebVttTrackPickedInDirectPlayShowsInPlaceAndSurvivesSeeks() {
        val server = SubtitleFixtureServer("direct-webvtt.mkv")
        val engine = directEngine(server, subtitleTypeIndex = null)
        waitFor("the text tracks", timeoutMs = 15_000) { engine.subtitleRows().size == 4 }
        assertTrue(engine.subtitleRows().none { it.selected })

        onMain { engine.selectSubtitleTrack(engine.subtitleRows().last().id) }
        waitFor("the cue at 1.0 s", timeoutMs = 15_000) { "Deutsch One" in engine.cueTexts() }
        onMain { engine.seekTo(7.5) }
        waitFor("the cue at 8.0 s", timeoutMs = 15_000) { "Deutsch Three" in engine.cueTexts() }
        onMain { engine.seekTo(0.0) }
        waitFor("the cue at 1.0 s again", timeoutMs = 15_000) { "Deutsch One" in engine.cueTexts() }

        assertEquals(3, engine.currentSubtitleTypeIndex)
        assertEquals("/movies/7/stream", synchronized(server.requests) { server.requests.distinct().single() })
        assertTrue("${engine.errors()}", engine.errors().isEmpty())
    }

    // The SubRip fixture has no default flag, so Media3's first selection skipped it and the
    // override reopened the stream: two requests, two FFmpeg slots.
    @Test
    fun aSubtitleChosenBeforePlaybackOpensItsStreamOnce() {
        val server = SubtitleFixtureServer()
        val api = FakeHlsApi(pathPrefix = "/api")
        val engine = streamingEngine(server, api, subtitleTypeIndex = 1)

        waitFor("the cue at 1.0 s", timeoutMs = 15_000) { "One" in engine.cueTexts() }
        waitFor("playback past 3 s", timeoutMs = 15_000) { engine.latestTimeSec() >= 3.0 }

        assertEquals(1, server.subtitleRequests(1))
        assertTrue("${engine.errors()}", engine.errors().isEmpty())
    }

    @Test
    fun aRoomsSubtitleChangeLeavesItsStreamAlone() {
        val server = SubtitleFixtureServer()
        val api = FakeHlsApi(pathPrefix = "/api")
        val engine = streamingEngine(server, api, subtitleTypeIndex = null, room = inRoom(subtitle = null))
        waitFor("playback", timeoutMs = 15_000) { engine.latestTimeSec() > 0.0 }

        onMain { engine.followRoom(inRoom(subtitle = 1, version = 1)) }
        waitFor("the cue at 1.0 s", timeoutMs = 15_000) { "One" in engine.cueTexts() }

        // New settings can mean another track by the same number.
        val opened = server.subtitleRequests(1)
        onMain { engine.followRoom(inRoom(subtitle = 1, version = 2)) }
        waitFor("the same track's file again") { server.subtitleRequests(1) > opened }
        waitFor("its cues") { engine.cueTexts().isNotEmpty() }

        assertEquals("only the chosen tracks open", 0, server.subtitleRequests(0) + server.subtitleRequests(2))

        // The second choice comes while the first is still opening.
        onMain {
            engine.followRoom(inRoom(subtitle = 2, version = 3))
            engine.followRoom(inRoom(subtitle = 0, isBitmap = true, version = 4))
        }
        waitFor("the file of pictures") { server.subtitleRequests(0) > 0 }
        onMain {
            engine.followRoom(inRoom(subtitle = null, version = 5))
            // A track list of a replaced file takes this text for pictures.
            engine.followRoom(inRoom(subtitle = 3, isBitmap = true, version = 6))
        }
        waitFor("the text file after it", timeoutMs = 15_000) {
            server.subtitleRequests(3) > 0 && engine.cueTexts().isNotEmpty()
        }

        // Even a refusal: the picture is not the subtitles' to stop, and the session hears of a 401.
        server.subtitleFailure = 403
        onMain { engine.followRoom(inRoom(subtitle = 2, version = 7)) }
        waitFor("the drop of a track that fails") { SUBTITLES_UNAVAILABLE_MESSAGE in engine.statusMessages() }
        assertNull(engine.currentSubtitleTypeIndex)
        engine.assertPlaysToTheEndUndisturbed(server)
    }

    /** A replaced file's settings come before its track list, whose read can fail for good. */
    @Test
    fun picturesTakenForTextShowWithoutTheTrackListAndLetTheFilmEnd() {
        val server = SubtitleFixtureServer()
        val engine = streamingEngine(server, FakeHlsApi(pathPrefix = "/api"), subtitleTypeIndex = null, room = inRoom(subtitle = null))
        waitFor("playback", timeoutMs = 15_000) { engine.latestTimeSec() > 0.0 }

        onMain { engine.followRoom(inRoom(subtitle = 0, isBitmap = false, version = 1)) }
        waitFor("a picture", timeoutMs = 15_000) {
            readOnMain { (engine as ExoVideoPlayerEngine).currentCues.any { it.bitmap != null } }
        }

        // The list that comes after all has nothing to add.
        val opened = server.subtitleRequests(0)
        onMain { engine.followRoom(inRoom(subtitle = 0, isBitmap = true, version = 1)) }
        engine.assertPlaysToTheEndUndisturbed(server)
        assertEquals(opened, server.subtitleRequests(0))
    }

    private fun VideoPlayerEngine.assertPlaysToTheEndUndisturbed(server: SubtitleFixtureServer) {
        waitFor("the film's end", timeoutMs = 20_000) { VideoPlayerEvent.Ended in events.replayCache }
        assertEquals(1, server.playlistRequests())
        val afterReady = events.replayCache.dropWhile { it !is VideoPlayerEvent.Ready }
        assertTrue("rebuffered: $afterReady", afterReady.none { it is VideoPlayerEvent.Buffering })
        assertTrue("${errors()}", errors().isEmpty())
    }

    @Test
    fun aLateFailureOfTheOldSubtitlesLeavesTheNewOnesOn() {
        val server = SubtitleFixtureServer()
        val engine = streamingEngine(server, FakeHlsApi(pathPrefix = "/api"), subtitleTypeIndex = null, room = inRoom(subtitle = null))
        waitFor("playback", timeoutMs = 15_000) { engine.latestTimeSec() > 0.0 }
        val gate = CountDownLatch(1)
        server.subtitleGate = gate
        server.subtitleFailure = 403
        onMain { engine.followRoom(inRoom(subtitle = 1, version = 1)) }
        waitFor("the first file") { server.subtitleRequests(1) == 1 }
        instrumentation.waitForIdleSync()

        onMain {
            gate.countDown()
            // The failure is reported behind this block, in which the new settings arrive.
            assertTrue(server.subtitleRefusals.tryAcquire(10, TimeUnit.SECONDS))
            server.subtitleFailure = null
            engine.followRoom(inRoom(subtitle = 1, version = 2))
        }

        waitFor("the new file's cues", timeoutMs = 15_000) { engine.cueTexts().isNotEmpty() }
        assertEquals(1, engine.currentSubtitleTypeIndex)
        assertFalse(SUBTITLES_UNAVAILABLE_MESSAGE in engine.statusMessages())
    }

    /** A remux session still being produced: Media3 plays its EVENT playlist as live. */
    @Test
    fun aSubtitleChosenBeforePlaybackRendersOnALiveRemuxSession() {
        val server = SubtitleFixtureServer()
        server.eventPlaylist = true
        val api = FakeHlsApi(pathPrefix = "/api")
        val engine = streamingEngine(server, api, subtitleTypeIndex = 1)

        waitFor("the cue at 1.0 s", timeoutMs = 15_000) { "One" in engine.cueTexts() }
        assertTrue("${engine.errors()}", engine.errors().isEmpty())
    }

    // Forced tracks are on by default and sparse: between cues the stream sends only keepalives.
    @Test
    fun aSubtitleStreamWaitingForItsNextCueDoesNotStallTheVideo() {
        val server = SubtitleFixtureServer()
        server.subtitleHoldMs = 9_000
        val api = FakeHlsApi(pathPrefix = "/api")
        val startedAt = SystemClock.uptimeMillis()
        val engine = streamingEngine(server, api, subtitleTypeIndex = 1)

        waitFor("playback past 6 s", timeoutMs = 20_000) { engine.latestTimeSec() >= 6.0 }

        val tookMs = SystemClock.uptimeMillis() - startedAt
        assertTrue("6 s of video took $tookMs ms: it waited for the subtitle stream", tookMs < 8_500)
        val afterReady = engine.events.replayCache.dropWhile { it !is VideoPlayerEvent.Ready }
        assertTrue("rebuffered: $afterReady", afterReady.none { it is VideoPlayerEvent.Buffering })
        assertTrue("${engine.errors()}", engine.errors().isEmpty())
    }

    @Test
    fun anotherTrackUnderHlsStreamsOnTheSameSession() {
        val server = SubtitleFixtureServer()
        val api = FakeHlsApi(pathPrefix = "/api")
        val engine = streamingEngine(server, api, subtitleTypeIndex = 0)
        waitFor("the first stream", timeoutMs = 15_000) { streamedSubtitleSelected(engine) }

        onMain { engine.selectSubtitleTrack("sub:2") }
        waitFor("the second stream", timeoutMs = 15_000) {
            server.subtitleRequests(2) >= 1 && streamedSubtitleSelected(engine)
        }

        // A subtitle change never costs a new server session, or a transcode permit.
        assertEquals(1, api.fetched.size)
        assertEquals(2, engine.currentSubtitleTypeIndex)
        assertEquals(listOf(false, false, true), engine.subtitleRows().map { it.selected })
        assertTrue("${engine.errors()}", engine.errors().isEmpty())
    }

    @Test
    fun aTrackPickedDuringAPendingSwitchStreamsWhenTheSwitchIsCancelled() {
        val server = SubtitleFixtureServer()
        val api = FakeHlsApi(pathPrefix = "/api")
        val engine = streamingEngine(server, api, subtitleTypeIndex = 0)
        waitFor("the first stream", timeoutMs = 15_000) { streamedSubtitleSelected(engine) }

        val preflight = CompletableDeferred<HlsManifestResult>()
        api.suspendedResult = preflight
        onMain { engine.selectPlaybackMode(PlaybackMode.P720Mbps3.name) }
        waitFor("the pending source") { api.fetched.size == 2 }
        onMain { engine.selectSubtitleTrack("sub:2") }
        instrumentation.waitForIdleSync()
        assertEquals("a stream started while the switch was pending", 0, server.subtitleRequests(2))

        // Selecting the effective row cancels the switch.
        onMain { engine.selectPlaybackMode(PlaybackMode.Remux.name) }
        waitFor("the picked stream", timeoutMs = 15_000) {
            server.subtitleRequests(2) >= 1 && streamedSubtitleSelected(engine)
        }
        preflight.complete(HlsManifestResult.Ready("720p_3mbps", 0.0))
        instrumentation.waitForIdleSync()

        assertEquals(2, engine.currentSubtitleTypeIndex)
        assertEquals(listOf(false, false, true), engine.subtitleRows().map { it.selected })
        assertTrue("${engine.errors()}", engine.errors().isEmpty())
    }

    @Test
    fun noneTurnsTextOffAndTheSameTrackComesBackInPlace() {
        val server = SubtitleFixtureServer()
        val api = FakeHlsApi(pathPrefix = "/api")
        val engine = streamingEngine(server, api, subtitleTypeIndex = 1)
        waitFor("the stream", timeoutMs = 15_000) { streamedSubtitleSelected(engine) }
        val playlistsBefore = server.playlistRequests()

        onMain { engine.selectSubtitleTrack(null) }
        waitFor("text to turn off") { !streamedSubtitleSelected(engine) }
        assertNull(engine.currentSubtitleTypeIndex)
        assertTrue(selectionParameters(engine).disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))

        onMain { engine.selectSubtitleTrack("sub:1") }
        waitFor("text to come back", timeoutMs = 15_000) { streamedSubtitleSelected(engine) }

        assertEquals(playlistsBefore, server.playlistRequests())
        assertEquals(1, engine.currentSubtitleTypeIndex)
        assertEquals(1, api.fetched.size)
    }

    @Test
    fun aFailingSubtitleStreamCostsTheSubtitlesNeverTheMovie() {
        val server = SubtitleFixtureServer()
        server.subtitleFailure = 404
        val api = FakeHlsApi(pathPrefix = "/api")
        val engine = streamingEngine(server, api, subtitleTypeIndex = 1)

        waitFor("the track to be dropped", timeoutMs = 15_000) { engine.currentSubtitleTypeIndex == null }
        waitFor("playback to carry on", timeoutMs = 15_000) { engine.latestTimeSec() > 1.0 }

        assertEquals(1, engine.statusMessages().count { it == SUBTITLES_UNAVAILABLE_MESSAGE })
        assertTrue("${engine.errors()}", engine.errors().isEmpty())
        assertEquals(1, api.fetched.size)
        assertEquals(listOf(false, false, false), engine.subtitleRows().map { it.selected })
    }

    @Test
    fun aFailedSubtitleChangeKeepsThePausedPositionAndAudio() {
        assertPausedSubtitleRecovery(expectedPositionMs = 62_000L) { engine ->
            onMain { engine.selectSubtitleTrack("sub:2") }
        }
    }

    @Test
    fun aFailedSubtitleDuringACancelledRebaseKeepsTheFinalSeek() {
        assertPausedSubtitleRecovery(expectedPositionMs = 64_000L) { engine ->
            onMain {
                engine.selectSubtitleTrack("sub:2")
                engine.seekTo(0.0)
            }
            // Keep stepping outside the session until the failure lands, then step back into range.
            waitFor("subtitle failure during the held seek") {
                readOnMain {
                    val dropped = engine.currentSubtitleTypeIndex == null
                    engine.seekTo(if (dropped) 64.0 else 0.0)
                    dropped
                }
            }
        }
    }

    private fun assertPausedSubtitleRecovery(
        expectedPositionMs: Long,
        changeSubtitle: (ExoVideoPlayerEngine) -> Unit,
    ) {
        val server = SubtitleFixtureServer()
        val api = FakeHlsApi(pathPrefix = "/api").apply {
            result = HlsManifestResult.Ready("remux", 60.25)
        }
        val engine = engine(
            playRequest(mode = PlaybackMode.Remux, subtitleTracks = mixedSubtitles()).copy(audioTypeIndex = 1),
            api,
            hlsDataSourceFactory = server.factory,
        ) as ExoVideoPlayerEngine
        onMain { engine.startPlayback(62.0, initialPlayWhenReady = false, rewindOnResume = false) }
        waitFor("paused playback", timeoutMs = 15_000) {
            readOnMain { engine.sessionPlayer.playbackState == Player.STATE_READY }
        }

        server.subtitleFailure = 404
        changeSubtitle(engine)
        waitFor("the replacement to be ready", timeoutMs = 15_000) {
            readOnMain {
                engine.currentSubtitleTypeIndex == null && engine.sessionPlayer.playbackState == Player.STATE_READY
            }
        }
        onMain {
            assertFalse(engine.sessionPlayer.playWhenReady)
            assertEquals(expectedPositionMs, engine.sessionPlayer.currentPosition)
        }
        assertEquals(1, engine.currentAudioTypeIndex)
        assertEquals(1, api.fetched.single().audioTypeIndex)
        assertEquals(1, engine.statusMessages().count { it == SUBTITLES_UNAVAILABLE_MESSAGE })
        assertTrue(engine.errors().isEmpty())
    }

    @Test
    fun aSubtitleAuthorizationFailureStillReportsUnauthorized() {
        val server = SubtitleFixtureServer().apply { subtitleFailure = 401 }
        val engine = streamingEngine(server, FakeHlsApi(), subtitleTypeIndex = 1)

        waitFor("authorization failure") { engine.errors().isNotEmpty() }
        assertTrue(engine.errors().single().unauthorized)
        assertFalse(engine.statusMessages().contains(SUBTITLES_UNAVAILABLE_MESSAGE))
    }

    @Test
    fun aLostSessionWithASubtitleStreamIsStillRecoveredAsASession() {
        // A segment 404 is the session's loss, not the subtitles': it must take the session
        // recovery path and keep the subtitle choice.
        val server = SubtitleFixtureServer()
        server.segmentFailure = 404
        val api = FakeHlsApi(pathPrefix = "/api")
        val engine = streamingEngine(server, api, subtitleTypeIndex = 1)

        waitFor("a session recovery", timeoutMs = 15_000) { api.fetched.size >= 2 }

        assertEquals(1, engine.currentSubtitleTypeIndex)
        assertFalse(engine.statusMessages().contains(SUBTITLES_UNAVAILABLE_MESSAGE))
    }

    // The engine keeps no target between presses, so a step the screen dropped cannot carry into
    // the next.
    @Test
    fun theSystemsRelativeSeeksGoUpAsStepsWithNothingKeptBetweenThem() {
        val engine = engine()
        var forwardSec = 0.0
        var backSec = 0.0
        onMain {
            val session = (engine as ExoVideoPlayerEngine).sessionPlayer
            forwardSec = session.seekForwardIncrement / 1000.0
            backSec = session.seekBackIncrement / 1000.0
            session.seekForward()
        }
        onMain { engine.startPlayback(600.0, initialPlayWhenReady = true, rewindOnResume = true) }
        onMain {
            val session = (engine as ExoVideoPlayerEngine).sessionPlayer
            session.seekForward()
            session.seekBack()
        }

        assertTrue(forwardSec > 0.0 && backSec > 0.0)
        assertEquals(
            listOf(forwardSec, forwardSec, -backSec),
            engine.events.replayCache.filterIsInstance<VideoPlayerEvent.SessionSeekBy>().map { it.deltaSec },
        )
        assertTrue(
            "a relative seek is never turned into an absolute target here",
            engine.events.replayCache.filterIsInstance<VideoPlayerEvent.SessionTransport>().isEmpty(),
        )
    }

    // A tick sampled while a skip is on its way up would pull the screen's seek bar back under it.
    @Test
    fun theTickBehindASystemSkipIsSkippedOnce() {
        val engine = engine()
        onMain { engine.startPlayback(null, initialPlayWhenReady = true, rewindOnResume = true) }

        listOf<Player.() -> Unit>({ seekForward() }, { seekTo(8_000) }).forEach { skip ->
            waitFor("a tick") { engine.eventsAfterTheSkip().any { it is VideoPlayerEvent.Time } }
            // Holding the main thread past an interval makes the next tick due behind the skip.
            onMain {
                (engine as ExoVideoPlayerEngine).sessionPlayer.skip()
                Thread.sleep(PlaybackTicker.TICK_INTERVAL_MS + 100)
            }
            onMain {
                assertTrue("no tick after the skip", engine.eventsAfterTheSkip().none { it is VideoPlayerEvent.Time })
            }
        }
        waitFor("the tick after that") { engine.eventsAfterTheSkip().any { it is VideoPlayerEvent.Time } }
    }

    private fun VideoPlayerEngine.eventsAfterTheSkip() =
        events.replayCache.takeLastWhile { it !is VideoPlayerEvent.SessionSeekBy && it !is VideoPlayerEvent.SessionTransport }

    // §11.10.2. The fixture is 12 s long, so a window at 3590 s loads up to 3602 s.

    private val roomWindow = WatchRoomStream(window = 10, startSec = 3_590)
    private val movedWindow = WatchRoomStream(window = 11, startSec = 60)
    private var roomMoves = 0L

    /** As the room's place moves, unless its [generation] is an old one. */
    private fun inRoom(
        stream: WatchRoomStream? = null,
        mode: PlaybackMode = PlaybackMode.Remux,
        subtitle: Int? = 1,
        isBitmap: Boolean = false,
        version: Long = 0,
        generation: Long = ++roomMoves,
    ) = RoomPlayback(mode, stream, subtitle, isBitmap, version, generation)

    private fun VideoPlayerEngine.followRoom(room: RoomPlayback, positionSec: Double = 0.0) =
        followRoom(room, positionSec, paused = false)

    private fun roomEngine(
        server: SubtitleFixtureServer,
        api: FakeHlsApi,
        startSec: Double,
        finished: Boolean = false,
        progressiveDataSourceFactory: DataSource.Factory = DefaultHttpDataSource.Factory(),
    ): VideoPlayerEngine {
        server.eventPlaylist = !finished
        val engine = engine(
            playRequest(mode = PlaybackMode.Remux, subtitleTypeIndex = 1, subtitleTracks = mixedSubtitles())
                .copy(watchRoomId = 7),
            api,
            hlsDataSourceFactory = server.factory,
            progressiveDataSourceFactory = progressiveDataSourceFactory,
        )
        onMain {
            engine.startPlayback(startSec, initialPlayWhenReady = true, rewindOnResume = false, room = inRoom(roomWindow))
        }
        return engine
    }

    private fun VideoPlayerEngine.isStillResting() =
        events.replayCache.none { it is VideoPlayerEvent.Time || it == VideoPlayerEvent.IsPlayingChanged(true) }

    private fun VideoPlayerEngine.sessionState() =
        readOnMain { (this as ExoVideoPlayerEngine).sessionPlayer.playbackState }

    private fun VideoPlayerEngine.waitForTimeIn(range: ClosedFloatingPointRange<Double>) =
        waitFor("playback in $range", timeoutMs = 15_000) { latestTimeSec() in range }

    @Test
    fun aRoomsWindowPlaysOnTheFilmsTimeAndANewerOneReplacesIt() {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_590.0)
        val engine = roomEngine(SubtitleFixtureServer(), api, startSec = 3_594.0)
        engine.waitForTimeIn(3_594.5..3_602.0)
        assertEquals(roomWindow, api.fetched.single().roomStream)
        assertTrue(api.subtitleUrls.last().endsWith("?start=3590.0"))

        api.result = HlsManifestResult.Ready("remux", actualStartSec = 58.2)
        onMain { engine.followRoom(inRoom(movedWindow), 61.0) }
        engine.waitForTimeIn(61.0..70.2)

        assertEquals(movedWindow, api.fetched.last().roomStream)
        assertTrue(api.subtitleUrls.last().endsWith("?start=58.2"))
        // The same window again, and one the room has already left, change nothing.
        onMain {
            engine.followRoom(inRoom(movedWindow), 61.0)
            engine.followRoom(inRoom(roomWindow), 3_594.0)
        }
        instrumentation.waitForIdleSync()
        assertEquals(2, api.fetched.size)
        assertTrue("${engine.errors()}", engine.errors().isEmpty())
    }

    /** The new source's text slot looks like the old one's, whose file must not open in it. */
    @Test
    fun aNewWindowWithAnotherTextTrackOpensThatTrackAlone() {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_590.0)
        val server = SubtitleFixtureServer()
        val engine = roomEngine(server, api, startSec = 3_590.0)
        waitFor("the old track's cue", timeoutMs = 15_000) { "One" in engine.cueTexts() }
        val before = server.subtitleRequests(1)

        api.result = HlsManifestResult.Ready("remux", actualStartSec = 60.0)
        onMain { engine.followRoom(inRoom(movedWindow, subtitle = 2, version = 1), 60.0) }
        engine.waitForTimeIn(61.2..62.4)

        waitFor("the new track's cue") { "One" in engine.cueTexts() }
        assertEquals(2, engine.currentSubtitleTypeIndex)
        assertEquals("the old file was opened again", before, server.subtitleRequests(1))
        // Not a number: Media3 asks twice for a file that it opens past the start of its source.
        assertTrue(server.subtitleRequests(2) > 0)
    }

    @Test
    fun aSaveWhileAWindowIsStillOpeningOpensItsSubtitlesInTheNextOneOnly() {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_590.0)
        val server = SubtitleFixtureServer()
        val media = CountDownLatch(1)
        server.mediaGate = media
        val engine = roomEngine(server, api, startSec = 3_590.0)
        waitFor("the old window's first file", timeoutMs = 15_000) { server.requestsEndingWith(".mp4") > 0 }

        val loading = CompletableDeferred<HlsManifestResult>()
        api.suspendedResult = loading
        onMain { engine.followRoom(inRoom(movedWindow, subtitle = 2, version = 1), 60.0) }
        media.countDown()
        waitFor("the old window's tracks") {
            readOnMain { (engine as ExoVideoPlayerEngine).currentTracks.groups.isNotEmpty() }
        }
        SystemClock.sleep(500)
        assertEquals("opened in the old window", 0, server.subtitleRequests(1) + server.subtitleRequests(2))

        loading.complete(HlsManifestResult.Ready("remux", actualStartSec = 60.0))
        waitFor("the new track's cue", timeoutMs = 15_000) { "One" in engine.cueTexts() }
        assertTrue(server.subtitleRequests(2) > 0)
        assertTrue(api.subtitleUrls.last().endsWith("?start=60.0"))
        assertEquals("the old choice was opened", 0, server.subtitleRequests(1))
    }

    /** The owner can save between the request that made the engine and its start. */
    @Test
    fun aRoomStartsWithItsOwnSubtitlesNotThoseOfTheRequest() {
        val server = SubtitleFixtureServer()
        val engine = streamingEngine(server, FakeHlsApi(pathPrefix = "/api"), subtitleTypeIndex = 1, room = inRoom(subtitle = 2))

        waitFor("the cue at 1.0 s", timeoutMs = 15_000) { "One" in engine.cueTexts() }
        assertEquals(2, engine.currentSubtitleTypeIndex)
        assertEquals(0, server.subtitleRequests(1))
    }

    @Test
    fun aRoomsFailedSubtitleIsTriedAgainInItsNextWindow() {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_590.0)
        val server = SubtitleFixtureServer().apply { subtitleFailure = 404 }
        val engine = roomEngine(server, api, startSec = 3_594.0)
        waitFor("the drop", timeoutMs = 15_000) { SUBTITLES_UNAVAILABLE_MESSAGE in engine.statusMessages() }

        server.subtitleFailure = null
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 60.0)
        onMain { engine.followRoom(inRoom(movedWindow), 60.0) }
        waitFor("its cues", timeoutMs = 15_000) { "One" in engine.cueTexts() }
    }

    // The 404 can come before the save that made the new window.
    @Test
    fun aWindowLearnedFromA404GetsItsSubtitlesFromTheRoom() {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.queuedResults += HlsManifestResult.Moved(movedWindow)
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 60.0)
        val server = SubtitleFixtureServer()
        val engine = roomEngine(server, api, startSec = 60.0)
        engine.waitForTimeIn(60.5..72.0)

        // Older news, from before that window.
        onMain { engine.followRoom(inRoom(roomWindow, subtitle = 3, version = 1), 60.5) }
        engine.waitForTimeIn(61.5..72.0)
        assertEquals("subtitles of older settings", 0, server.subtitleRequests(1) + server.subtitleRequests(3))

        onMain { engine.followRoom(inRoom(movedWindow, subtitle = 2, version = 2), 61.5) }
        waitFor("the new window's subtitles") { server.subtitleRequests(2) > 0 }

        // Newer settings whose window the room still has to name: here it is the same one.
        onMain { engine.followRoom(inRoom(null, subtitle = 3, version = 3), 62.0) }
        engine.waitForTimeIn(63.0..72.0)
        assertEquals("subtitles of a window not named yet", 0, server.subtitleRequests(3))
        onMain { engine.followRoom(inRoom(movedWindow, subtitle = 3, version = 3), 63.0) }
        waitFor("the last subtitles") { server.subtitleRequests(3) > 0 }
        assertEquals("the video was loaded again", 2, api.fetched.size)
    }

    @Test
    fun aSourceTheEngineRestartsByItselfHasTheNewestSettings() {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_590.0)
        val engine = roomEngine(SubtitleFixtureServer(), api, startSec = 3_594.0)
        engine.waitForTimeIn(3_594.5..3_602.0)

        onMain { engine.followRoom(inRoom(roomWindow, subtitle = 2, version = 1), 3_595.0) }
        assertEquals("other subtitles start no source", 0L, engine.sourceSettingsVersion)

        onMain { engine.seekTo(3_580.0) }
        waitFor("the window asked for again") { api.fetched.size == 2 }
        assertEquals(1L, engine.sourceSettingsVersion)
    }

    /** Else a failure of the old window would look like one of the new settings' source. */
    @Test
    fun anOldWindowStartedAgainDoesNotCountForSettingsThatHaveYetToNameTheirs() {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_590.0)
        val engine = roomEngine(SubtitleFixtureServer(), api, startSec = 3_594.0)
        engine.waitForTimeIn(3_594.5..3_602.0)

        onMain { engine.followRoom(inRoom(null, version = 1), 3_595.0) }
        onMain { engine.seekTo(3_580.0) }
        waitFor("the old window asked for again") { api.fetched.size == 2 }
        assertEquals(0L, engine.sourceSettingsVersion)

        api.result = HlsManifestResult.Ready("remux", actualStartSec = 60.0)
        onMain { engine.followRoom(inRoom(movedWindow, version = 1), 60.0) }
        waitFor("the new window") { api.fetched.size == 3 }
        assertEquals(1L, engine.sourceSettingsVersion)
    }

    /** The file flags a text track as its default, which Media3 would pick by itself. */
    @Test
    fun aRoomThatGoesDirectWithItsSubtitlesOffShowsNone() {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 0.0)
        val server = SubtitleFixtureServer("direct-webvtt.mkv")
        val engine = roomEngine(server, api, startSec = 0.0, progressiveDataSourceFactory = server.factory)
        engine.waitForTimeIn(0.2..12.0)

        onMain { engine.followRoom(inRoom(null, PlaybackMode.Direct, subtitle = null, version = 1), 0.0) }
        waitFor("the file's text tracks", timeoutMs = 15_000) { engine.subtitleRows().size == 4 }
        engine.waitForTimeIn(1.2..2.4)

        assertTrue(engine.subtitleRows().none { it.selected })
        assertEquals(emptyList<String>(), engine.cueTexts())

        // The choice for a stream that the room has not named yet is not this file's to show.
        onMain { engine.followRoom(inRoom(null, subtitle = 3, version = 2), 2.0) }
        assertNull(engine.currentSubtitleTypeIndex)
        onMain { engine.followRoom(inRoom(null, PlaybackMode.Direct, subtitle = 3, version = 3), 2.0) }
        waitFor("the direct file's own choice") { engine.subtitleRows().last().selected }
    }

    @Test
    fun aRoomsNewModeIsPlayedAtTheRoomsPlaceFromDirectToASessionAndBack() {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_590.0)
        val engine = roomEngine(SubtitleFixtureServer(), api, startSec = 3_594.0)
        engine.waitForTimeIn(3_594.5..3_602.0)

        onMain { engine.followRoom(inRoom(null, PlaybackMode.Direct), 3_596.0) }
        assertEquals(PlaybackMode.Direct.name, selectedQualityId(engine))
        // The room's state can name a stream before this TV knows which mode it is, and the reverse.
        onMain {
            engine.followRoom(inRoom(roomWindow, PlaybackMode.Direct), 3_596.0)
            engine.followRoom(inRoom(null, PlaybackMode.P720Mbps3), 3_596.0)
        }
        instrumentation.waitForIdleSync()
        assertEquals(PlaybackMode.Direct.name, selectedQualityId(engine))
        assertEquals(1, api.fetched.size)

        api.result = HlsManifestResult.Ready(PlaybackMode.P720Mbps3.wireId, actualStartSec = 60.0)
        onMain { engine.followRoom(inRoom(movedWindow, PlaybackMode.P720Mbps3), 61.0) }
        engine.waitForTimeIn(61.0..72.0)

        assertEquals(movedWindow, api.fetched.last().roomStream)
        assertEquals(PlaybackMode.P720Mbps3.name, selectedQualityId(engine))
        assertTrue("${engine.errors()}", engine.errors().isEmpty())
    }

    @Test
    fun theFilmsEndIsNotReportedOnceTheRoomIsLeavingThatWindow() =
        assertEndUnreportedBehind({ it.followRoom(inRoom(movedWindow), 61.0) }, answer = movedWindow, answerSec = 61.0)

    @Test
    fun theFilmsEndIsNotReportedOnceTheViewerSoughtOutOfThatWindow() =
        assertEndUnreportedBehind({ it.seekTo(100.0, awaitsRoom = true) }, answer = roomWindow, answerSec = 3_595.0)

    /** The film ends while [move] has the main thread, so the player's report comes in behind it. */
    private fun assertEndUnreportedBehind(
        move: (VideoPlayerEngine) -> Unit,
        answer: WatchRoomStream,
        answerSec: Double,
    ) {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_590.0)
        val engine = roomEngine(SubtitleFixtureServer(), api, startSec = 3_600.0, finished = true)
        engine.waitForTimeIn(3_600.2..3_602.0)

        val loading = CompletableDeferred<HlsManifestResult>()
        api.suspendedResult = loading
        onMain {
            assertFalse("the end came too early", VideoPlayerEvent.Ended in engine.events.replayCache)
            SystemClock.sleep(3_000)
            move(engine)
        }
        waitFor("the player's own end") { engine.sessionState() == Player.STATE_ENDED }
        assertFalse("everyone would be paused at the end", VideoPlayerEvent.Ended in engine.events.replayCache)

        onMain { engine.followRoom(inRoom(answer), answerSec) }
        loading.complete(HlsManifestResult.Ready("remux", actualStartSec = 58.2))
        // Short of where the film ended, so that only new playback counts.
        engine.waitForTimeIn(answerSec..answerSec + 4)
    }

    @Test
    fun aRoomThatGoesBackFromTheFilmsEndPlaysOnInTheSameWindow() =
        assertRoomGoesBackFromTheEnd(SubtitleFixtureServer())

    // Media3 goes idle on that error and not to its ended state.
    @Test
    fun aRoomThatGoesBackFromASegmentPastTheFilmsEndPlaysOnInTheSameWindow() =
        assertRoomGoesBackFromTheEnd(
            SubtitleFixtureServer().apply {
                segmentPastEnd = true
                segmentHold.countDown()
            },
        )

    private fun assertRoomGoesBackFromTheEnd(server: SubtitleFixtureServer) {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_590.0)
        val engine = roomEngine(server, api, startSec = 3_600.0, finished = true)
        waitFor("the film's end", timeoutMs = 15_000) { VideoPlayerEvent.Ended in engine.events.replayCache }

        server.segmentPastEnd = false
        // What the screen does when it follows the room.
        onMain {
            engine.followRoom(inRoom(roomWindow), 3_595.0)
            engine.seekTo(3_595.0)
            engine.play()
            assertTrue(
                "the screen takes this for having left the end",
                VideoPlayerEvent.Buffering in engine.events.replayCache.takeLastWhile { it != VideoPlayerEvent.Ended },
            )
        }
        engine.waitForTimeIn(3_595.0..3_599.0)
        assertEquals(1, api.fetched.size)
    }

    @Test
    fun aSegmentPastTheFilmsEndIsNotReportedOnceTheViewerSoughtAway() {
        val server = SubtitleFixtureServer().apply { segmentPastEnd = true }
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_590.0)
        val engine = roomEngine(server, api, startSec = 3_600.0)
        waitFor("a segment request", timeoutMs = 15_000) { server.segmentRequests() > 0 }

        onMain { engine.seekTo(100.0, awaitsRoom = true) }
        server.segmentHold.countDown()
        waitFor("the player to give up on it", timeoutMs = 15_000) { engine.sessionState() == Player.STATE_IDLE }
        assertFalse("everyone would be paused at the end", VideoPlayerEvent.Ended in engine.events.replayCache)

        server.segmentPastEnd = false
        onMain { engine.followRoom(inRoom(roomWindow), 3_595.0) }
        engine.waitForTimeIn(3_595.0..3_602.0)
        assertEquals(1, api.fetched.size)
    }

    @Test
    fun aWindowTheRoomIsLeavingDoesNotEndTheWaitByBecomingReady() {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_590.0)
        val engine = roomEngine(SubtitleFixtureServer(), api, startSec = 3_594.0)
        engine.waitForTimeIn(3_594.5..3_602.0)

        api.suspendedResult = CompletableDeferred()
        onMain {
            engine.seekTo(3_597.0)
            engine.followRoom(inRoom(movedWindow), 61.0)
        }
        waitFor("the outgoing source to be ready") { engine.sessionState() == Player.STATE_READY }
        assertTrue(
            "the new window is still loading",
            engine.events.replayCache.takeLastWhile { it != VideoPlayerEvent.Buffering }
                .none { it is VideoPlayerEvent.Ready },
        )
    }

    @Test
    fun aWindowThatWaitsForTheViewersSeekLeavesTheOldPictureItsPlaceInTheFilm() {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_590.0)
        val engine = roomEngine(SubtitleFixtureServer(), api, startSec = 3_594.0)
        engine.waitForTimeIn(3_594.5..3_602.0)
        fun sessionSec() = readOnMain { (engine as ExoVideoPlayerEngine).sessionPlayer.currentPosition / 1000.0 }

        val loading = CompletableDeferred<HlsManifestResult>()
        api.suspendedResult = loading
        onMain {
            engine.followRoom(inRoom(movedWindow), 61.0)
            engine.seekTo(5_000.0, awaitsRoom = true)
        }
        fun qualityEvents() = engine.events.replayCache.count { it is VideoPlayerEvent.QualityOptionsChanged }
        val whileLoading = qualityEvents()
        loading.complete(HlsManifestResult.Ready("remux", actualStartSec = 58.2))
        waitFor("the new window to be open") { qualityEvents() > whileLoading }
        assertTrue("the system sees ${sessionSec()}", sessionSec() in 3_594.0..3_602.0)

        onMain { engine.followRoom(inRoom(movedWindow), 61.0) }
        engine.waitForTimeIn(61.0..70.2)
        assertTrue("the system sees ${sessionSec()}", sessionSec() in 61.0..70.2)
        assertEquals(2, api.fetched.size)
    }

    @Test
    fun aViewersSeekOutsideTheRoomsWindowRestsAtItsTargetUntilTheRoomAnswers() {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_590.0)
        val engine = roomEngine(SubtitleFixtureServer(), api, startSec = 3_591.0)
        engine.waitForTimeIn(3_591.5..3_602.0)

        listOf(100.0 to 3_595.0, 5_000.0 to 3_598.0).forEach { (target, answer) ->
            onMain { engine.seekTo(target, awaitsRoom = true) }
            SystemClock.sleep(1_500)
            assertEquals("a tick would pull the seek bar back", VideoPlayerEvent.Buffering, engine.events.replayCache.last())
            assertEquals("the room alone opens a window", 1, api.fetched.size)
            // Nor are new subtitles the answer.
            val saved = inRoom(roomWindow, subtitle = 2, version = roomMoves, generation = roomMoves)
            onMain { engine.followRoom(saved, positionSec = 3_592.0) }
            SystemClock.sleep(300)
            assertEquals(VideoPlayerEvent.Buffering, engine.events.replayCache.last { it !is VideoPlayerEvent.TracksChanged })

            // The room kept its window: the viewer goes where the room is.
            onMain { engine.followRoom(inRoom(roomWindow), answer) }
            engine.waitForTimeIn(answer..3_602.0)
        }
        assertTrue("${engine.errors()}", engine.errors().isEmpty())
    }

    @Test
    fun aRoomBeforeTheAssumedStartOfItsWindowMakesThePlayerAskOnceForTheMeasuredOne() {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_590.0)
        val engine = roomEngine(SubtitleFixtureServer(), api, startSec = 3_594.0)
        engine.waitForTimeIn(3_594.5..3_602.0)

        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_584.0)
        onMain { engine.followRoom(inRoom(roomWindow), 3_587.0) }
        engine.waitForTimeIn(3_587.0..3_589.9)
        assertEquals(listOf(roomWindow, roomWindow), api.fetched.map { it.roomStream })

        onMain { engine.seekTo(3_580.0) }
        SystemClock.sleep(1_000)
        assertEquals("a start that stays later must not reload for ever", 2, api.fetched.size)
        assertEquals(VideoPlayerEvent.Buffering, engine.events.replayCache.last())
    }

    @Test
    fun aViewersSeekWhileTheRoomsWindowLoadsStillRestsUntilTheRoomAnswers() {
        val api = FakeHlsApi(pathPrefix = "/api")
        val loading = CompletableDeferred<HlsManifestResult>()
        api.suspendedResult = loading
        val engine = roomEngine(SubtitleFixtureServer(), api, startSec = 3_594.0)
        waitFor("the playlist request") { api.fetched.isNotEmpty() }

        // Even the window's very start: what it holds is not known before it is loaded.
        onMain { engine.seekTo(3_590.0, awaitsRoom = true) }
        loading.complete(HlsManifestResult.Ready("remux", actualStartSec = 3_590.0))
        SystemClock.sleep(1_500)
        assertTrue("nothing plays before the answer", engine.isStillResting())
        assertTrue("the window is not put on screen either", api.subtitleUrls.isEmpty())

        // Late news of a window the room has left is not the answer.
        onMain { engine.followRoom(inRoom(WatchRoomStream(window = 9, startSec = 0)), 3_595.0) }
        SystemClock.sleep(500)
        assertTrue(engine.isStillResting())

        onMain { engine.followRoom(inRoom(roomWindow), 3_595.0) }
        engine.waitForTimeIn(3_595.0..3_602.0)
        assertEquals(1, api.fetched.size)
    }

    @Test
    fun aRoomPlaceBeforeTheAssumedStartIsAskedAboutAgainAlsoWhenItCameWhileLoading() {
        val api = FakeHlsApi(pathPrefix = "/api")
        val loading = CompletableDeferred<HlsManifestResult>()
        api.suspendedResult = loading
        val engine = roomEngine(SubtitleFixtureServer(), api, startSec = 3_594.0)
        waitFor("the playlist request") { api.fetched.isNotEmpty() }

        onMain { engine.seekTo(3_587.0) }
        api.suspendedResult = null
        api.result = HlsManifestResult.Ready("remux", actualStartSec = 3_584.0)
        loading.complete(HlsManifestResult.Ready("remux", actualStartSec = 3_590.0))

        engine.waitForTimeIn(3_587.0..3_589.9)
        assertEquals(2, api.fetched.size)
    }

    @Test
    fun aRoomThatMovesOnWhileTheServerIsBusyIsNotWaitedForWithoutEnd() {
        val api = FakeHlsApi(pathPrefix = "/api")
        api.result = HlsManifestResult.Busy(retryAfterSec = 1)
        val engine = roomEngine(SubtitleFixtureServer(), api, startSec = 3_594.0)

        repeat(2) { moved ->
            waitFor("a retry") { readOnMain { api.fetched.count { it.roomStream?.window == 10L + moved } } >= 2 }
            onMain { engine.followRoom(inRoom(WatchRoomStream(window = 11L + moved, startSec = 3_600)), 3_610.0) }
        }

        waitFor("the busy error", timeoutMs = 15_000) { engine.errors().isNotEmpty() }
        assertEquals(1 + HLS_CAPACITY_RETRY_MAX_ATTEMPTS, api.fetched.size)
        assertEquals(listOf(10L, 11L, 12L), api.fetched.map { it.roomStream?.window }.distinct())
    }

    @Test
    fun aRoomFileThatFailsBeforeTheFirstPictureDoesNotRenewTheRetries() {
        val server = SubtitleFixtureServer().apply { segmentFailure = 500 }
        val api = FakeHlsApi(pathPrefix = "/api")
        val busy = HlsManifestResult.Busy(retryAfterSec = 1)
        api.queuedResults += List(3) { busy }
        api.queuedResults += HlsManifestResult.Ready("remux", actualStartSec = 3_590.0)
        api.result = busy
        val engine = roomEngine(server, api, startSec = 3_594.0)

        waitFor("the busy error", timeoutMs = 15_000) { engine.errors().isNotEmpty() }
        assertTrue("a segment was asked for", server.segmentRequests() > 0)
        assertEquals("one answer and one budget of retries", 1 + 1 + HLS_CAPACITY_RETRY_MAX_ATTEMPTS, api.fetched.size)
    }
}
