package com.igloo.blindpenguincoder.feature.player

import android.app.Activity
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestLifecycleOwner
import com.igloo.blindpenguincoder.clickActionLabelled
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.model.UpdateWatchProgressRequest
import com.igloo.blindpenguincoder.data.model.WatchRoomStream
import com.igloo.blindpenguincoder.data.model.WatchedData
import com.igloo.blindpenguincoder.feature.auth.toFailureNotice
import com.igloo.blindpenguincoder.findActivity
import com.igloo.blindpenguincoder.isPoliteLiveRegion
import com.igloo.blindpenguincoder.letChromeHide
import com.igloo.blindpenguincoder.moveTo
import com.igloo.blindpenguincoder.playback.media3.FakeVideoPlayerEngine
import com.igloo.blindpenguincoder.playback.media3.VideoPlayerEngine
import com.igloo.blindpenguincoder.playback.model.EpisodeContext
import com.igloo.blindpenguincoder.playback.model.PLAYBACK_FILE_CHANGED_MESSAGE
import com.igloo.blindpenguincoder.playback.model.PlayableAudioTrack
import com.igloo.blindpenguincoder.playback.model.PlayableSubtitleTrack
import com.igloo.blindpenguincoder.playback.model.PlaybackChapter
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.model.RoomNotice
import com.igloo.blindpenguincoder.playback.model.RoomPlayback
import com.igloo.blindpenguincoder.playback.model.RoomPlayhead
import com.igloo.blindpenguincoder.playback.model.TrackOption
import com.igloo.blindpenguincoder.playback.model.TransportCommand
import com.igloo.blindpenguincoder.playback.model.UpNextEpisode
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import com.igloo.blindpenguincoder.playback.model.VideoPlayerEvent
import com.igloo.blindpenguincoder.playback.model.playbackModeLabel
import com.igloo.blindpenguincoder.pressBack
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testVideoPlayRequest
import com.igloo.blindpenguincoder.tvTestConfig
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §11.8
@RunWith(AndroidJUnit4::class)
class VideoPlayerScreenTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private lateinit var engine: FakeVideoPlayerEngine
    private lateinit var viewModel: VideoPlayerViewModel
    private val savedRequests = mutableListOf<UpdateWatchProgressRequest>()
    private var closes = 0
    private var failProgressSaves = false
    private var hostActivity: Activity? = null
    private lateinit var restorationTester: StateRestorationTester
    private val restorationEngines = mutableListOf<FakeVideoPlayerEngine>()
    private val engineRequests = mutableListOf<VideoPlayRequest>()
    private val requestedModes = mutableListOf<PlaybackMode>()
    private var currentRequest by mutableStateOf<VideoPlayRequest?>(null)

    // Closing unmounts the screen, which is what fires the exit save.
    private var open by mutableStateOf(true)

    private var room by mutableStateOf<PlayerRoom?>(null)
    private var roomClockMs = 0L
    // The room's own generation when the screen has not been given it yet.
    private var newestRoomGeneration: Long? = null
    private val roomReports = mutableListOf<Pair<TransportCommand, Double>>()
    private val roomStarts = mutableListOf<Double>()
    private var roomRestarts = 0
    private var networkRecovery by mutableStateOf(0)

    private val advanced = mutableListOf<VideoPlayRequest>()
    private val prepared = mutableListOf<UpNextEpisode>()
    private var prepareUpNext: suspend (UpNextEpisode) -> ApiResult<VideoPlayRequest> = {
        ApiResult.Success(nextRequest)
    }

    private var rereads = 0
    private var rereadFile: suspend () -> ApiResult<Unit> = { ApiResult.Failure(AppError.Network) }

    private lateinit var lifecycleOwner: TestLifecycleOwner

    private val upNextEpisode = UpNextEpisode(
        id = 901,
        seasonNumber = 1,
        episodeNumber = 4,
        name = "The You You Are",
        stillUrl = null,
        resumable = false,
    )

    private fun episodeRequest(
        resumable: Boolean = false,
        durationSec: Double? = 7200.0,
    ) = testVideoPlayRequest(media = PlaybackMediaRef.Episode(900)).copy(
        title = "Severance · S1 E3 · In Perpetuity",
        durationSec = durationSec,
        episode = EpisodeContext(seasonNumber = 1, upNext = upNextEpisode.copy(resumable = resumable)),
    )

    private val nextRequest = testVideoPlayRequest(resumeAtSec = 600.0).copy(
        media = PlaybackMediaRef.Episode(901),
        title = "Severance · S1 E4 · The You You Are",
        episode = EpisodeContext(seasonNumber = 1),
        promptForResume = false,
    )

    /** Ordinal 1 is a bitmap stream an HLS source cannot serve. */
    private fun mixedSubtitleTracks() = listOf(
        PlayableSubtitleTrack(label = "English"),
        PlayableSubtitleTrack(label = "English · PGS"),
        PlayableSubtitleTrack(label = "Spanish"),
    )

    private fun chapterFixture() = listOf(
        PlaybackChapter(title = "Opening Credits", startTimeSec = 0.0),
        PlaybackChapter(title = "", startTimeSec = 600.0),
        PlaybackChapter(title = "The Heist", startTimeSec = 1800.0),
    )

    private fun setContent(request: VideoPlayRequest = testVideoPlayRequest()) {
        engine = FakeVideoPlayerEngine()
        currentRequest = request
        engineRequests.clear()
        requestedModes.clear()
        savedRequests.clear()
        closes = 0
        failProgressSaves = false
        open = true
        advanced.clear()
        prepared.clear()
        prepareUpNext = { ApiResult.Success(nextRequest) }
        rereads = 0
        viewModel = VideoPlayerViewModel(
            saveProgress = { _, body ->
                savedRequests += body
                if (failProgressSaves) {
                    ApiResult.Failure(AppError.Network)
                } else {
                    ApiResult.Success(WatchedData(watched = false))
                }
            },
            onWatchedStateCommitted = {},
        )
        lifecycleOwner = TestLifecycleOwner()
        lifecycleOwner.registry.currentState = Lifecycle.State.RESUMED
        composeRule.setContent {
            PlayerHost(
                engineFactory = { engineRequest ->
                    engine.setCurrentTrackSelection(
                        engineRequest.audioTypeIndex,
                        engineRequest.subtitleTypeIndex,
                    )
                    engine
                },
                prepareUpNext = { next ->
                    prepared += next
                    prepareUpNext(next)
                },
                onAdvance = { next ->
                    advanced += next
                    open = false
                },
            )
        }
        composeRule.waitForIdle()
    }

    private fun setRestorableContent(request: VideoPlayRequest = testVideoPlayRequest()) {
        savedRequests.clear()
        closes = 0
        failProgressSaves = false
        open = true
        currentRequest = request
        restorationEngines.clear()
        engineRequests.clear()
        requestedModes.clear()
        viewModel = VideoPlayerViewModel(
            saveProgress = { _, body ->
                savedRequests += body
                ApiResult.Success(WatchedData(watched = false))
            },
            onWatchedStateCommitted = {},
        )
        lifecycleOwner = TestLifecycleOwner()
        lifecycleOwner.registry.currentState = Lifecycle.State.RESUMED
        restorationTester = StateRestorationTester(composeRule)
        restorationTester.setContent {
            PlayerHost(
                engineFactory = { engineRequest ->
                    FakeVideoPlayerEngine().also {
                        it.setCurrentTrackSelection(
                            engineRequest.audioTypeIndex,
                            engineRequest.subtitleTypeIndex,
                        )
                        engine = it
                        restorationEngines += it
                    }
                },
                prepareUpNext = { ApiResult.Failure(AppError.Network) },
                onAdvance = {},
            )
        }
        composeRule.waitForIdle()
    }

    @Composable
    private fun PlayerHost(
        engineFactory: (VideoPlayRequest) -> VideoPlayerEngine,
        prepareUpNext: suspend (UpNextEpisode) -> ApiResult<VideoPlayRequest>,
        onAdvance: (VideoPlayRequest) -> Unit,
    ) {
        val context = LocalContext.current
        SideEffect { hostActivity = context.findActivity() }
        IglooTheme {
            CompositionLocalProvider(
                LocalLifecycleOwner provides lifecycleOwner,
                com.igloo.blindpenguincoder.feature.auth.LocalNetworkRecovery provides networkRecovery,
            ) {
                if (open) {
                    VideoPlayerScreen(
                        request = requireNotNull(currentRequest),
                        viewModel = viewModel,
                        onClose = {
                            closes += 1
                            open = false
                        },
                        onPlaybackModeRequested = { mode ->
                            requestedModes += mode
                            currentRequest = requireNotNull(currentRequest).copy(mode = mode)
                        },
                        onTrackSelectionChanged = { audioTypeIndex, subtitleTypeIndex ->
                            currentRequest = requireNotNull(currentRequest).copy(
                                audioTypeIndex = audioTypeIndex,
                                subtitleTypeIndex = subtitleTypeIndex,
                            )
                        },
                        engineFactory = { _, engineRequest ->
                            engineRequests += engineRequest
                            engineFactory(engineRequest)
                        },
                        prepareUpNext = prepareUpNext,
                        onAdvance = onAdvance,
                        rereadFile = {
                            rereads += 1
                            rereadFile()
                        },
                        room = room,
                        topBarAccessory = room?.let { { Box(Modifier.testTag("room_badge")) } },
                    )
                }
            }
        }
    }

    private val roomRequest = testVideoPlayRequest(mode = PlaybackMode.Remux)
        .copy(watchRoomId = 7, promptForResume = false)

    private fun roomAt(
        playhead: RoomPlayhead?,
        generation: Long,
        notice: RoomNotice? = null,
        startPlaying: Boolean = true,
        stream: WatchRoomStream? = null,
        request: VideoPlayRequest = roomRequest,
        settingsVersion: Long = 0,
        confirmed: RoomPlayhead? = playhead,
    ) =
        PlayerRoom(
            playhead = playhead,
            confirmed = confirmed,
            request = request,
            stream = stream,
            followGeneration = generation,
            settingsVersion = settingsVersion,
            notice = notice,
            startPlaying = startPlaying,
            clock = { roomClockMs },
            hasLeft = { seen, _ -> seen != (newestRoomGeneration ?: generation) },
            onTransport = { command, positionSec -> roomReports += command to positionSec },
            onPlaybackStarted = { roomStarts += it },
            onRestarted = { roomRestarts++ },
        )

    private fun setRoomContent(
        playhead: RoomPlayhead? = RoomPlayhead(false, 100.0, atMs = 0),
        startPlaying: Boolean = true,
        stream: WatchRoomStream? = null,
    ) {
        roomClockMs = 0L
        roomReports.clear()
        roomStarts.clear()
        roomRestarts = 0
        room = roomAt(playhead, generation = 1, startPlaying = startPlaying, stream = stream)
        setContent(roomRequest.copy(resumeAtSec = playhead?.positionSec))
    }

    private fun startPlaying() {
        engine.emit(VideoPlayerEvent.Ready(7200.0))
        engine.emit(VideoPlayerEvent.IsPlayingChanged(true))
        composeRule.waitForIdle()
    }

    private fun emitTracks() {
        engine.audioTypeIndices["1:0"] = 0
        engine.audioTypeIndices["2:0"] = 1
        engine.subtitleTypeIndices["3:0"] = 0
        engine.emit(
            VideoPlayerEvent.TracksChanged(
                audio = listOf(
                    TrackOption(
                        id = "1:0",
                        label = "English · 5.1 surround",
                        selected = engine.currentAudioTypeIndex == null ||
                            engine.currentAudioTypeIndex == 0,
                    ),
                    TrackOption(
                        id = "2:0",
                        label = "Spanish · Stereo",
                        selected = engine.currentAudioTypeIndex == 1,
                    ),
                ),
                subtitles = listOf(
                    TrackOption(
                        id = "3:0",
                        label = "English",
                        selected = engine.currentSubtitleTypeIndex == 0,
                    ),
                ),
            ),
        )
        composeRule.waitForIdle()
    }

    private fun emitHlsSubtitleRows() {
        engine.subtitleTypeIndices["sub:0"] = 0
        engine.subtitleTypeIndices["sub:1"] = 1
        engine.emit(
            VideoPlayerEvent.TracksChanged(
                audio = emptyList(),
                subtitles = listOf(
                    TrackOption(id = "sub:0", label = "English", selected = false),
                    TrackOption(id = "sub:1", label = "English · PGS", selected = true),
                ),
            ),
        )
        composeRule.waitForIdle()
    }

    private fun emitQualityOptions(
        selectedId: String = "Direct",
        requestedMode: PlaybackMode = PlaybackMode.valueOf(selectedId),
    ) {
        engine.emit(qualityOptionsEvent(selectedId, requestedMode))
        composeRule.waitForIdle()
    }

    private fun qualityOptionsEvent(
        selectedId: String,
        requestedMode: PlaybackMode,
    ) = VideoPlayerEvent.QualityOptionsChanged(
        PlaybackMode.entries.map { mode ->
            TrackOption(
                id = mode.name,
                label = playbackModeLabel(mode),
                selected = selectedId == mode.name,
            )
        },
        requestedMode,
    )

    private fun awaitSaveCount(expected: Int) {
        composeRule.waitUntil(timeoutMillis = 5_000) { savedRequests.size >= expected }
    }

    /** One-second ticks: the cadence a real engine accrues played time from. */
    private fun playThrough(fromSec: Int, toSec: Int, durationSec: Double = 7200.0) {
        (fromSec..toSec).forEach { position ->
            engine.emit(VideoPlayerEvent.Time(position.toDouble(), durationSec))
        }
        composeRule.waitForIdle()
    }

    // Keys land on the focused node, so a menu opens by walking focus Right onto its button.
    private fun openPlayerMenu(buttonTag: String) {
        composeRule.onNodeWithTag("movie_play_pause")
            .performKeyInput { pressKey(Key.DirectionRight) }
        var focusedTag = "movie_forward"
        for (tag in listOf("movie_chapters", "movie_audio", "movie_subtitles", "movie_quality")) {
            if (focusedTag == buttonTag) break
            if (composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty()) continue
            composeRule.onNodeWithTag(focusedTag)
                .performKeyInput { pressKey(Key.DirectionRight) }
            focusedTag = tag
        }
        val button = composeRule.onNodeWithTag(buttonTag)
        button.assertIsFocused()
        button.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
    }

    @Test
    fun permissionRecoveryRebuildsOnceAtTheSavedVideoPosition() {
        setContent()
        engine.emit(VideoPlayerEvent.Time(currentSec = 600.0, durationSec = 7200.0))
        engine.emit(VideoPlayerEvent.Error("Local network access was revoked."))
        composeRule.waitForIdle()
        val failedEngine = engine
        engine = FakeVideoPlayerEngine()
        composeRule.runOnIdle { networkRecovery = 1 }
        composeRule.waitForIdle()
        assertTrue(failedEngine.released)
        assertEquals(listOf("start:600.0:true"), engine.playbackCommands)
        composeRule.runOnIdle { networkRecovery = 1 }
        composeRule.waitForIdle()
        assertEquals(listOf("start:600.0:true"), engine.playbackCommands)
    }

    @Test
    fun noResumeStartsFromTheBeginningAndFocusLandsOnPlayPause() {
        setContent()

        assertEquals(listOf("start:null:true"), engine.playbackCommands)
        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()
        composeRule.onNodeWithTag("movie_loading").assertExists()
        composeRule.onNodeWithTag("movie_resume_prompt").assertDoesNotExist()
    }

    @Test
    fun resumePromptGatesStartAndResumeStartsAtThePosition() {
        setContent(testVideoPlayRequest(resumeAtSec = 900.0))

        assertEquals(emptyList<String>(), engine.playbackCommands)
        composeRule.onNodeWithText("Resume from 15:00?").assertExists()
        val resume = composeRule.onNodeWithTag("movie_resume")
        resume.assertIsFocused()
        // §9.3: TalkBack for TV would move to the controls behind the prompt.
        composeRule.onNodeWithTag("movie_back").assertDoesNotExist()
        // The heading shows a timecode; the button speaks it, because digits read as noise.
        resume.assertContentDescriptionEquals("Resume from 15 minutes")

        resume.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertEquals(listOf("start:900.0:true"), engine.playbackCommands)
        composeRule.onNodeWithTag("movie_resume_prompt").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()
    }

    @Test
    fun startOverStartsFromTheBeginning() {
        setContent(testVideoPlayRequest(resumeAtSec = 900.0))

        composeRule.onNodeWithTag("movie_resume")
            .performKeyInput { pressKey(Key.DirectionDown) }
        val startOver = composeRule.onNodeWithTag("movie_start_over")
        startOver.assertIsFocused()
        startOver.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertEquals(listOf("start:null:true"), engine.playbackCommands)
    }

    @Test
    fun pausedIntentAndPositionRestoreWithoutAutoplayUntilExplicitPlay() {
        setRestorableContent()
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 600.0, durationSec = 7200.0))
        composeRule.waitForIdle()

        val playPause = composeRule.onNodeWithTag("movie_play_pause")
        playPause.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        playPause.assertContentDescriptionEquals("Play")
        val originalEngine = engine

        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()

        assertTrue(originalEngine.released)
        assertEquals(2, restorationEngines.size)
        assertEquals(listOf("start:600.0:false"), engine.playbackCommands)
        composeRule.onNodeWithText("10:00", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("movie_play_pause")
            .assertIsFocused()
            .assertContentDescriptionEquals("Play")

        composeRule.onNodeWithTag("movie_play_pause")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertEquals(listOf("start:600.0:false", "play"), engine.playbackCommands)
        composeRule.onNodeWithTag("movie_play_pause")
            .assertContentDescriptionEquals("Pause")
    }

    @Test
    fun playingIntentResumeChoiceAndPositionRestoreWithAutoplay() {
        setRestorableContent(testVideoPlayRequest(resumeAtSec = 900.0))
        composeRule.onNodeWithTag("movie_resume")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 930.0, durationSec = 7200.0))
        composeRule.waitForIdle()
        val originalEngine = engine

        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()

        assertTrue(originalEngine.released)
        assertEquals(2, restorationEngines.size)
        assertEquals(listOf("start:930.0:true"), engine.playbackCommands)
        composeRule.onNodeWithText("15:30", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("movie_resume_prompt").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_play_pause")
            .assertIsFocused()
            .assertContentDescriptionEquals("Pause")
    }

    @Test
    fun backDuringTheResumePromptLeavesThePlayer() {
        setContent(testVideoPlayRequest(resumeAtSec = 900.0))

        composeRule.pressBack()

        assertEquals(1, closes)
        assertEquals(emptyList<String>(), engine.playbackCommands)
        assertTrue(engine.released)
    }

    @Test
    fun theLoadingWordsSitInTheMiddleOfThePicture() {
        setContent()

        val words = composeRule.onNodeWithTag("movie_loading").getUnclippedBoundsInRoot()
        val picture = composeRule.onNodeWithTag("movie_player").getUnclippedBoundsInRoot()

        assertEquals((picture.left + picture.right).value / 2, (words.left + words.right).value / 2, 1f)
    }

    @Test
    fun centerTogglesPlayPauseThroughTheEngine() {
        setContent()
        startPlaying()

        val playPause = composeRule.onNodeWithTag("movie_play_pause")
        playPause.assertContentDescriptionEquals("Pause")
        playPause.performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(listOf("start:null:true", "pause"), engine.playbackCommands)

        engine.emit(VideoPlayerEvent.IsPlayingChanged(false))
        composeRule.waitForIdle()

        playPause.assertContentDescriptionEquals("Play")
        playPause.performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(listOf("start:null:true", "pause", "play"), engine.playbackCommands)
    }

    @Test
    fun centerCanPausePendingAutoplayDuringInitialBufferingAndRebuffering() {
        setContent()

        composeRule.onNodeWithTag("movie_play_pause")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        assertEquals(listOf("start:null:true", "pause"), engine.playbackCommands)

        engine.emit(VideoPlayerEvent.PlayWhenReadyChanged(true))
        engine.emit(VideoPlayerEvent.IsPlayingChanged(true))
        engine.emit(VideoPlayerEvent.Buffering)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("movie_play_pause")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertEquals(listOf("start:null:true", "pause", "pause"), engine.playbackCommands)
    }

    @Test
    fun dedicatedPlayPauseAndToggleKeysStayDistinct() {
        setContent()
        startPlaying()
        val transport = composeRule.onNodeWithTag("movie_play_pause")

        transport.performKeyInput { pressKey(Key.MediaPause) }
        transport.performKeyInput { pressKey(Key.MediaPause) }
        transport.performKeyInput { pressKey(Key.MediaPlay) }
        transport.performKeyInput { pressKey(Key.MediaPlay) }
        transport.performKeyInput { pressKey(Key.MediaPlayPause) }
        composeRule.waitForIdle()

        assertEquals(
            listOf("start:null:true", "pause", "pause", "play", "play", "pause"),
            engine.playbackCommands,
        )
    }

    // §11.10.2

    @Test
    fun aRoomFixesTheTracksAndSavesNoProgress() {
        setRoomContent()
        startPlaying()
        emitTracks()
        engine.emit(VideoPlayerEvent.Time(currentSec = 400.0, durationSec = 7200.0))
        composeRule.onNodeWithTag("movie_play_pause").performKeyInput { pressKey(Key.DirectionCenter) }
        engine.emit(VideoPlayerEvent.PlayWhenReadyChanged(false))
        composeRule.waitForIdle()

        listOf("movie_audio", "movie_subtitles", "movie_quality", "movie_chapters").forEach { tag ->
            composeRule.onNodeWithTag(tag).assertDoesNotExist()
        }
        composeRule.onNodeWithTag("room_badge").assertExists()
        open = false
        composeRule.waitForIdle()
        assertEquals(emptyList<UpdateWatchProgressRequest>(), savedRequests)
    }

    @Test
    fun everyPressIsTheViewersCommandToTheRoom() {
        setRoomContent()
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 100.0, durationSec = 7200.0))
        composeRule.waitForIdle()
        val playPause = composeRule.onNodeWithTag("movie_play_pause")

        playPause.performKeyInput { pressKey(Key.DirectionCenter) }
        playPause.performKeyInput { pressKey(Key.MediaFastForward) }
        engine.emit(VideoPlayerEvent.SessionTransport(TransportCommand.Play))
        composeRule.waitForIdle()

        assertEquals(
            listOf(
                TransportCommand.Pause to 100.0,
                TransportCommand.SeekTo(110.0) to 110.0,
                TransportCommand.Play to 110.0,
            ),
            roomReports,
        )
    }

    @Test
    fun theRoomIsFollowedOnlyPastTheDriftToleranceAndNeverEchoedBack() {
        setRoomContent()
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 101.0, durationSec = 7200.0))
        composeRule.waitForIdle()
        val joined = engine.playbackCommands.toList()

        roomClockMs = 1_000
        room = roomAt(RoomPlayhead(false, 101.5, atMs = 1_000), generation = 2)
        composeRule.waitForIdle()
        assertEquals(joined + "play", engine.playbackCommands)

        room = roomAt(RoomPlayhead(true, 3_600.0, atMs = 1_000), generation = 3)
        composeRule.waitForIdle()
        assertEquals(joined + listOf("play", "seek:3600.0", "pause"), engine.playbackCommands)
        assertTrue("following must not be sent back as this viewer's", roomReports.isEmpty())
    }

    @Test
    fun theRoomsStreamIsPlayedFromTheStartAndFollowedWhenItMoves() {
        val first = WatchRoomStream(window = 10, startSec = 90)
        val second = WatchRoomStream(window = 11, startSec = 3_590)
        setRoomContent(stream = first)
        startPlaying()
        assertEquals(first, engine.room?.stream)
        assertTrue("the start says it all", engine.roomFollows.isEmpty())

        // This viewer's own seek leaves it to the engine whether it has to wait for the room.
        composeRule.onNodeWithTag("movie_play_pause").performKeyInput { pressKey(Key.MediaRewind) }
        composeRule.waitForIdle()
        assertEquals(listOf(90.0), engine.seeksAwaitingRoom)

        roomClockMs = 5_000
        room = roomAt(RoomPlayhead(false, 3_600.0, atMs = 3_000), generation = 2, stream = second)
        composeRule.waitForIdle()
        val followed = engine.roomFollows.single()
        assertEquals(second to 3_602.0, followed.room.stream to followed.positionSec)
        assertEquals("following never waits for the room", listOf(90.0), engine.seeksAwaitingRoom)
    }

    @Test
    fun theOwnersSettingsReachThePlayerInOneStepAtTheRoomsOwnPlace() {
        val confirmed = RoomPlayhead(false, 100.0, atMs = 0)
        val second = WatchRoomStream(window = 11, startSec = 90)
        setRoomContent(playhead = confirmed, stream = WatchRoomStream(window = 10, startSec = 90))
        startPlaying()

        // The room has not answered this viewer's own seek yet.
        val seeking = RoomPlayhead(false, 500.0, atMs = 0)
        val saved = roomRequest.copy(mode = PlaybackMode.P720Mbps3, subtitleTypeIndex = 1)
        room = roomAt(seeking, generation = 1, stream = second, request = saved, settingsVersion = 1, confirmed = confirmed)
        composeRule.waitForIdle()

        val followed = engine.roomFollows.single()
        assertEquals(RoomPlayback(saved.mode, second, 1, false, settingsVersion = 1, followGeneration = 1), followed.room)
        assertEquals(100.0, followed.positionSec, 0.0)
        assertFalse(followed.paused)
        assertTrue(roomReports.isEmpty())
    }

    @Test
    fun aRepairThatOvertookTheFailureIsTriedOnceMoreAndOnlyOnce() {
        val direct = roomRequest.copy(mode = PlaybackMode.Direct)
        setRoomContent()
        room = roomAt(room!!.playhead, generation = 1, request = direct)
        startPlaying()
        val loading = engine
        engine = FakeVideoPlayerEngine()
        room = roomAt(room!!.playhead, generation = 1, request = direct, settingsVersion = 1)
        composeRule.waitForIdle()
        assertFalse("nothing has failed yet", loading.released)

        loading.emit(VideoPlayerEvent.Error("This room's movie file was replaced."))
        composeRule.waitForIdle()
        assertTrue(loading.released)
        composeRule.onNodeWithContentDescription("Retry playing movie").assertDoesNotExist()

        val second = engine
        second.emit(VideoPlayerEvent.Error("This room's movie file was replaced."))
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Retry playing movie").assertIsFocused()
        assertFalse(second.released)
    }

    /** A forgotten room that is put back has the new settings before their stream. */
    @Test
    fun aRepairWaitsForTheStreamOfTheNewSettings() {
        setRoomContent(stream = WatchRoomStream(window = 10, startSec = 0))
        startPlaying()
        val failed = engine
        engine.emit(VideoPlayerEvent.Error("The server is busy."))
        composeRule.waitForIdle()

        engine = FakeVideoPlayerEngine()
        room = roomAt(room!!.playhead, generation = 1, settingsVersion = 1)
        composeRule.waitForIdle()
        assertFalse("there is no stream to start yet", failed.released)

        val named = WatchRoomStream(window = 11, startSec = 90)
        room = roomAt(room!!.playhead, generation = 2, stream = named, settingsVersion = 1)
        composeRule.waitForIdle()
        assertTrue(failed.released)
        assertEquals("start:100.0:true", engine.playbackCommands.first())
        assertEquals(1L, engine.sourceSettingsVersion)
        composeRule.onNodeWithContentDescription("Retry playing movie").assertDoesNotExist()
    }

    @Test
    fun aSourceStartedWithTheNewestSettingsIsNotTriedAgain() {
        setRoomContent(stream = WatchRoomStream(window = 10, startSec = 0))
        startPlaying()
        val moved = WatchRoomStream(window = 11, startSec = 90)
        room = roomAt(room!!.playhead, generation = 2, stream = moved, settingsVersion = 1)
        composeRule.waitForIdle()

        engine.emit(VideoPlayerEvent.Error("The server is busy."))
        composeRule.waitForIdle()

        assertFalse(engine.released)
        composeRule.onNodeWithContentDescription("Retry playing movie").assertIsFocused()
    }

    @Test
    fun aDirectRoomThatFailedHerePlaysItsReplacedFileOnceItsOwnerSavesTheSettings() {
        val direct = roomRequest.copy(mode = PlaybackMode.Direct)
        setRoomContent()
        room = roomAt(room!!.playhead, generation = 1, request = direct)
        startPlaying()
        val failed = engine
        engine.emit(VideoPlayerEvent.Error("This room's movie file was replaced."))
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Retry playing movie").assertIsFocused()

        engine = FakeVideoPlayerEngine()
        room = roomAt(room!!.playhead, generation = 2, request = direct)
        composeRule.waitForIdle()
        assertFalse("a member's command is not a repair", failed.released)

        // A direct room's repair names no stream and the settings it had. Others have moved on, and
        // this viewer's own seek from before the failure has no answer yet.
        roomClockMs = 5_000
        room = roomAt(
            RoomPlayhead(false, 40.0, atMs = 4_000),
            generation = 3,
            request = direct,
            settingsVersion = 1,
            confirmed = RoomPlayhead(true, 900.0, atMs = 4_000),
        )
        composeRule.waitForIdle()

        assertTrue(failed.released)
        assertEquals("start:900.0:false", engine.playbackCommands.first())
        assertEquals("the unanswered seek is not followed", 1, roomRestarts)
        composeRule.onNodeWithContentDescription("Retry playing movie").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()

        // The new file's tracks are read after the event.
        val reloaded = engine
        engine = FakeVideoPlayerEngine()
        val replaced = direct.copy(subtitleTracks = listOf(PlayableSubtitleTrack("English")), subtitleTypeIndex = 0)
        room = roomAt(room!!.playhead, generation = 3, request = replaced, settingsVersion = 1)
        composeRule.waitForIdle()
        assertFalse("other tracks alone do not stop the picture", reloaded.released)
        assertEquals(0, reloaded.currentSubtitleTypeIndex)
    }

    @Test
    fun aRoomWhoseStateIsNotKnownYetIsNotFollowed() {
        setRoomContent(playhead = null)
        startPlaying()

        assertEquals(listOf("start:null:true"), engine.playbackCommands)
        assertEquals(listOf(0.0), roomStarts)

        // Nor is a paused room that this viewer starts alone, also when its owner saves meanwhile.
        room = roomAt(
            playhead = null,
            generation = 2,
            stream = WatchRoomStream(window = 11, startSec = 90),
            settingsVersion = 1,
            confirmed = RoomPlayhead(true, 100.0, atMs = 0),
        )
        composeRule.waitForIdle()
        val followed = engine.roomFollows.single()
        assertEquals(100.0, followed.positionSec, 0.0)
        assertFalse(followed.paused)
    }

    @Test
    fun theFirstFrameIsReportedOnceAndTheEndPausesTheRoom() {
        setRoomContent()
        startPlaying()
        engine.emit(VideoPlayerEvent.IsPlayingChanged(false))
        engine.emit(VideoPlayerEvent.IsPlayingChanged(true))
        engine.emit(VideoPlayerEvent.Time(currentSec = 7_200.0, durationSec = 7200.0))
        engine.emit(VideoPlayerEvent.Ended)
        composeRule.waitForIdle()

        assertEquals(1, roomStarts.size)
        assertEquals(TransportCommand.Pause to 7_200.0, roomReports.last())
    }

    @Test
    fun anEndThatOutrunsTheRoomsLatestMoveNeitherPausesTheRoomNorCloses() {
        setRoomContent()
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 7_199.9, durationSec = 7200.0))
        composeRule.waitForIdle()

        newestRoomGeneration = 2
        engine.emit(VideoPlayerEvent.Ended)
        composeRule.waitForIdle()
        assertTrue("the others' seek would be undone", roomReports.isEmpty())
        room = roomAt(RoomPlayhead(false, 1_000.0, atMs = 0), generation = 2)
        composeRule.waitForIdle()
        assertTrue("seek:1000.0" in engine.playbackCommands)
        assertFalse("the player stays open", engine.released)

        // Once followed, an end is the film's again.
        engine.emit(VideoPlayerEvent.Ended)
        composeRule.waitForIdle()
        assertEquals(TransportCommand.Pause, roomReports.single().first)
        assertTrue(engine.released)
    }

    @Test
    fun anEndThatArrivesBehindASeekAwayFromItIsNotTheFilms() {
        setRoomContent()
        startPlaying()

        // As the engine reports it: a seek or a new source turns it to buffering at once. In one turn
        // of the UI thread, or the screen can collect the end before the buffering is there.
        composeRule.runOnUiThread {
            engine.emit(VideoPlayerEvent.Ended)
            engine.emit(VideoPlayerEvent.Buffering)
        }
        composeRule.waitForIdle()

        assertTrue(roomReports.isEmpty())
        assertFalse("the player stays open", engine.released)
    }

    @Test
    fun whatAnotherMemberDidIsSpokenOverThePlayersOwnWords() {
        setRoomContent()
        startPlaying()

        room = roomAt(RoomPlayhead(false, 100.0, atMs = 0), generation = 1, notice = RoomNotice("Maria joined the room", 1))
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Maria joined the room").assertExists()
    }

    @Test
    fun systemMediaControlsRunThroughTheScreensOwnTransport() {
        setContent()
        startPlaying()

        engine.emit(VideoPlayerEvent.SessionTransport(TransportCommand.Pause))
        engine.emit(VideoPlayerEvent.SessionTransport(TransportCommand.SeekTo(120.0)))
        engine.emit(VideoPlayerEvent.SessionTransport(TransportCommand.Play))
        composeRule.waitForIdle()

        assertEquals(listOf("start:null:true", "pause", "seek:120.0", "play"), engine.playbackCommands)
    }

    @Test
    fun theSystemsRelativeSeeksAddUpOnTheSeekBar() {
        setContent()
        startPlaying()
        tick(100.0)

        engine.emit(VideoPlayerEvent.SessionSeekBy(15.0))
        engine.emit(VideoPlayerEvent.SessionSeekBy(15.0))
        composeRule.waitForIdle()

        assertEquals(listOf("start:null:true", "seek:115.0", "seek:130.0"), engine.playbackCommands)
    }

    @Test
    fun aSystemSeekDroppedAtTheResumeQuestionLeavesNothingBehind() {
        setContent(testVideoPlayRequest(resumeAtSec = 900.0))
        engine.emit(VideoPlayerEvent.SessionSeekBy(15.0))
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), engine.playbackCommands)

        composeRule.onNodeWithTag("movie_resume").performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        engine.emit(VideoPlayerEvent.SessionSeekBy(15.0))
        composeRule.waitForIdle()

        assertEquals(listOf("start:900.0:true", "seek:915.0"), engine.playbackCommands)
    }

    @Test
    fun aSystemSeekDroppedUnderAMenuLeavesNothingBehind() {
        setContent()
        startPlaying()
        emitTracks()
        tick(100.0)
        openPlayerMenu("movie_audio")

        engine.emit(VideoPlayerEvent.SessionSeekBy(15.0))
        composeRule.waitForIdle()
        composeRule.pressBack()
        composeRule.onNodeWithTag("movie_track_menu").assertDoesNotExist()
        tick(400.0)
        engine.emit(VideoPlayerEvent.SessionSeekBy(15.0))
        composeRule.waitForIdle()

        assertEquals(listOf("seek:415.0"), engine.playbackCommands.filter { it.startsWith("seek:") })
    }

    @Test
    fun mediaTransportKeysSeekTenSecondsRegardlessOfChrome() {
        setContent()
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 30.0, durationSec = 7200.0))
        composeRule.waitForIdle()
        composeRule.letChromeHide()

        val playPause = composeRule.onNodeWithTag("movie_play_pause")
        playPause.performKeyInput { pressKey(Key.MediaRewind) }
        playPause.performKeyInput { pressKey(Key.MediaFastForward) }

        assertEquals(
            listOf("start:null:true", "seek:20.0", "seek:30.0"),
            engine.playbackCommands,
        )
    }

    @Test
    fun withChromeHiddenLeftSeeksInsteadOfMovingFocus() {
        setContent()
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 60.0, durationSec = 7200.0))
        composeRule.waitForIdle()
        composeRule.letChromeHide()

        val playPause = composeRule.onNodeWithTag("movie_play_pause")
        playPause.performKeyInput { pressKey(Key.DirectionLeft) }

        assertEquals(listOf("start:null:true", "seek:50.0"), engine.playbackCommands)
        playPause.assertIsFocused()
    }

    @Test
    fun backHidesChromeThenSecondBackCloses() {
        setContent()
        startPlaying()

        composeRule.pressBack()
        assertEquals(0, closes)

        composeRule.pressBack()
        assertEquals(1, closes)
        assertTrue(engine.released)
    }

    // TalkBack for TV takes a remote's arrows, so the chrome's keys never bring it back.
    @Test
    fun theChromeRestsHiddenOnlyWithoutAScreenReader() {
        var screenReader by mutableStateOf(false)
        lateinit var chrome: ChromeAutoHide
        composeRule.setIglooContent {
            chrome = rememberChromeAutoHide(canHide = true, mustShow = false, screenReader = screenReader)
        }
        composeRule.letChromeHide()
        composeRule.runOnIdle { assertFalse(chrome.visible) }

        screenReader = true
        composeRule.waitForIdle()
        composeRule.letChromeHide()

        composeRule.runOnIdle {
            assertFalse("Back has nothing to hide", chrome.hide())
            assertTrue(chrome.visible)
        }
    }

    @Test
    fun trackButtonsAppearOnlyOnceTheEngineReportsChoices() {
        setContent()
        startPlaying()

        composeRule.onNodeWithTag("movie_audio").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_subtitles").assertDoesNotExist()

        emitTracks()

        composeRule.onNodeWithTag("movie_audio").assertExists()
        composeRule.onNodeWithTag("movie_subtitles").assertExists()
    }

    @Test
    fun audioMenuSelectionSwitchesTheTrackAndBackRestoresFocus() {
        setContent()
        startPlaying()
        emitTracks()

        openPlayerMenu("movie_audio")

        composeRule.onNodeWithTag("movie_track_1:0").assertIsFocused()
        composeRule.onNodeWithTag("movie_track_1:0")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("movie_track_2:0")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertTrue("audio:2:0" in engine.playbackCommands)
        composeRule.onNodeWithTag("movie_track_menu").assertExists()

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_track_menu").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_audio").assertIsFocused()
    }

    // §9.3: a covered control left in the tree keeps TalkBack's cursor on the opening button;
    // the menu's entry row is composed focused, so Compose sends no TYPE_VIEW_FOCUSED.
    @Test
    fun theControlsBehindAMenuLeaveTheSemanticsTree() {
        setContent()
        startPlaying()
        emitTracks()

        openPlayerMenu("movie_subtitles")

        composeRule.onNodeWithTag("movie_chrome").assertExists()
        composeRule.onNodeWithTag("movie_subtitles").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_play_pause").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_track_none").assertIsFocused()

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_track_menu").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_subtitles").assertIsFocused()
        composeRule.onNodeWithTag("movie_play_pause").assertExists()
    }

    @Test
    fun subtitleNoneRowTurnsSubtitlesOff() {
        setContent()
        startPlaying()
        emitTracks()

        openPlayerMenu("movie_subtitles")

        val none = composeRule.onNodeWithTag("movie_track_none")
        none.assertIsFocused()
        none.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertTrue("subtitle:null" in engine.playbackCommands)
    }

    @Test
    fun anImageBasedSubtitleRowUnderHlsIsSelectedAndActivatable() {
        setContent(
            testVideoPlayRequest(
                mode = PlaybackMode.Remux,
                subtitleTypeIndex = 1,
                subtitleTracks = mixedSubtitleTracks(),
            ),
        )
        startPlaying()
        emitHlsSubtitleRows()

        openPlayerMenu("movie_subtitles")

        val streamed = composeRule.onNodeWithTag("movie_track_sub:1")
        streamed.assertIsFocused()
        streamed.assertIsSelected()
        streamed.assertIsEnabled()
        composeRule.onNodeWithTag("movie_track_none").assertIsNotSelected()
        streamed.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertTrue("subtitle:sub:1" in engine.playbackCommands)
    }

    @Test
    fun selectingAnotherTrackUnderHlsReplacesTheBitmapChoice() {
        setContent(
            testVideoPlayRequest(
                mode = PlaybackMode.Remux,
                subtitleTypeIndex = 1,
                subtitleTracks = mixedSubtitleTracks(),
            ),
        )
        startPlaying()
        emitHlsSubtitleRows()

        openPlayerMenu("movie_subtitles")
        composeRule.onNodeWithTag("movie_track_sub:1")
            .performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("movie_track_sub:0")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertTrue("subtitle:sub:0" in engine.playbackCommands)
        assertEquals(0, requireNotNull(currentRequest).subtitleTypeIndex)
    }

    @Test
    fun qualityButtonAppearsOnlyOnceTheEngineReportsModes() {
        setContent()
        startPlaying()

        composeRule.onNodeWithTag("movie_quality").assertDoesNotExist()

        emitQualityOptions()

        composeRule.onNodeWithTag("movie_quality").assertExists()
    }

    @Test
    fun qualityMenuShowsAllSevenModesInNormativeOrder() {
        setContent()
        startPlaying()
        emitQualityOptions()

        openPlayerMenu("movie_quality")

        PlaybackMode.entries.forEach { mode ->
            composeRule.onNodeWithTag("movie_track_${mode.name}").assertExists()
        }
    }

    @Test
    fun qualityMenuSwitchesModeWithoutDismissingAndTheMarkFollowsTheEngine() {
        setContent()
        startPlaying()
        emitQualityOptions()

        openPlayerMenu("movie_quality")

        composeRule.onNodeWithTag("movie_track_Direct").assertIsFocused()
        composeRule.onNodeWithTag("movie_track_Direct")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("movie_track_Remux")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertTrue("quality:Remux" in engine.playbackCommands)
        composeRule.onNodeWithTag("movie_track_menu").assertExists()
        assertEquals(emptyList<PlaybackMode>(), requestedModes)
        assertEquals(PlaybackMode.Direct, requireNotNull(currentRequest).mode)

        emitQualityOptions(selectedId = "Remux")
        composeRule.onNodeWithTag("movie_track_Remux").assertIsSelected()
        composeRule.onNodeWithTag("movie_track_Direct").assertIsNotSelected()
        assertEquals(listOf(PlaybackMode.Remux), requestedModes)
        assertEquals(PlaybackMode.Remux, requireNotNull(currentRequest).mode)

        // The collector must compare with the latest host request, not the Direct request it
        // captured when this engine was created. Otherwise the return to Direct is discarded.
        composeRule.onNodeWithTag("movie_track_Remux")
            .performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("movie_track_Direct")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        emitQualityOptions(selectedId = "Direct", requestedMode = PlaybackMode.Direct)
        assertEquals(listOf(PlaybackMode.Remux, PlaybackMode.Direct), requestedModes)
        assertEquals(PlaybackMode.Direct, requireNotNull(currentRequest).mode)

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_track_menu").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_quality").assertIsFocused()

        lifecycleOwner.moveTo(composeRule, Lifecycle.State.CREATED)
        engine = FakeVideoPlayerEngine()
        lifecycleOwner.moveTo(composeRule, Lifecycle.State.RESUMED)
        assertEquals(PlaybackMode.Direct, engineRequests.last().mode)
    }

    @Test
    fun bufferingShowsTheEngineStatusNarrationUntilReadyClearsIt() {
        setContent()
        startPlaying()

        engine.emit(VideoPlayerEvent.Buffering)
        engine.emit(VideoPlayerEvent.StatusMessage("Waiting for the server to free up…"))
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Waiting for the server to free up…").assertExists()
        composeRule.onNodeWithContentDescription("Waiting for the server to free up…")
            .assert(isPoliteLiveRegion())

        engine.emit(VideoPlayerEvent.StatusMessage("Reconnecting to the stream…"))
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Reconnecting to the stream…")
            .assert(isPoliteLiveRegion())

        startPlaying()
        engine.emit(VideoPlayerEvent.Buffering)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Buffering…").assertExists()
        composeRule.onNodeWithContentDescription("Buffering")
            .assert(isPoliteLiveRegion())
    }

    @Test
    fun aSingleChapterShowsNoChaptersButton() {
        setContent(testVideoPlayRequest(chapters = chapterFixture().take(1)))
        startPlaying()

        composeRule.onNodeWithTag("movie_chapters").assertDoesNotExist()
    }

    @Test
    fun chaptersButtonIsRequestDrivenAndPresentBeforeTheEngineReportsTracks() {
        setContent(testVideoPlayRequest(chapters = chapterFixture()))
        startPlaying()

        composeRule.onNodeWithTag("movie_chapters").assertExists()
        composeRule.onNodeWithTag("movie_audio").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_subtitles").assertDoesNotExist()
    }

    @Test
    fun chapterMenuOpensOnTheCurrentChapterWithSpokenLabelsAndFallbackNames() {
        setContent(testVideoPlayRequest(chapters = chapterFixture()))
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 700.0, durationSec = 7200.0))
        composeRule.waitForIdle()

        openPlayerMenu("movie_chapters")

        val current = composeRule.onNodeWithTag("movie_chapter_1")
        current.assertIsFocused()
        current.assertIsSelected()
        current.assertContentDescriptionEquals("Chapter 2 of 3, starts at 10 minutes")
        composeRule.onNodeWithTag("movie_chapter_2")
            .assertContentDescriptionEquals("Chapter 3 of 3, The Heist, starts at 30 minutes")
    }

    @Test
    fun chapterSelectionSeeksDismissesAndRestoresFocusToTheChaptersButton() {
        setContent(testVideoPlayRequest(chapters = chapterFixture()))
        startPlaying()

        openPlayerMenu("movie_chapters")
        composeRule.onNodeWithTag("movie_chapter_0").assertIsFocused()
        composeRule.onNodeWithTag("movie_chapter_0")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("movie_chapter_1")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertTrue("seek:600.0" in engine.playbackCommands)
        composeRule.onNodeWithTag("movie_chapter_menu").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_chapters").assertIsFocused()
    }

    private fun longChapterFixture() = List(24) { index ->
        PlaybackChapter(title = "Chapter title ${index + 1}", startTimeSec = index * 300.0)
    }

    private fun tick(currentSec: Double) {
        engine.emit(VideoPlayerEvent.Time(currentSec = currentSec, durationSec = 7200.0))
        composeRule.waitForIdle()
    }

    // Unlike the track menus this one recomposes on every position tick; on the Shield that
    // lost the focused row and the clicks.
    @Test
    fun theChapterMenuKeepsFocusAndTakesClicksWhileThePlayheadMoves() {
        setContent(testVideoPlayRequest(chapters = longChapterFixture()))
        startPlaying()
        tick(3_100.0)

        openPlayerMenu("movie_chapters")
        var position = 3_100.0
        repeat(6) {
            position += 0.5
            tick(position)
        }
        composeRule.onNodeWithTag("movie_chapter_10").assertIsFocused()

        for (index in 10 until 23) {
            composeRule.onNodeWithTag("movie_chapter_$index").performKeyInput { pressKey(Key.DirectionDown) }
            position += 0.5
            tick(position)
            composeRule.onNodeWithTag("movie_chapter_${index + 1}").assertIsFocused()
        }
        composeRule.onNodeWithTag("movie_chapter_23").performKeyInput { pressKey(Key.DirectionDown) }
        tick(position + 0.5)
        composeRule.onNodeWithTag("movie_chapter_done").assertIsFocused()

        composeRule.onNodeWithTag("movie_chapter_done").performKeyInput { pressKey(Key.DirectionUp) }
        tick(position + 1.0)
        composeRule.onNodeWithTag("movie_chapter_23").assertIsFocused()
        composeRule.onNodeWithTag("movie_chapter_menu").assertExists()
        assertEquals(0, closes)

        composeRule.onNodeWithTag("movie_chapter_20").performClick()
        composeRule.waitForIdle()
        assertTrue("seek:6000.0" in engine.playbackCommands)
        composeRule.onNodeWithTag("movie_chapter_menu").assertDoesNotExist()
    }

    // A touch enters touch mode, so the menu opens with nothing focused and the remote's first
    // key searched the whole screen, landing on the player's Back button under the scrim.
    @Test
    fun theRemoteStaysInsideAMenuThatATouchOpened() {
        setContent(testVideoPlayRequest(chapters = chapterFixture()))
        startPlaying()

        tapThroughTheWindow("movie_chapters")
        composeRule.onNodeWithTag("movie_chapter_menu").assertExists()

        // Real key events through the window, which leave touch mode as a remote's do.
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNode(isFocused() and hasAnyAncestor(hasTestTag("movie_chapter_menu"))).assertExists()
        composeRule.onNodeWithTag("movie_chapter_0").assertIsFocused()

        instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(0, closes)
        assertTrue("seek:0.0" in engine.playbackCommands)
    }

    /** Injected through the window so the app enters touch mode; compose's own input doesn't. */
    private fun tapThroughTheWindow(tag: String) {
        val center = composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow.center
        val origin = IntArray(2)
        composeRule.runOnUiThread { checkNotNull(hostActivity).window.decorView.getLocationOnScreen(origin) }
        val x = origin[0] + center.x
        val y = origin[1] + center.y
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val downAt = SystemClock.uptimeMillis()
        for ((action, at) in listOf(MotionEvent.ACTION_DOWN to downAt, MotionEvent.ACTION_UP to downAt + 50)) {
            val event = MotionEvent.obtain(downAt, at, action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.sendPointerSync(event)
            event.recycle()
        }
        composeRule.waitForIdle()
    }

    @Test
    fun backDismissesTheChapterMenuWithoutSeeking() {
        setContent(testVideoPlayRequest(chapters = chapterFixture()))
        startPlaying()

        openPlayerMenu("movie_chapters")
        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_chapter_menu").assertDoesNotExist()
        assertTrue(engine.playbackCommands.none { it.startsWith("seek:") })
        composeRule.onNodeWithTag("movie_chapters").assertIsFocused()
    }

    @Test
    fun aPlaybackErrorDismissesAnOpenMenuSoRetryIsNotHiddenUnderneathIt() {
        setContent(testVideoPlayRequest(chapters = chapterFixture()))
        startPlaying()
        openPlayerMenu("movie_chapters")

        engine.emit(VideoPlayerEvent.Error("The movie stream stopped unexpectedly."))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("movie_chapter_menu").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Retry playing movie").assertIsFocused()
    }

    @Test
    fun mediaTransportKeysAreInertWhileTheChapterMenuIsOpen() {
        setContent(testVideoPlayRequest(chapters = chapterFixture()))
        startPlaying()
        openPlayerMenu("movie_chapters")
        val commandsBefore = engine.playbackCommands.toList()

        composeRule.onNodeWithTag("movie_chapter_0").performKeyInput {
            pressKey(Key.MediaPause)
            pressKey(Key.MediaPlayPause)
            pressKey(Key.MediaRewind)
        }
        composeRule.waitForIdle()

        assertEquals(commandsBefore, engine.playbackCommands)
        composeRule.onNodeWithTag("movie_chapter_menu").assertExists()
    }

    @Test
    fun endedClosesThePlayerAndTheExitSaveRecordsTheEnd() {
        setContent()
        startPlaying()
        // Playback below the position floor accrues real time without causing a cadence write;
        // Ended must turn the final snapshot into the known full duration.
        playThrough(fromSec = 0, toSec = 16)

        engine.emit(VideoPlayerEvent.Ended)
        composeRule.waitForIdle()

        assertEquals(1, closes)
        assertTrue(engine.released)
        awaitSaveCount(1)
        val save = savedRequests.single()
        assertEquals(7200.0, save.progressSec, 0.001)
        assertEquals(7200.0, save.durationSec, 0.001)
    }

    @Test
    fun backClosesAndTheExitSaveRecordsTheLastPosition() {
        setContent()
        startPlaying()
        playThrough(fromSec = 584, toSec = 600)
        engine.emit(VideoPlayerEvent.IsPlayingChanged(false))
        composeRule.waitForIdle()

        // Paused, so chrome may not hide: one Back closes.
        composeRule.pressBack()

        assertEquals(1, closes)
        assertTrue(engine.released)
        // One cadence save becomes eligible just before exit, followed by the explicit final
        // save with a higher sequence. The final snapshot is the assertion that matters here.
        awaitSaveCount(2)
        assertEquals(600.0, savedRequests.last().progressSec, 0.001)
        assertEquals(listOf(1L, 2L), savedRequests.map { it.saveSequence })
    }

    @Test
    fun pauseWritesTheCurrentPositionAtOnce() {
        setContent()
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 600.0, durationSec = 7200.0))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("movie_play_pause")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertEquals(listOf("start:null:true", "pause"), engine.playbackCommands)
        awaitSaveCount(1)
        assertEquals(600.0, savedRequests.single().progressSec, 0.001)
        assertEquals(7200.0, savedRequests.single().durationSec, 0.001)
    }

    @Test
    fun aTripToTheBackgroundWritesOnceAndTheRebuiltEngineWritesNothing() {
        setContent()
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 600.0, durationSec = 7200.0))
        composeRule.waitForIdle()

        lifecycleOwner.moveTo(composeRule, Lifecycle.State.CREATED)
        awaitSaveCount(1)

        engine = FakeVideoPlayerEngine()
        lifecycleOwner.moveTo(composeRule, Lifecycle.State.RESUMED)

        assertEquals(listOf("start:600.0:false"), engine.playbackCommands)
        // ON_PAUSE and ON_STOP both flush the frozen position and collapse into one write; the
        // rebuilt engine's paused start is not a pause of anything and writes nothing.
        assertEquals(1, savedRequests.size)
        assertEquals(600.0, savedRequests.single().progressSec, 0.001)
    }

    @Test
    fun aTickAfterEndedDoesNotLowerTheExitSave() {
        setContent()
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 7000.0, durationSec = 7200.0))
        engine.emit(VideoPlayerEvent.Ended)
        engine.emit(VideoPlayerEvent.Time(currentSec = 7001.0, durationSec = 7200.0))
        composeRule.waitForIdle()

        assertEquals(1, closes)
        awaitSaveCount(1)
        assertEquals(7200.0, savedRequests.single().progressSec, 0.001)
    }

    @Test
    fun errorPinsRetryAndRetryRestartsAtTheLastPosition() {
        setContent()
        val failedEngine = engine
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 600.0, durationSec = 7200.0))
        engine.emit(VideoPlayerEvent.Error("The movie stream stopped unexpectedly."))
        composeRule.waitForIdle()

        composeRule.onNodeWithText("The movie stream stopped unexpectedly.").assertExists()
        val retry = composeRule.onNodeWithContentDescription("Retry playing movie")
        retry.assertIsFocused()

        // The retry press lands on a fresh engine; swap the fake the factory hands out first.
        engine = FakeVideoPlayerEngine()
        retry.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertTrue("the failed engine must be released", failedEngine.released)
        assertEquals(listOf("start:600.0:true"), engine.playbackCommands)
        assertEquals("the file is the same", 0, rereads)
    }

    @Test
    fun aChangedFileIsReadOnceBeforeRetryPlaysItAndKeepsItsOwnTracks() {
        val read = failOnAChangedFile()
        val failed = engine

        engine = FakeVideoPlayerEngine()
        val retry = composeRule.onNodeWithContentDescription("Retry playing movie")
        repeat(2) { retry.performKeyInput { pressKey(Key.DirectionCenter) } }
        composeRule.waitForIdle()
        assertEquals("a second press waits for the first", 1, rereads)
        assertFalse("nothing plays with the old tracks", failed.released)

        read.complete(Unit)
        composeRule.waitForIdle()

        assertTrue(failed.released)
        assertEquals(listOf("start:600.0:true"), engine.playbackCommands)
        assertTheNewFilesTracksPlay()
        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()
    }

    @Test
    fun aChangedFileReadInTheBackgroundPlaysNothingThereAndWaitsPausedOnReturn() {
        val read = failOnAChangedFile()
        composeRule.onNodeWithContentDescription("Retry playing movie")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        val behind = FakeVideoPlayerEngine()
        engine = behind
        composeRule.runOnIdle {
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        read.complete(Unit)
        composeRule.waitForIdle()
        assertTrue("nothing starts behind another app", behind.playbackCommands.isEmpty())

        composeRule.runOnIdle { lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME) }
        composeRule.waitForIdle()
        assertEquals(listOf("start:600.0:false"), behind.playbackCommands)
        assertTheNewFilesTracksPlay()
    }

    @Test
    fun aChangedFileReadAfterTheReturnReplacesThePausedPlayerWithoutStartingIt() {
        val read = failOnAChangedFile()
        composeRule.onNodeWithContentDescription("Retry playing movie")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        val returned = FakeVideoPlayerEngine()
        engine = returned
        composeRule.runOnIdle {
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeRule.waitForIdle()
        assertEquals(listOf("start:600.0:false"), returned.playbackCommands)

        engine = FakeVideoPlayerEngine()
        read.complete(Unit)
        composeRule.waitForIdle()
        assertTrue(returned.released)
        assertEquals(listOf("start:600.0:false"), engine.playbackCommands)
        assertTheNewFilesTracksPlay()
    }

    @Test
    fun aNetworkRecoveryDuringTheReadOfAChangedFileDoesNotPlayTheOldTracks() {
        val read = failOnAChangedFile()
        composeRule.onNodeWithContentDescription("Retry playing movie")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        engine = FakeVideoPlayerEngine()
        composeRule.runOnIdle { networkRecovery = 1 }
        composeRule.waitForIdle()
        assertTrue("the read decides what plays", engine.playbackCommands.isEmpty())

        read.complete(Unit)
        composeRule.waitForIdle()
        assertEquals(listOf("start:600.0:true"), engine.playbackCommands)
        assertTheNewFilesTracksPlay()
    }

    /** Completing the answer gives the request the new file's tracks. */
    private fun failOnAChangedFile(): CompletableDeferred<Unit> {
        fun tracks(vararg labels: String) = labels.map { PlayableAudioTrack(label = it, codec = "aac") }
        setContent(
            testVideoPlayRequest(
                mode = PlaybackMode.Remux,
                audioTypeIndex = 2,
                subtitleTypeIndex = 1,
                audioTracks = tracks("English", "French", "Spanish"),
                subtitleTracks = mixedSubtitleTracks(),
            ),
        )
        val read = CompletableDeferred<Unit>()
        rereadFile = {
            read.await()
            currentRequest = requireNotNull(currentRequest).copy(
                audioTypeIndex = 0,
                subtitleTypeIndex = null,
                audioTracks = tracks("Spanish"),
                subtitleTracks = emptyList(),
            )
            ApiResult.Success(Unit)
        }
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 600.0, durationSec = 7200.0))
        engine.emit(VideoPlayerEvent.Error(PLAYBACK_FILE_CHANGED_MESSAGE))
        composeRule.waitForIdle()
        return read
    }

    private fun assertTheNewFilesTracksPlay() {
        val started = engineRequests.last()
        assertEquals(0 to null, started.audioTypeIndex to started.subtitleTypeIndex)
        val kept = requireNotNull(currentRequest)
        assertEquals("the old file's tracks do not come back", 0 to null, kept.audioTypeIndex to kept.subtitleTypeIndex)
    }

    @Test
    fun aChangedFileThatCannotBeReadSaysSoAndIsReadAgainByTheNextRetry() {
        setContent(testVideoPlayRequest(mode = PlaybackMode.Remux))
        rereadFile = { ApiResult.Failure(AppError.Network) }
        val failed = engine
        startPlaying()
        engine.emit(VideoPlayerEvent.Error(PLAYBACK_FILE_CHANGED_MESSAGE))
        composeRule.waitForIdle()

        val retry = composeRule.onNodeWithContentDescription("Retry playing movie")
        retry.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Couldn't load the new version:", substring = true).assertExists()
        retry.assertIsFocused()
        assertFalse(failed.released)

        rereadFile = { ApiResult.Success(Unit) }
        engine = FakeVideoPlayerEngine()
        retry.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        assertEquals(2, rereads)
        assertTrue(failed.released)
        assertEquals(1, engine.playbackCommands.size)
    }

    @Test
    fun aFailedReadOfAChangedFileLeavesNothingToPlayByItself() {
        setContent(testVideoPlayRequest(mode = PlaybackMode.Remux))
        startPlaying()
        engine.emit(VideoPlayerEvent.Error(PLAYBACK_FILE_CHANGED_MESSAGE))
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Retry playing movie")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        engine = FakeVideoPlayerEngine()
        composeRule.runOnIdle { networkRecovery = 1 }
        composeRule.waitForIdle()
        val start = engine.playbackCommands.single()
        assertTrue(start, start.endsWith(":false"))
    }

    @Test
    fun unauthorizedErrorOffersCloseInsteadOfRetry() {
        setContent()
        engine.emit(
            VideoPlayerEvent.Error("Your session is no longer valid.", unauthorized = true),
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Retry playing movie").assertDoesNotExist()
        val close = composeRule.onNodeWithContentDescription("Close player")
        close.assertIsFocused()
        close.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertEquals(1, closes)
        assertTrue(engine.released)
    }

    @Test
    fun backgroundReleasesOldEngineAndReconstructsPausedAtLastPosition() {
        setContent()
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 600.0, durationSec = 7200.0))
        composeRule.waitForIdle()
        val oldEngine = engine
        assertEquals(1, oldEngine.surfaceCreateCount)
        val transportBeforeStandby = oldEngine.playbackCommands

        lifecycleOwner.moveTo(composeRule, Lifecycle.State.CREATED)
        assertTrue(oldEngine.released)
        oldEngine.play()
        assertEquals(transportBeforeStandby, oldEngine.playbackCommands)

        engine = FakeVideoPlayerEngine()
        lifecycleOwner.moveTo(composeRule, Lifecycle.State.RESUMED)

        assertEquals(
            listOf("hostResumed", "hostPaused"),
            oldEngine.commands.filter { it == "hostPaused" || it == "hostResumed" },
        )
        assertEquals(listOf("hostResumed"), engine.commands.filter { it == "hostResumed" })
        assertEquals(listOf("start:600.0:false"), engine.playbackCommands)
        // AndroidView reuses its hosted View at a stable call site. Keying the complete subtree
        // to engine identity is what makes the replacement attach fresh video/subtitle views.
        assertEquals(1, oldEngine.surfaceCreateCount)
        assertEquals(1, engine.surfaceCreateCount)
        val playPause = composeRule.onNodeWithTag("movie_play_pause")
        playPause.assertContentDescriptionEquals("Play")
        playPause.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        assertEquals(listOf("start:600.0:false", "play"), engine.playbackCommands)
    }

    @Test
    fun backgroundDuringPendingQualityReconstructsThatRequestPaused() {
        setContent()
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 600.0, durationSec = 7200.0))
        emitQualityOptions()
        emitQualityOptions(selectedId = "Direct", requestedMode = PlaybackMode.Remux)
        assertEquals(PlaybackMode.Remux, requireNotNull(currentRequest).mode)
        val oldEngine = engine

        lifecycleOwner.moveTo(composeRule, Lifecycle.State.CREATED)
        assertTrue(oldEngine.released)

        engine = FakeVideoPlayerEngine()
        lifecycleOwner.moveTo(composeRule, Lifecycle.State.RESUMED)

        assertEquals(PlaybackMode.Remux, engineRequests.last().mode)
        assertEquals(listOf("start:600.0:false"), engine.playbackCommands)
    }

    @Test
    fun terminalQualityFailureRestoresTheCommittedRequestBeforeRetry() {
        setContent()
        startPlaying()
        emitQualityOptions()
        engine.emit(qualityOptionsEvent("Direct", PlaybackMode.Remux))
        engine.emit(qualityOptionsEvent("Direct", PlaybackMode.Direct))
        engine.emit(VideoPlayerEvent.Error("The server refused the stream."))
        composeRule.waitForIdle()
        assertEquals(listOf(PlaybackMode.Remux, PlaybackMode.Direct), requestedModes)
        assertEquals(PlaybackMode.Direct, requireNotNull(currentRequest).mode)

        val failedEngine = engine
        engine = FakeVideoPlayerEngine()
        composeRule.onNodeWithContentDescription("Retry playing movie")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertTrue(failedEngine.released)
        assertEquals(PlaybackMode.Direct, engineRequests.last().mode)
    }

    @Test
    fun requestedQualitySurvivesRetryAndSavedStateRecreation() {
        setRestorableContent()
        startPlaying()
        emitQualityOptions()
        openPlayerMenu("movie_quality")
        composeRule.onNodeWithTag("movie_track_Direct")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("movie_track_Remux")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        emitQualityOptions(selectedId = "Remux")

        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()

        assertEquals(PlaybackMode.Remux, engineRequests.last().mode)

        val recreated = engine
        recreated.emit(VideoPlayerEvent.Error("The movie stream stopped unexpectedly."))
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Retry playing movie")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertTrue(recreated.released)
        assertEquals(PlaybackMode.Remux, engineRequests.last().mode)
    }

    @Test
    fun audioSubtitleAndSubtitlesOffSurviveSavedStateRecreation() {
        setRestorableContent()
        startPlaying()
        emitTracks()

        openPlayerMenu("movie_audio")
        composeRule.onNodeWithTag("movie_track_1:0")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("movie_track_2:0")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.pressBack()

        openPlayerMenu("movie_subtitles")
        composeRule.onNodeWithTag("movie_track_none")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("movie_track_3:0")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.pressBack()

        assertEquals(1, requireNotNull(currentRequest).audioTypeIndex)
        assertEquals(0, requireNotNull(currentRequest).subtitleTypeIndex)
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()
        assertEquals(1, engineRequests.last().audioTypeIndex)
        assertEquals(0, engineRequests.last().subtitleTypeIndex)

        startPlaying()
        emitTracks()
        openPlayerMenu("movie_subtitles")
        composeRule.onNodeWithTag("movie_track_3:0")
            .performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("movie_track_none")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.pressBack()

        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()
        assertEquals(1, engineRequests.last().audioTypeIndex)
        assertEquals(null, engineRequests.last().subtitleTypeIndex)
    }

    @Test
    fun aBitmapSubtitleChoiceSurvivesSavedStateRecreationUnderHls() {
        setRestorableContent(
            testVideoPlayRequest(
                mode = PlaybackMode.Remux,
                subtitleTypeIndex = 1,
                subtitleTracks = mixedSubtitleTracks(),
            ),
        )
        startPlaying()
        emitHlsSubtitleRows()

        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()

        assertEquals(1, engineRequests.last().subtitleTypeIndex)
        assertEquals(1, requireNotNull(currentRequest).subtitleTypeIndex)
    }

    @Test
    fun backgroundWithAnOpenMenuPersistsTracksDismissesItAndFocusesPlayPause() {
        setContent()
        startPlaying()
        emitTracks()

        openPlayerMenu("movie_audio")
        composeRule.onNodeWithTag("movie_track_1:0")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("movie_track_2:0")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        val oldEngine = engine

        lifecycleOwner.moveTo(composeRule, Lifecycle.State.CREATED)
        assertTrue(oldEngine.released)

        engine = FakeVideoPlayerEngine()
        lifecycleOwner.moveTo(composeRule, Lifecycle.State.RESUMED)

        assertEquals(1, engineRequests.last().audioTypeIndex)
        composeRule.onNodeWithTag("movie_track_menu").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()
    }

    @Test
    fun aRefusedQualityLeavesPlaybackAndTheSavedRequestAlone() {
        setContent(testVideoPlayRequest(mode = PlaybackMode.Remux))
        startPlaying()
        emitQualityOptions(selectedId = "Remux")
        openPlayerMenu("movie_quality")

        composeRule.onNodeWithTag("movie_track_Remux")
            .performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("movie_track_Direct")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        engine.emit(VideoPlayerEvent.ModeRefused(REFUSAL))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("movie_track_refusal").assertExists()
        composeRule.onNodeWithText(REFUSAL).assertExists()
        composeRule.onNodeWithTag("movie_track_menu").assertExists()
        composeRule.onNodeWithTag("movie_track_Direct").assertIsFocused()
        composeRule.onNodeWithTag("movie_track_Remux").assertIsSelected()
        assertEquals(emptyList<PlaybackMode>(), requestedModes)
        assertEquals(PlaybackMode.Remux, requireNotNull(currentRequest).mode)

        composeRule.pressBack()
        openPlayerMenu("movie_quality")

        composeRule.onNodeWithTag("movie_track_refusal").assertDoesNotExist()
    }

    @Test
    fun anAcceptedSwitchClearsAStandingRefusal() {
        setContent()
        startPlaying()
        emitQualityOptions()
        openPlayerMenu("movie_quality")
        engine.emit(VideoPlayerEvent.ModeRefused(REFUSAL))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("movie_track_refusal").assertExists()

        emitQualityOptions(selectedId = "Remux")

        composeRule.onNodeWithTag("movie_track_refusal").assertDoesNotExist()
    }

    @Test
    fun anEffectiveProfileNeverRewritesTheRequestedMode() {
        setContent()
        startPlaying()

        // The remux safety gate answered a Remux request with a transcode profile: the mark
        // reports what ran, the saved request keeps what the user asked for.
        emitQualityOptions(selectedId = "P1080Mbps8", requestedMode = PlaybackMode.Remux)

        assertEquals(listOf(PlaybackMode.Remux), requestedModes)
        assertEquals(PlaybackMode.Remux, requireNotNull(currentRequest).mode)
        openPlayerMenu("movie_quality")
        composeRule.onNodeWithTag("movie_track_P1080Mbps8").assertIsSelected()
    }

    @Test
    fun repeatedBackgroundTripsDoNotRewindTheMovie() {
        setContent(testVideoPlayRequest(resumeAtSec = 600.0))
        composeRule.onNodeWithTag("movie_resume").performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        // The resume point came from the backend, so a mode may rewind before it.
        assertEquals(listOf("start:600.0:true"), engine.playbackCommands)
        assertEquals(listOf(true), engine.startRewinds)

        repeat(2) {
            engine.emit(VideoPlayerEvent.Time(currentSec = 900.0, durationSec = 7200.0))
            composeRule.waitForIdle()
            lifecycleOwner.moveTo(composeRule, Lifecycle.State.CREATED)
            engine = FakeVideoPlayerEngine()
            lifecycleOwner.moveTo(composeRule, Lifecycle.State.RESUMED)

            // This visit's own playhead is not a resume point; rewinding before it again would
            // walk the movie backwards one buffer per Home press.
            assertEquals(listOf("start:900.0:false"), engine.playbackCommands)
            assertEquals(listOf(false), engine.startRewinds)
        }
    }

    @Test
    fun hostDrivenUnmountReleasesTheEngineImmediately() {
        setContent()
        val mountedEngine = engine

        composeRule.runOnUiThread { open = false }
        composeRule.waitForIdle()

        assertTrue(mountedEngine.released)
        assertEquals(1, mountedEngine.releaseCount)
    }

    @Test
    fun progressFailureIsPoliteReachableNonBlockingAndRetryRestoresTransportFocus() {
        setContent()
        startPlaying()
        failProgressSaves = true
        var position = 30.0
        while (position <= 46.0) {
            engine.emit(VideoPlayerEvent.Time(position, 7200.0))
            position += 0.5
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("movie_progress_error").assertExists()
        val transport = composeRule.onNodeWithTag("movie_play_pause")
        transport.assertIsFocused()
        transport.performKeyInput { pressKey(Key.DirectionUp) }
        val retry = composeRule.onNodeWithTag("movie_progress_retry")
        retry.assertIsFocused()

        failProgressSaves = false
        retry.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("movie_progress_error").assertDoesNotExist()
        transport.assertIsFocused()
        assertTrue(engine.playbackCommands.none { it == "pause" })
    }

    // Transport keys must be swallowed, not just unhandled, while a modal or the error surface
    // is up: an unhandled media key falls back to the active MediaSession and would drive
    // playback underneath the dialog.

    @Test
    fun mediaTransportKeysAreInertDuringTheResumePrompt() {
        setContent(testVideoPlayRequest(resumeAtSec = 900.0))

        composeRule.onNodeWithTag("movie_resume").performKeyInput {
            pressKey(Key.MediaPlay)
            pressKey(Key.MediaPause)
            pressKey(Key.MediaPlayPause)
            pressKey(Key.MediaFastForward)
        }
        composeRule.waitForIdle()

        assertEquals(emptyList<String>(), engine.playbackCommands)
        composeRule.onNodeWithTag("movie_resume_prompt").assertExists()
    }

    @Test
    fun mediaTransportKeysAreInertWhileATrackMenuIsOpen() {
        setContent()
        startPlaying()
        emitTracks()
        openPlayerMenu("movie_audio")
        val commandsBefore = engine.playbackCommands.toList()

        composeRule.onNodeWithTag("movie_track_1:0").performKeyInput {
            pressKey(Key.MediaPause)
            pressKey(Key.MediaPlayPause)
            pressKey(Key.MediaRewind)
        }
        composeRule.waitForIdle()

        assertEquals(commandsBefore, engine.playbackCommands)
        composeRule.onNodeWithTag("movie_track_menu").assertExists()
    }

    @Test
    fun mediaTransportKeysAreInertOnTheErrorSurface() {
        setContent()
        startPlaying()
        engine.emit(VideoPlayerEvent.Error("The movie stream stopped unexpectedly."))
        composeRule.waitForIdle()
        val commandsBefore = engine.playbackCommands.toList()

        composeRule.onNodeWithContentDescription("Retry playing movie").performKeyInput {
            pressKey(Key.MediaPlay)
            pressKey(Key.MediaPlayPause)
            pressKey(Key.MediaFastForward)
        }
        composeRule.waitForIdle()

        assertEquals(commandsBefore, engine.playbackCommands)
        composeRule.onNodeWithText("The movie stream stopped unexpectedly.").assertExists()
    }

    private companion object {
        const val REFUSAL = "This TV can't play this movie's Dolby TrueHD audio track (English) — " +
            "it has no decoder for it and no compatible sound system is connected."
    }

    private fun upNextCard() = composeRule.onNodeWithTag("movie_up_next")

    /** The card is one cleared node; its status line is read from the unmerged tree. */
    private fun upNextStatus() = composeRule.onNodeWithTag("movie_up_next_status", useUnmergedTree = true)

    private fun playEpisodeTo(toSec: Int, resumable: Boolean = false) {
        setContent(episodeRequest(resumable = resumable))
        startPlaying()
        playThrough(fromSec = toSec - 1, toSec = toSec)
    }

    @Test
    fun upNextCardAppearsFifteenSecondsBeforeTheEndTakesFocusAndCounts() {
        playEpisodeTo(7180)
        composeRule.onAllNodesWithTag("movie_up_next").assertCountEquals(0)
        assertTrue(prepared.isEmpty())

        playThrough(fromSec = 7181, toSec = 7185)

        upNextCard().assertIsFocused()
        upNextCard().assert(clickActionLabelled("Play now"))
        upNextStatus().assert(hasText("Playing in 15s"))
        val announcement = "Up next: season 1, episode 4, The You You Are. Playing in 15 seconds"
        upNextCard().assertContentDescriptionEquals(announcement)
        upNextCard().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        assertEquals(listOf(upNextEpisode), prepared)

        playThrough(fromSec = 7186, toSec = 7188)

        upNextStatus().assert(hasText("Playing in 12s"))
        upNextCard().assertContentDescriptionEquals(announcement)
        assertEquals(1, prepared.size)
    }

    @Test
    fun upNextSaysResumingWhenTheNextEpisodeHasASavedPosition() {
        playEpisodeTo(7185, resumable = true)

        upNextStatus().assert(hasText("Resuming in 15s"))
        upNextCard().assert(clickActionLabelled("Resume now"))
        upNextCard().assertContentDescriptionEquals(
            "Up next: season 1, episode 4, The You You Are. Resuming in 15 seconds",
        )
    }

    @Test
    fun playNowHandsOffAtOnceAndTheExitSaveRecordsTheEnd() {
        playEpisodeTo(7185)

        upNextCard().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertEquals(listOf(nextRequest), advanced)
        assertEquals(0, closes)
        assertTrue(engine.released)
        awaitSaveCount(1)
        assertEquals(7200.0, savedRequests.single().progressSec, 0.001)
        assertEquals(7200.0, savedRequests.single().durationSec, 0.001)
    }

    @Test
    fun endedWithANextEpisodeAdvancesEvenWhenTheCardNeverShowed() {
        val pending = CompletableDeferred<ApiResult<VideoPlayRequest>>()
        setContent(episodeRequest(durationSec = null))
        prepareUpNext = { pending.await() }
        engine.emit(VideoPlayerEvent.Ready(0.0))
        engine.emit(VideoPlayerEvent.IsPlayingChanged(true))
        playThrough(fromSec = 0, toSec = 16, durationSec = 0.0)
        composeRule.onAllNodesWithTag("movie_up_next").assertCountEquals(0)

        engine.emit(VideoPlayerEvent.Ended)
        composeRule.waitForIdle()

        upNextCard().assertIsFocused()
        upNextStatus().assert(hasText("Loading next episode…"))
        upNextCard().assertContentDescriptionEquals(
            "Up next: season 1, episode 4, The You You Are. Loading next episode…",
        )
        assertEquals(0, closes)
        assertTrue(advanced.isEmpty())

        composeRule.runOnIdle { pending.complete(ApiResult.Success(nextRequest)) }
        composeRule.waitForIdle()

        assertEquals(listOf(nextRequest), advanced)
        assertEquals(0, closes)
    }

    @Test
    fun endedHoldsForAPreparationInFlightAndHandsOffOnce() {
        val pending = CompletableDeferred<ApiResult<VideoPlayRequest>>()
        setContent(episodeRequest())
        prepareUpNext = { pending.await() }
        startPlaying()
        playThrough(fromSec = 7184, toSec = 7185)
        upNextCard().assertIsFocused()

        engine.emit(VideoPlayerEvent.Ended)
        composeRule.waitForIdle()
        upNextCard().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        assertTrue(advanced.isEmpty())

        composeRule.runOnIdle { pending.complete(ApiResult.Success(nextRequest)) }
        composeRule.waitForIdle()

        assertEquals(1, advanced.size)
        assertEquals(0, closes)
    }

    @Test
    fun backDismissesTheCardAndTheEpisodePlaysOutToAClose() {
        playEpisodeTo(7185)

        composeRule.pressBack()

        composeRule.onAllNodesWithTag("movie_up_next").assertCountEquals(0)
        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()
        assertEquals(0, closes)

        playThrough(fromSec = 7186, toSec = 7199)
        engine.emit(VideoPlayerEvent.Ended)
        composeRule.waitForIdle()

        assertEquals(1, closes)
        assertTrue(advanced.isEmpty())
    }

    @Test
    fun seekingBackPastTheLeadRetractsTheCardAndClearsTheDismissal() {
        playEpisodeTo(7186)
        composeRule.pressBack()
        composeRule.onAllNodesWithTag("movie_up_next").assertCountEquals(0)

        // Rewind 10s from 7186 lands at 7176: outside the lead, so the dismissal lapses.
        composeRule.onNodeWithTag("movie_play_pause").performKeyInput { pressKey(Key.MediaRewind) }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("movie_up_next").assertCountEquals(0)
        assertTrue(engine.playbackCommands.contains("seek:7176.0"))

        playThrough(fromSec = 7185, toSec = 7186)

        upNextCard().assertIsFocused()
    }

    @Test
    fun aFailedPreparationShowsOnTheCardAndEndedClosesAsToday() {
        setContent(episodeRequest())
        prepareUpNext = { ApiResult.Failure(AppError.Network) }
        startPlaying()
        playThrough(fromSec = 7184, toSec = 7185)

        val failure = AppError.Network.toFailureNotice("prepare the next episode")
        upNextStatus().assert(hasText(failure))
        upNextCard().assertContentDescriptionEquals(
            "Up next: season 1, episode 4, The You You Are. ${failure.trimEnd('.')}",
        )

        engine.emit(VideoPlayerEvent.Ended)
        composeRule.waitForIdle()

        assertEquals(1, closes)
        assertTrue(advanced.isEmpty())
    }

    @Test
    fun upAndDownFromTheCardRevealTheChromeAndTheCardKeepsCounting() {
        playEpisodeTo(7185)
        composeRule.letChromeHide()
        upNextCard().assertIsFocused()

        upNextCard().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()
        upNextCard().assertExists()

        composeRule.onNodeWithTag("movie_play_pause").performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.waitForIdle()
        upNextCard().assertIsFocused()

        playThrough(fromSec = 7186, toSec = 7188)
        upNextStatus().assert(hasText("Playing in 12s"))

        upNextCard().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()
    }

    @Test
    fun leftAndRightOnTheFocusedCardNeitherSeekNorMoveFocus() {
        playEpisodeTo(7185)
        composeRule.letChromeHide()
        val commandsBefore = engine.playbackCommands.toList()

        upNextCard().performKeyInput { pressKey(Key.DirectionLeft) }
        upNextCard().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitForIdle()

        upNextCard().assertIsFocused()
        assertEquals(commandsBefore, engine.playbackCommands)
    }

    @Test
    fun mediaKeysStillActWithTheCardFocused() {
        playEpisodeTo(7185)
        composeRule.letChromeHide()

        upNextCard().performKeyInput { pressKey(Key.MediaPause) }
        composeRule.waitForIdle()

        assertEquals("pause", engine.playbackCommands.last())
        upNextCard().assertExists()
    }

    @Test
    fun theCardWaitsForAnOpenMenuAndTakesFocusWhenItCloses() {
        playEpisodeTo(7180)
        emitTracks()
        openPlayerMenu("movie_audio")
        composeRule.onNodeWithTag("movie_track_menu").assertExists()

        playThrough(fromSec = 7181, toSec = 7186)

        upNextCard().assertExists()
        upNextCard().assert(SemanticsMatcher.expectValue(SemanticsProperties.Focused, false))

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_track_menu").assertDoesNotExist()
        upNextCard().assertIsFocused()
    }

    @Test
    fun theCardSitsAboveTheTransportBlockWhileTheChromeIsUp() {
        playEpisodeTo(7185)

        val card = upNextCard().getUnclippedBoundsInRoot()
        val playPause = composeRule.onNodeWithTag("movie_play_pause").getUnclippedBoundsInRoot()
        assertTrue("card bottom ${card.bottom} over play/pause top ${playPause.top}", card.bottom <= playPause.top)
    }

    @Test
    fun aBackgroundTripKeepsTheCardWithAStaticCount() {
        playEpisodeTo(7185)
        upNextStatus().assert(hasText("Playing in 15s"))

        lifecycleOwner.moveTo(composeRule, Lifecycle.State.CREATED)
        assertTrue(engine.released)

        engine = FakeVideoPlayerEngine()
        lifecycleOwner.moveTo(composeRule, Lifecycle.State.RESUMED)
        engine.emit(VideoPlayerEvent.Ready(7200.0))
        composeRule.waitForIdle()

        assertEquals(listOf("start:7185.0:false"), engine.playbackCommands)
        upNextCard().assertIsFocused()
        upNextStatus().assert(hasText("Playing in 15s"))
        assertEquals(1, prepared.size)
    }

    @Test
    fun aMovieEndsWithoutACardOrAHandOff() {
        setContent()
        startPlaying()
        playThrough(fromSec = 7184, toSec = 7199)

        composeRule.onAllNodesWithTag("movie_up_next").assertCountEquals(0)
        engine.emit(VideoPlayerEvent.Ended)
        composeRule.waitForIdle()

        assertEquals(1, closes)
        assertTrue(advanced.isEmpty())
        assertTrue(prepared.isEmpty())
    }

    @Test
    fun aRequestThatSkipsThePromptStartsAtTheSavedPosition() {
        setContent(testVideoPlayRequest(resumeAtSec = 600.0).copy(promptForResume = false))

        composeRule.onAllNodesWithTag("movie_resume_prompt").assertCountEquals(0)
        assertEquals(listOf("start:600.0:true"), engine.playbackCommands)
        assertEquals(listOf(true), engine.startRewinds)
        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()
    }

    @Test
    fun theSystemsControlsDoNothingOnTheErrorSurface() {
        setRoomContent()
        startPlaying()
        engine.emit(VideoPlayerEvent.Error("The movie stream stopped unexpectedly."))
        composeRule.waitForIdle()
        val before = engine.playbackCommands.toList()

        engine.emit(VideoPlayerEvent.SessionTransport(TransportCommand.Play))
        engine.emit(VideoPlayerEvent.SessionTransport(TransportCommand.SeekTo(500.0)))
        engine.emit(VideoPlayerEvent.SessionSeekBy(15.0))
        composeRule.waitForIdle()

        assertEquals(before, engine.playbackCommands)
        assertTrue(roomReports.isEmpty())
    }

    @Test
    fun aPlayerLeavingBufferingCatchesUpWithTheRoom() {
        setRoomContent()
        startPlaying()
        engine.emit(VideoPlayerEvent.Time(currentSec = 100.0, durationSec = 7200.0))
        engine.emit(VideoPlayerEvent.Buffering)
        composeRule.waitForIdle()
        val before = engine.playbackCommands.toList()

        roomClockMs = 30_000
        engine.emit(VideoPlayerEvent.IsPlayingChanged(true))
        composeRule.waitForIdle()

        assertEquals(before + listOf("seek:130.0", "play"), engine.playbackCommands)
        assertTrue("catching up is not this viewer's command", roomReports.isEmpty())
    }
}
