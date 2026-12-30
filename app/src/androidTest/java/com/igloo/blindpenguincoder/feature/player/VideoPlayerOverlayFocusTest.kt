package com.igloo.blindpenguincoder.feature.player

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestIglooApp
import com.igloo.blindpenguincoder.TestLifecycleOwner
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.data.model.PrerollTrailer
import com.igloo.blindpenguincoder.data.model.WatchedData
import com.igloo.blindpenguincoder.feature.home.HomeHeroState
import com.igloo.blindpenguincoder.feature.movies.MovieDetailsUiState
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shows.EpisodeLaunchSite
import com.igloo.blindpenguincoder.feature.shows.ShowDetailsUiState
import com.igloo.blindpenguincoder.focusAndPress
import com.igloo.blindpenguincoder.isPoliteLiveRegion
import com.igloo.blindpenguincoder.moveTo
import com.igloo.blindpenguincoder.playback.media3.FakeVideoPlayerEngine
import com.igloo.blindpenguincoder.playback.model.EpisodeContext
import com.igloo.blindpenguincoder.playback.model.PLAYBACK_FILE_CHANGED_MESSAGE
import com.igloo.blindpenguincoder.playback.model.UpNextEpisode
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import com.igloo.blindpenguincoder.playback.model.VideoPlayerEvent
import com.igloo.blindpenguincoder.playback.model.PlayableAudioTrack
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.youtube.FakeTrailerPlayerEngine
import com.igloo.blindpenguincoder.playback.youtube.TrailerPlayerEvent
import com.igloo.blindpenguincoder.pressBack
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testContinueHero
import com.igloo.blindpenguincoder.testContinueItems
import com.igloo.blindpenguincoder.testHomeState
import com.igloo.blindpenguincoder.testMovieDetails
import com.igloo.blindpenguincoder.testShowDetailsState
import com.igloo.blindpenguincoder.testVideoPlayRequest
import com.igloo.blindpenguincoder.tvTestConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §6.3, §11.8
@RunWith(AndroidJUnit4::class)
class VideoPlayerOverlayFocusTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private val playRequest = testVideoPlayRequest(
        media = PlaybackMediaRef.Movie(1),
        audioTypeIndex = 0,
        audioTracks = listOf(
            PlayableAudioTrack(label = "English · 5.1 surround", codec = "dts", channels = 6),
        ),
    )

    private val episodeRequest = playRequest.copy(
        media = PlaybackMediaRef.Episode(900),
        title = "Severance · S1 E3 · In Perpetuity",
        resumeAtSec = null,
        durationSec = 3300.0,
    )

    private val showEpisodeRequest = episodeRequest.copy(
        episode = EpisodeContext(
            seasonNumber = 1,
            upNext = UpNextEpisode(
                id = 903,
                seasonNumber = 1,
                episodeNumber = 3,
                name = "In Perpetuity",
                stillUrl = null,
                resumable = true,
            ),
        ),
    )
    private val landed = mutableListOf<Triple<Long, Long, EpisodeLaunchSite>>()

    private var detailsState by mutableStateOf(MovieDetailsUiState())
    private var showState by mutableStateOf(ShowDetailsUiState())
    private val engines = mutableListOf<FakeVideoPlayerEngine>()
    private val trailerEngine = FakeTrailerPlayerEngine()
    private val launched = mutableListOf<VideoPlayRequest>()
    private var rereadGate = CompletableDeferred(Unit)
    private lateinit var playRequests: MutableSharedFlow<VideoPlayRequest>
    private lateinit var homePlayRequests: MutableSharedFlow<VideoPlayRequest>
    private lateinit var showPlayRequests: MutableSharedFlow<VideoPlayRequest>
    private var failProgressSaves = false

    /** A null launcher result mimics the gate refusing: the message lands, nothing opens. */
    private fun setShellContent(
        detailsOpen: Boolean = true,
        hero: HomeHeroState = HomeHeroState.Hidden,
        showOpen: Boolean = false,
        lifecycleOwner: LifecycleOwner? = null,
        requestPlayback: () -> VideoPlayRequest? = { playRequest },
    ) {
        detailsState = if (detailsOpen) {
            MovieDetailsUiState(
                openMovieId = 1,
                details = DetailsState.Loaded(testMovieDetails(id = 1)),
            )
        } else {
            MovieDetailsUiState()
        }
        showState = if (showOpen) testShowDetailsState() else ShowDetailsUiState()
        engines.clear()
        launched.clear()
        landed.clear()
        failProgressSaves = false
        playRequests = MutableSharedFlow(extraBufferCapacity = 1)
        homePlayRequests = MutableSharedFlow(extraBufferCapacity = 1)
        showPlayRequests = MutableSharedFlow(extraBufferCapacity = 1)
        composeRule.setIglooContent {
            val progressViewModel = remember {
                VideoPlayerViewModel(
                    saveProgress = { _, _ ->
                        if (failProgressSaves) {
                            ApiResult.Failure(AppError.Network)
                        } else {
                            ApiResult.Success(WatchedData(watched = false))
                        }
                    },
                    onWatchedStateCommitted = {},
                )
            }
            CompositionLocalProvider(
                LocalLifecycleOwner provides (lifecycleOwner ?: LocalLifecycleOwner.current),
            ) {
                TestIglooApp(
                    home = testHomeState(hero = hero, continueWatching = testContinueItems),
                    details = detailsState,
                    showDetails = showState,
                    onRequestPlayback = {
                        requestPlayback()?.let(playRequests::tryEmit)
                    },
                    playRequests = playRequests,
                    homePlayRequests = homePlayRequests,
                    showPlayRequests = showPlayRequests,
                    onPlayShowEpisode = { episodeId ->
                        showPlayRequests.tryEmit(
                            showEpisodeRequest.copy(media = PlaybackMediaRef.Episode(episodeId)),
                        )
                    },
                    prepareUpNext = { next ->
                        ApiResult.Success(
                            episodeRequest.copy(
                                media = PlaybackMediaRef.Episode(next.id),
                                title = "Severance · S1 E${next.episodeNumber} · ${next.name}",
                                resumeAtSec = 300.0,
                                promptForResume = false,
                                episode = EpisodeContext(seasonNumber = next.seasonNumber),
                            ),
                        )
                    },
                    rereadFile = {
                        rereadGate.await()
                        ApiResult.Success(it.copy(audioTypeIndex = 1))
                    },
                    onPlayerLandedOnEpisode = { season, episode, site -> landed += Triple(season, episode, site) },
                    videoPlayerViewModel = progressViewModel,
                    videoPlayerEngineFactory = { _, request ->
                        launched += request
                        FakeVideoPlayerEngine().also { engines += it }
                    },
                    onMovieSelected = {},
                    onTheaterMovieSelected = {},
                    onCloseDetails = {
                        detailsState = detailsState.copy(
                            openMovieId = null,
                            details = DetailsState.Loading,
                        )
                        showState = ShowDetailsUiState()
                    },
                    trailerEngineFactory = { _, _ -> trailerEngine },
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun pressPlay() {
        // §11.4
        val play = composeRule.onNodeWithTag("details_play")
        play.assertIsFocused()
        play.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
    }

    private fun pressEpisodeCard(id: Long) = composeRule.focusAndPress("episode_card_$id")

    private fun assertRetryClearsTheErrorFrom(surface: String, anchorTag: String, toRetry: Key) {
        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        composeRule.onNodeWithTag("${surface}_progress_error").assertExists()
        val anchor = composeRule.onNodeWithTag(anchorTag)
        anchor.assertIsFocused()
        anchor.performKeyInput { pressKey(toRetry) }
        val retry = composeRule.onNodeWithTag("${surface}_progress_retry")
        retry.assertIsFocused()

        failProgressSaves = false
        retry.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("${surface}_progress_error").assertDoesNotExist()
        anchor.assertIsFocused()
    }

    private fun emitDelayedPlayRequest() {
        composeRule.runOnIdle { playRequests.tryEmit(playRequest) }
        composeRule.waitForIdle()
    }

    private fun emitHomePlayRequest() {
        composeRule.runOnIdle { homePlayRequests.tryEmit(episodeRequest) }
        composeRule.waitForIdle()
    }

    private fun openPlaybackSettings() {
        composeRule.onNodeWithTag("details_more").requestFocus()
        composeRule.onNodeWithTag("details_more")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onNodeWithTag("more_menu_item_0")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
    }

    @Test
    fun pressingPlayOpensThePlayerOverlay() {
        setShellContent { playRequest }

        pressPlay()

        composeRule.onNodeWithTag("movie_player").assertExists()
        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()
        assertEquals(1, engines.size)
        assertEquals(listOf("start:null:true"), engines.single().playbackCommands)
    }

    @Test
    fun retryAfterTheFileChangedPlaysTheRequestReadAgain() {
        setShellContent { playRequest }
        pressPlay()
        engines.single().emit(VideoPlayerEvent.Error(PLAYBACK_FILE_CHANGED_MESSAGE))
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Retry playing movie")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertEquals(listOf<Int?>(0, 1), launched.map { it.audioTypeIndex })
    }

    @Test
    fun aPlayerClosedWhileTheChangedFileIsReadStaysClosed() {
        setShellContent { playRequest }
        pressPlay()
        engines.single().emit(VideoPlayerEvent.Error(PLAYBACK_FILE_CHANGED_MESSAGE))
        composeRule.waitForIdle()
        rereadGate = CompletableDeferred()
        composeRule.onNodeWithContentDescription("Retry playing movie")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        composeRule.pressBack()
        rereadGate.complete(Unit)
        composeRule.waitForIdle()

        assertTrue(engines.single().released)
        composeRule.onNodeWithContentDescription("Retry playing movie").assertDoesNotExist()
    }

    @Test
    fun failedProgressSaveFollowsBackToDetailsAndRetryRestoresPlayFocus() {
        setShellContent { playRequest }
        pressPlay()
        failACadenceSave(engines.single(), durationSec = 7200.0)
        composeRule
            .onAllNodesWithText("Couldn't save playback progress:", substring = true)
            .filterToOne(hasAnyAncestor(hasTestTag("movie_progress_error")))
            .assert(isPoliteLiveRegion())

        composeRule.pressBack()

        assertRetryClearsTheErrorFrom("details", anchorTag = "details_play", toRetry = Key.DirectionDown)
    }

    @Test
    fun anEpisodeLaunchedFromHomeHidesTheShellAndBackRestoresTheCard() {
        setShellContent(detailsOpen = false)
        val shell = composeRule.onNodeWithTag("shell_content")
        shell.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.HideFromAccessibility))
        composeRule.onNodeWithTag("continue_episode_card_900").assertIsFocused()

        emitHomePlayRequest()

        composeRule.onNodeWithTag("movie_player")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Episode player"))
        composeRule.onNodeWithTag("details_layer").assertDoesNotExist()
        shell.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()
        assertEquals(listOf("start:null:true"), engines.single().playbackCommands)

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        assertEquals(true, engines.single().released)
        shell.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.HideFromAccessibility))
        composeRule.onNodeWithTag("continue_episode_card_900").assertIsFocused()
    }

    private fun failACadenceSave(engine: FakeVideoPlayerEngine, durationSec: Double) {
        engine.emit(VideoPlayerEvent.IsPlayingChanged(true))
        failProgressSaves = true
        var position = 30.0
        while (position <= 46.0) {
            engine.emit(VideoPlayerEvent.Time(position, durationSec))
            position += 0.5
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("movie_progress_error").assertExists()
    }

    // §11.3.1: the hero was pressed, so the close returns there, not to the rail's remembered card.
    @Test
    fun anEpisodeResumedFromTheHeroReturnsToTheHeroNotToTheRailsLastCard() {
        setShellContent(
            detailsOpen = false,
            hero = HomeHeroState.Loaded(listOf(testContinueHero)),
        )
        val heroNode = composeRule.onNodeWithTag("home_hero")
        // Leave the rail remembering a card that is not the hero's title.
        heroNode.performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("continue_episode_card_900")
            .performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("continue_card_1")
            .assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionUp) }
        heroNode.assertIsFocused()

        heroNode.performKeyInput { pressKey(Key.DirectionCenter) }
        emitHomePlayRequest()
        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        heroNode.assertIsFocused()
    }

    @Test
    fun anEpisodesFailedSaveFollowsBackToHomeWithARetryThatReturnsFocusToTheCard() {
        setShellContent(detailsOpen = false)
        emitHomePlayRequest()
        failACadenceSave(engines.single(), durationSec = 3300.0)

        composeRule.pressBack()

        // No details page under a Home launch, so Home carries the Retry above the rail.
        assertRetryClearsTheErrorFrom(
            "home",
            anchorTag = "continue_episode_card_900",
            toRetry = Key.DirectionUp,
        )
    }

    @Test
    fun aFailedSaveAfterAHeroResumePutsRetryOneDownFromTheHeroAndHandsFocusBackToIt() {
        setShellContent(
            detailsOpen = false,
            hero = HomeHeroState.Loaded(listOf(testContinueHero)),
        )
        composeRule.onNodeWithTag("home_hero").performKeyInput { pressKey(Key.DirectionCenter) }
        emitHomePlayRequest()
        failACadenceSave(engines.single(), durationSec = 3300.0)

        composeRule.pressBack()

        assertRetryClearsTheErrorFrom("home", anchorTag = "home_hero", toRetry = Key.DirectionDown)
    }

    @Test
    fun anEpisodesFailedSaveStaysOffAnUnrelatedMoviesDetailsPage() {
        setShellContent(detailsOpen = false)
        emitHomePlayRequest()
        failACadenceSave(engines.single(), durationSec = 3300.0)
        composeRule.pressBack()
        composeRule.onNodeWithTag("home_progress_error").assertExists()

        composeRule.runOnIdle {
            detailsState = MovieDetailsUiState(
                openMovieId = 1,
                details = DetailsState.Loaded(testMovieDetails(id = 1)),
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("details_progress_error").assertDoesNotExist()
        composeRule.onNodeWithTag("home_progress_error").assertDoesNotExist()
    }

    @Test
    fun theShowPagesPlayOpensThePlayerAndBackRestoresPlay() {
        setShellContent(detailsOpen = false, showOpen = true)
        val layer = composeRule.onNodeWithTag("details_layer")
        layer.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.HideFromAccessibility))

        pressPlay()

        composeRule.onNodeWithTag("movie_player")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Episode player"))
        layer.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()
        assertEquals(PlaybackMediaRef.Episode(902), launched.single().media)
        assertEquals(listOf("start:null:true"), engines.single().playbackCommands)

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        assertEquals(true, engines.single().released)
        layer.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.HideFromAccessibility))
        composeRule.onNodeWithTag("details_play").assertIsFocused()
    }

    @Test
    fun anEpisodeCardOpensThePlayerAndBackRestoresTheCard() {
        setShellContent(detailsOpen = false, showOpen = true)

        pressEpisodeCard(903)

        composeRule.onNodeWithTag("movie_player").assertExists()
        assertEquals(PlaybackMediaRef.Episode(903), launched.single().media)

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        composeRule.onNodeWithTag("episode_card_903").assertIsFocused()
    }

    @Test
    fun aShowPagesFailedSaveFollowsBackToTheShowPageAndRetryRestoresPlayFocus() {
        setShellContent(detailsOpen = false, showOpen = true)
        pressPlay()
        failACadenceSave(engines.single(), durationSec = 3300.0)

        composeRule.pressBack()

        assertRetryClearsTheErrorFrom("details", anchorTag = "details_play", toRetry = Key.DirectionDown)
    }

    // §11.8
    @Test
    fun aShowPagesFailedSaveStaysOffHomeOnceThePageCloses() {
        setShellContent(detailsOpen = false, showOpen = true)
        pressPlay()
        failACadenceSave(engines.single(), durationSec = 3300.0)
        composeRule.pressBack()
        composeRule.onNodeWithTag("details_progress_error").assertExists()

        composeRule.pressBack()

        composeRule.onNodeWithTag("details_layer").assertDoesNotExist()
        composeRule.onNodeWithTag("home_progress_error").assertDoesNotExist()
    }

    @Test
    fun aShowLaunchWithoutAPressOpensNothing() {
        setShellContent(detailsOpen = false, showOpen = true)

        composeRule.runOnIdle { showPlayRequests.tryEmit(episodeRequest) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        composeRule.onNodeWithTag("details_play").assertIsFocused()
    }

    @Test
    fun anEpisodeThatEndsHandsOffInPlaceAndBackReturnsToTheLaunchingControl() {
        setShellContent(detailsOpen = false, showOpen = true)
        pressPlay()
        val first = engines.single()
        first.emit(VideoPlayerEvent.Ready(3300.0))
        first.emit(VideoPlayerEvent.IsPlayingChanged(true))
        composeRule.waitForIdle()

        first.emit(VideoPlayerEvent.Ended)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("movie_player")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Episode player"))
        assertEquals(2, engines.size)
        assertEquals(true, first.released)
        assertEquals(PlaybackMediaRef.Episode(903), launched[1].media)
        composeRule.onNodeWithTag("movie_resume_prompt").assertDoesNotExist()
        assertEquals(listOf("start:300.0:true"), engines[1].playbackCommands)
        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()
        composeRule.onNodeWithTag("details_layer")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
        assertTrue(landed.isEmpty())

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        assertEquals(true, engines[1].released)
        composeRule.onNodeWithTag("details_play").assertIsFocused()
        assertEquals(listOf(Triple(1L, 903L, EpisodeLaunchSite.Hero)), landed)
    }

    @Test
    fun closingTheShowPageAfterAHandOffStillTakesThePlayer() {
        setShellContent(detailsOpen = false, showOpen = true)
        // Episode 902: the fixture's next episode is 903, so the hand-off changes the media.
        pressEpisodeCard(902)
        val first = engines.single()
        first.emit(VideoPlayerEvent.Ready(3300.0))
        first.emit(VideoPlayerEvent.Ended)
        composeRule.waitForIdle()
        assertEquals(2, engines.size)

        composeRule.runOnIdle { showState = ShowDetailsUiState() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        assertEquals(listOf(true, true), engines.map { it.released })
        assertTrue(landed.isEmpty())
    }

    @Test
    fun closingTheShowPageTakesItsPlayerWithIt() {
        setShellContent(detailsOpen = false, showOpen = true)
        pressPlay()
        composeRule.onNodeWithTag("movie_player").assertExists()

        // A session revalidation or profile switch closes the overlay from outside Back.
        composeRule.runOnIdle { showState = ShowDetailsUiState() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        assertEquals(true, engines.single().released)
    }

    @Test
    fun aHomeLaunchIsRefusedWhileTheDetailsOverlayIsUp() {
        setShellContent(detailsOpen = true)

        emitHomePlayRequest()

        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        assertEquals(0, engines.size)
        composeRule.onNodeWithTag("details_play").assertIsFocused()
    }

    @Test
    fun theDetailsOverlayLeavesTalkBackTraversalWhileThePlayerIsUp() {
        setShellContent { playRequest }
        val detailsLayer = composeRule.onNodeWithTag("details_layer")
        detailsLayer.assert(
            SemanticsMatcher.keyNotDefined(SemanticsProperties.HideFromAccessibility),
        )

        pressPlay()

        // Hidden from traversal, but still in the tree — so the assertion is meaningful.
        detailsLayer.assert(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility),
        )
    }

    @Test
    fun backClosesThePlayerAndRestoresFocusToThePlayButton() {
        setShellContent { playRequest }
        pressPlay()

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        assertEquals(true, engines.single().released)
        composeRule.onNodeWithTag("movie_details").assertExists()
        composeRule.onNodeWithTag("details_play").assertIsFocused()
    }

    @Test
    fun blockedRequestShowsTheNoticeAndOpensNothing() {
        setShellContent {
            detailsState = detailsState.copy(
                playbackNotice = "This TV can't play this movie's DTS audio track.",
            )
            null
        }

        pressPlay()

        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        assertEquals(0, engines.size)
        composeRule.onNodeWithTag("details_playback_notice").assertExists()
        composeRule
            .onNodeWithText("This TV can't play this movie's DTS audio track.")
            .assertExists()
        composeRule.onNodeWithTag("details_play").assertIsFocused()
    }

    @Test
    fun delayedPlayCannotReplacePlaybackSettingsAndDismissRestoresMoreFocus() {
        setShellContent { null }
        pressPlay()
        openPlaybackSettings()

        emitDelayedPlayRequest()

        composeRule.onNodeWithTag("playback_settings_dialog").assertExists()
        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        composeRule.pressBack()
        composeRule.onNodeWithTag("playback_settings_dialog").assertDoesNotExist()
        composeRule.onNodeWithTag("details_more").assertIsFocused()
    }

    @Test
    fun trailerSupersedesDelayedPlayAndANewPlayStillOpensAndRestoresFocus() {
        var playPresses = 0
        setShellContent {
            playPresses += 1
            playRequest.takeIf { playPresses > 1 }
        }
        pressPlay()

        val secondExtra = composeRule.onNodeWithTag("extra_card_202")
        secondExtra.requestFocus()
        secondExtra.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("trailer_player").assertExists()
        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()

        composeRule.pressBack()
        composeRule.onNodeWithTag("trailer_player").assertDoesNotExist()
        secondExtra.assertIsFocused()

        emitDelayedPlayRequest()
        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        secondExtra.assertIsFocused()

        composeRule.onNodeWithTag("details_play").requestFocus()
        pressPlay()
        composeRule.onNodeWithTag("movie_player").assertExists()
        composeRule.pressBack()
        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        composeRule.onNodeWithTag("details_play").assertIsFocused()
    }

    // §11.8.3
    @Test
    fun trailersRunBeforeTheMovieThenHandItTheFocus() {
        setShellContent { playRequest.copy(preroll = listOf(PrerollTrailer("Dune", "dune"))) }
        pressPlay()

        composeRule.onNodeWithTag("preroll_skip").assertIsFocused()
        composeRule.onNodeWithTag("details_layer")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
        assertTrue("the movie must not load under a trailer", engines.isEmpty())

        composeRule.onNodeWithTag("preroll_skip").performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("trailer_player").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()
        assertEquals(listOf("start:null:true"), engines.single().playbackCommands)
    }

    @Test
    fun oneBackFromAPlayingTrailerReturnsToPlayWithoutTheMovie() {
        setShellContent { playRequest.copy(preroll = listOf(PrerollTrailer("Dune", "dune"))) }
        pressPlay()
        trailerEngine.emit(TrailerPlayerEvent.StateChange(1))
        composeRule.waitForIdle()

        composeRule.pressBack()

        composeRule.onNodeWithTag("trailer_player").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        composeRule.onNodeWithTag("details_play").assertIsFocused()
        assertTrue(engines.isEmpty())
    }

    @Test
    fun aPlayThatIsReadyInStandbyWaitsForTheAppToReturn() {
        val lifecycleOwner = TestLifecycleOwner()
        lifecycleOwner.registry.currentState = Lifecycle.State.RESUMED
        setShellContent(lifecycleOwner = lifecycleOwner) { null }
        pressPlay()
        lifecycleOwner.moveTo(composeRule, Lifecycle.State.STARTED)

        composeRule.runOnIdle {
            playRequests.tryEmit(playRequest.copy(preroll = listOf(PrerollTrailer("Dune", "dune"))))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("trailer_player").assertDoesNotExist()

        lifecycleOwner.moveTo(composeRule, Lifecycle.State.RESUMED)
        composeRule.onNodeWithTag("preroll_skip").assertIsFocused()
    }

    @Test
    fun resumingSkipsTheTrailersAndStartingOverPlaysThem() {
        setShellContent {
            playRequest.copy(resumeAtSec = 1800.0, preroll = listOf(PrerollTrailer("Dune", "dune")))
        }
        pressPlay()
        composeRule.onNodeWithTag("movie_resume").performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("trailer_player").assertDoesNotExist()
        assertEquals(listOf("start:1800.0:true"), engines.single().playbackCommands)

        composeRule.pressBack()
        pressPlay()
        composeRule.focusAndPress("movie_start_over")
        composeRule.onNodeWithTag("preroll_skip").assertIsFocused()

        composeRule.focusAndPress("preroll_start_movie")
        composeRule.onNodeWithTag("movie_resume_prompt").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_play_pause").assertIsFocused()
        assertEquals(listOf("start:null:true"), engines.last().playbackCommands)
    }
}
