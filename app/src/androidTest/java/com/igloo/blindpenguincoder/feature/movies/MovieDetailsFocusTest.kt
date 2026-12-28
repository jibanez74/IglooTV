package com.igloo.blindpenguincoder.feature.movies

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestIglooApp
import com.igloo.blindpenguincoder.core.ui.ANNOUNCED_FOCUS_WAIT_MS
import com.igloo.blindpenguincoder.data.model.AuthUser
import com.igloo.blindpenguincoder.feature.home.HomeHeroState
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.ProgressUi
import com.igloo.blindpenguincoder.isPoliteLiveRegion
import com.igloo.blindpenguincoder.pressBack
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testAuthUser
import com.igloo.blindpenguincoder.testHero
import com.igloo.blindpenguincoder.testHomeMovies
import com.igloo.blindpenguincoder.testHomeState
import com.igloo.blindpenguincoder.testMovieDetails
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §6.3, §11.4
@RunWith(AndroidJUnit4::class)
class MovieDetailsFocusTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private val subMinuteProgress = ProgressUi(
        fraction = 0.99f,
        remainingTimeLabel = "Less than 1m left",
        resumeStateDescription = "Resume from 1 hour, 59 minutes, and 31 seconds; " +
            "Less than 1 minute remaining",
    )

    private var detailsState by mutableStateOf(MovieDetailsUiState())
    private val opened = mutableListOf<Long>()

    private fun setShellContent(
        initialDetails: MovieDetailsUiState = MovieDetailsUiState(),
        hero: HomeHeroState = HomeHeroState.Hidden,
        user: AuthUser = testAuthUser,
        // Explicit, never the ambient default: the Shield test device runs TalkBack, and this
        // suite pins the chain both with and without the reading stops.
        spokenAccessibilityEnabled: Boolean = false,
    ) {
        detailsState = initialDetails
        opened.clear()
        composeRule.setIglooContent {
            TestIglooApp(
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                user = user,
                // Hero hidden by default so the rails own the pane's entry anchor: this
                // suite's subject is the round trip between a card and the overlay.
                home = testHomeState(hero = hero, latestMovies = testHomeMovies),
                details = detailsState,
                onMovieSelected = { movieId ->
                    opened += movieId
                    detailsState = MovieDetailsUiState(
                        openMovieId = movieId,
                        details = DetailsState.Loaded(testMovieDetails(id = movieId)),
                    )
                },
                onCloseDetails = {
                    detailsState = detailsState.copy(
                        openMovieId = null,
                        details = DetailsState.Loading,
                    )
                },
            )
        }
        composeRule.waitForIdle()
    }

    private fun loadedState(movie: MovieDetailsUi = testMovieDetails()) = MovieDetailsUiState(
        openMovieId = movie.id,
        details = DetailsState.Loaded(movie),
    )

    @Test
    fun openingFromACardLandsFocusOnPlay() {
        setShellContent()

        composeRule.onNodeWithTag("continue_card_1")
            .performKeyInput { pressKey(Key.DirectionCenter) }

        assertEquals(listOf(1L), opened)
        composeRule.onNodeWithTag("details_play").assertIsFocused()
    }

    @Test
    fun backClosesTheOverlayAndRestoresTheOriginatingCard() {
        setShellContent()

        // A card that is neither the rail's first nor the pane's entry anchor: restoring the
        // anchor instead of the card that led away would still pass a weaker assertion.
        composeRule.onNodeWithTag("continue_card_1")
            .performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("continue_card_2").assertIsFocused()
        composeRule.onNodeWithTag("continue_card_2")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onNodeWithTag("details_play").assertIsFocused()

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_details").assertDoesNotExist()
        composeRule.onNodeWithTag("continue_card_2").assertIsFocused()
    }

    // §6.3: TalkBack for TV can answer a closing overlay by focusing the pane's first control.
    @Test
    fun aRestoredCardTakesFocusBackFromAScreenReadersOwnPick() {
        backToTheSecondCardThen { composeRule.onNodeWithTag("home_hero").requestFocus() }

        composeRule.onNodeWithTag("continue_card_2").assertIsFocused()
    }

    @Test
    fun aVisitToTheRailWithdrawsTheSecondRequestForARestoredCard() {
        backToTheSecondCardThen {
            val row = composeRule.onNodeWithContentDescription("Home").requestFocus()
            composeRule.mainClock.advanceTimeByFrame()
            row.performKeyInput { pressKey(Key.DirectionRight) }
        }

        composeRule.onNodeWithTag("home_hero").assertIsFocused()
    }

    private fun backToTheSecondCardThen(midway: () -> Unit) {
        setShellContent(hero = HomeHeroState.Loaded(listOf(testHero)), spokenAccessibilityEnabled = true)
        val card = composeRule.onNodeWithTag("continue_card_2")
        card.requestFocus()
        card.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        composeRule.mainClock.autoAdvance = false
        composeRule.pressBack()
        composeRule.mainClock.advanceTimeBy(ANNOUNCED_FOCUS_WAIT_MS / 2)
        midway()
        composeRule.mainClock.advanceTimeBy(ANNOUNCED_FOCUS_WAIT_MS)
    }

    @Test
    fun theShellDoesNotAlsoRenderTheNoticeWhileTheOverlayIsOpen() {
        setShellContent(
            loadedState().copy(
                mutationNotice = "Couldn't update watched status: backend refused it",
            ),
        )

        composeRule.onNodeWithTag("details_mutation_notice").assertExists()
        composeRule.onNodeWithTag("shell_mutation_notice").assertDoesNotExist()
    }

    @Test
    fun backCarriesAMutationFailureNoticeToHomeWithoutTakingFocus() {
        setShellContent(
            loadedState().copy(
                mutationNotice = "Couldn't update watched status: backend refused it",
            ),
        )

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_details").assertDoesNotExist()
        composeRule.onNodeWithTag("shell_mutation_notice")
            .assert(isPoliteLiveRegion())
            .assertHasNoClickAction()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Focused))
        composeRule.onNodeWithTag("continue_card_1").assertIsFocused()
    }

    // A refusal's advice fits only its page: Home would show "this title" under another billboard.
    @Test
    fun backLeavesAPlayRefusalOnThePageItCameFrom() {
        setShellContent(
            loadedState().copy(
                playbackNotice = "This TV can't play this title's Dolby TrueHD audio track.",
            ),
        )
        composeRule.onNodeWithTag("details_playback_notice").assertExists()

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_details").assertDoesNotExist()
        composeRule.onNodeWithTag("shell_mutation_notice").assertDoesNotExist()
        composeRule.onNodeWithTag("continue_card_1").assertIsFocused()
    }

    // §11.3.1: the hero announces "Open …" only once something can be opened.
    @Test
    fun theHeroOpensDetailsAndBackReturnsToIt() {
        setShellContent(hero = HomeHeroState.Loaded(listOf(testHero)))

        val hero = composeRule.onNodeWithTag("home_hero")
        hero.assertIsFocused().assertHasClickAction()
        hero.performKeyInput { pressKey(Key.DirectionCenter) }

        assertEquals(listOf(testHero.id), opened)
        composeRule.onNodeWithTag("details_play").assertIsFocused()

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_details").assertDoesNotExist()
        hero.assertIsFocused()
    }

    @Test
    fun theSkeletonAnchorHandsFocusToPlayWhenTheMovieLoads() {
        setShellContent(MovieDetailsUiState(openMovieId = 1, details = DetailsState.Loading))

        composeRule.onNodeWithTag("movie_details").assertExists()

        detailsState = loadedState()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("details_play").assertIsFocused()
    }

    // The shell stays composed behind: an unpinned edge would walk focus onto a card nobody sees.
    @Test
    fun theLoadingAnchorNeverEscapesIntoTheShell() {
        setShellContent(MovieDetailsUiState(openMovieId = 1, details = DetailsState.Loading))

        val anchor = composeRule.onNodeWithContentDescription("Loading movie details")
        anchor.assertIsFocused()
        listOf(Key.DirectionLeft, Key.DirectionDown, Key.DirectionUp, Key.DirectionRight)
            .forEach { key ->
                anchor.performKeyInput { pressKey(key) }
                anchor.assertIsFocused()
            }
    }

    @Test
    fun theErrorRetryNeverEscapesIntoTheShell() {
        setShellContent(
            MovieDetailsUiState(
                openMovieId = 1,
                details = DetailsState.Error("Could not reach the server."),
            ),
        )

        val retry = composeRule.onNodeWithContentDescription("Retry loading movie details")
        retry.assertIsFocused()
        listOf(Key.DirectionLeft, Key.DirectionDown, Key.DirectionUp, Key.DirectionRight)
            .forEach { key ->
                retry.performKeyInput { pressKey(key) }
                retry.assertIsFocused()
            }
    }

    @Test
    fun theActionRowNeverEscapesIntoTheShell() {
        setShellContent(loadedState())

        val play = composeRule.onNodeWithTag("details_play")
        play.assertIsFocused()
        play.performKeyInput { pressKey(Key.DirectionLeft) }
        play.assertIsFocused()
        play.performKeyInput { pressKey(Key.DirectionUp) }
        play.assertIsFocused()

        play.performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("details_watched").assertIsFocused()
        composeRule.onNodeWithTag("details_watched").performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("details_like").assertIsFocused()
        composeRule.onNodeWithTag("details_like").performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("details_more").assertIsFocused()
        composeRule.onNodeWithTag("details_more").performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("details_more").assertIsFocused()
    }

    @Test
    fun rightFromWatchedSkipsAnUnknownLikeToMore() {
        setShellContent(loadedState(testMovieDetails(liked = null)))

        val play = composeRule.onNodeWithTag("details_play")
        play.performKeyInput { pressKey(Key.DirectionRight) }
        val watched = composeRule.onNodeWithTag("details_watched")
        watched.assertIsFocused()

        // A Like with no status is disabled and unfocusable; Watched's wired right skips to More.
        watched.performKeyInput { pressKey(Key.DirectionRight) }
        val more = composeRule.onNodeWithTag("details_more")
        more.assertIsFocused()
        more.performKeyInput { pressKey(Key.DirectionRight) }
        more.assertIsFocused()
        composeRule.onNodeWithTag("continue_card_1").assertIsNotFocused()
    }

    @Test
    fun downFromTheActionsWalksTheSectionsAndStops() {
        setShellContent(loadedState())

        val play = composeRule.onNodeWithTag("details_play")
        play.performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("cast_card_101").assertIsFocused()

        composeRule.onNodeWithTag("cast_card_101").performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("extra_card_201").assertIsFocused()

        composeRule.onNodeWithTag("extra_card_201").performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("details_about").assertIsFocused()

        composeRule.onNodeWithTag("details_about").performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("details_about").assertIsFocused()

        composeRule.onNodeWithTag("details_about").performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("extra_card_201").assertIsFocused()
        composeRule.onNodeWithTag("extra_card_201").performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("cast_card_101").assertIsFocused()
        composeRule.onNodeWithTag("cast_card_101").performKeyInput { pressKey(Key.DirectionUp) }
        play.assertIsFocused()
    }

    // This checks Compose input focus. TalkBack handles remote arrows through its own tree.
    @Test
    fun theReadingStopsJoinTheChainWhileAScreenReaderRuns() {
        setShellContent(loadedState(), spokenAccessibilityEnabled = true)

        val play = composeRule.onNodeWithTag("details_play")
        val heroInfo = composeRule.onNodeWithTag("details_hero_info")
        heroInfo.assertIsFocused()

        heroInfo.performKeyInput { pressKey(Key.DirectionUp) }
        heroInfo.assertIsFocused()
        heroInfo.performKeyInput { pressKey(Key.DirectionDown) }
        play.assertIsFocused()
        play.performKeyInput { pressKey(Key.DirectionUp) }
        heroInfo.assertIsFocused()

        heroInfo.performKeyInput { pressKey(Key.DirectionDown) }
        play.assertIsFocused()
        play.performKeyInput { pressKey(Key.DirectionDown) }
        val overview = composeRule.onNodeWithTag("details_overview_stop")
        overview.assertIsFocused()
        overview.performKeyInput { pressKey(Key.DirectionDown) }
        val keyCrew = composeRule.onNodeWithTag("details_key_crew_stop")
        keyCrew.assertIsFocused()
        keyCrew.performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("cast_card_101").assertIsFocused()

        composeRule.onNodeWithTag("cast_card_101").performKeyInput { pressKey(Key.DirectionUp) }
        keyCrew.assertIsFocused()
        keyCrew.performKeyInput { pressKey(Key.DirectionUp) }
        overview.assertIsFocused()
        overview.performKeyInput { pressKey(Key.DirectionUp) }
        play.assertIsFocused()
    }

    @Test
    fun upFromTheOverviewStopReturnsToTheLastFocusedAction() {
        setShellContent(loadedState(), spokenAccessibilityEnabled = true)

        composeRule.onNodeWithTag("details_more").requestFocus()
        composeRule.onNodeWithTag("details_more").performKeyInput { pressKey(Key.DirectionDown) }
        val overview = composeRule.onNodeWithTag("details_overview_stop")
        overview.assertIsFocused()

        overview.performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("details_more").assertIsFocused()
    }

    @Test
    fun theReadingStopsPinTheirHorizontalEdges() {
        setShellContent(loadedState(), spokenAccessibilityEnabled = true)

        val overview = composeRule.onNodeWithTag("details_overview_stop")
        overview.requestFocus()
        overview.assertIsFocused()
        overview.performKeyInput { pressKey(Key.DirectionLeft) }
        overview.assertIsFocused()
        overview.performKeyInput { pressKey(Key.DirectionRight) }
        overview.assertIsFocused()
    }

    // Pinned on the second card: a regression to first-card would still pass a down-up walk.
    @Test
    fun upFromTheExtrasReturnsToTheLastFocusedCastCard() {
        setShellContent(loadedState())

        composeRule.onNodeWithTag("cast_card_102").requestFocus()
        composeRule.onNodeWithTag("cast_card_102").assertIsFocused()

        composeRule.onNodeWithTag("cast_card_102").performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("extra_card_201").assertIsFocused()

        composeRule.onNodeWithTag("extra_card_201").performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("cast_card_102").assertIsFocused()
    }

    @Test
    fun aMovieWithoutExtrasStillChainsCastToAbout() {
        setShellContent(loadedState(testMovieDetails(extraVideos = emptyList())))

        composeRule.onNodeWithTag("cast_card_101").requestFocus()
        composeRule.onNodeWithTag("cast_card_101").performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("details_about").assertIsFocused()

        composeRule.onNodeWithTag("details_about").performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("cast_card_101").assertIsFocused()
    }

    @Test
    fun aMovieWhereCastIsTheLastSectionPinsItsDownEdge() {
        setShellContent(
            loadedState(
                testMovieDetails(extraVideos = emptyList())
                    .copy(about = emptyList()),
            ),
        )

        composeRule.onNodeWithTag("cast_card_101").requestFocus()
        composeRule.onNodeWithTag("cast_card_101").performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("cast_card_101").assertIsFocused()
    }

    @Test
    fun aMovieWithNothingBelowTheHeroPinsTheActionRow() {
        setShellContent(
            loadedState(
                testMovieDetails(cast = emptyList(), extraVideos = emptyList())
                    .copy(about = emptyList()),
            ),
        )

        val play = composeRule.onNodeWithTag("details_play")
        play.assertIsFocused()
        play.performKeyInput { pressKey(Key.DirectionDown) }

        play.assertIsFocused()
    }

    @Test
    fun playIsTheOnlyFocusedControlOnceTheRowIsWalked() {
        // Play's fill recedes while a sibling holds focus (pixels in RecessedPrimaryTest), keyed
        // off the row never reporting two focused controls.
        setShellContent(loadedState())

        val play = composeRule.onNodeWithTag("details_play")
        play.assertIsFocused()

        listOf("details_watched", "details_like", "details_more").forEach { tag ->
            composeRule.onNodeWithTag(tag).requestFocus()
            composeRule.onNodeWithTag(tag).assertIsFocused()
            play.assertIsNotFocused()
        }

        play.requestFocus()
        play.assertIsFocused()
        composeRule.onNodeWithTag("details_watched").assertIsNotFocused()
    }

    @Test
    fun togglingWatchedDoesNotMoveItsSiblings() {
        setShellContent(loadedState())

        val watchedBefore = composeRule.onNodeWithTag("details_watched").getUnclippedBoundsInRoot()
        val likeBefore = composeRule.onNodeWithTag("details_like").getUnclippedBoundsInRoot()

        detailsState = loadedState(testMovieDetails(watched = true, liked = true))
        composeRule.waitForIdle()

        val watchedAfter = composeRule.onNodeWithTag("details_watched").getUnclippedBoundsInRoot()
        val likeAfter = composeRule.onNodeWithTag("details_like").getUnclippedBoundsInRoot()
        assertEquals(watchedBefore.left.value, watchedAfter.left.value, 0.5f)
        assertEquals(watchedBefore.right.value, watchedAfter.right.value, 0.5f)
        assertEquals(likeBefore.left.value, likeAfter.left.value, 0.5f)
        assertEquals(likeBefore.right.value, likeAfter.right.value, 0.5f)
    }

    @Test
    fun theHeroDoesNotMoveWhenTheResumeStripArrivesOrLeaves() {
        setShellContent(loadedState(testMovieDetails(progress = null)))

        composeRule.onNodeWithTag("details_resume_track").assertDoesNotExist()
        val before = composeRule.onNodeWithTag("details_play").getUnclippedBoundsInRoot()

        detailsState = loadedState(testMovieDetails(progress = subMinuteProgress))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("details_resume_track").assertExists()
        val with = composeRule.onNodeWithTag("details_play").getUnclippedBoundsInRoot()
        assertEquals(before.top.value, with.top.value, 0.5f)
        assertEquals(before.left.value, with.left.value, 0.5f)
        assertEquals(before.right.value, with.right.value, 0.5f)

        detailsState = loadedState(testMovieDetails(watched = true, progress = null))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("details_resume_track").assertDoesNotExist()
        val without = composeRule.onNodeWithTag("details_play").getUnclippedBoundsInRoot()
        assertEquals(before.top.value, without.top.value, 0.5f)
        assertEquals(before.left.value, without.left.value, 0.5f)
        assertEquals(before.right.value, without.right.value, 0.5f)
    }

    // Pinned on Like: a regression to always-Play would still pass a Play-down-up walk.
    @Test
    fun upFromTheCastReturnsToTheLastFocusedAction() {
        setShellContent(loadedState())

        composeRule.onNodeWithTag("details_like").requestFocus()
        composeRule.onNodeWithTag("details_like").assertIsFocused()

        composeRule.onNodeWithTag("details_like").performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("cast_card_101").assertIsFocused()

        composeRule.onNodeWithTag("cast_card_101").performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("details_like").assertIsFocused()

        composeRule.onNodeWithTag("details_more").requestFocus()
        composeRule.onNodeWithTag("details_more").performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("cast_card_101").assertIsFocused()
        composeRule.onNodeWithTag("cast_card_101").performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("details_more").assertIsFocused()
    }

    @Test
    fun pressingMoreOpensTheMenuOnItsFirstItem() {
        setShellContent(loadedState())

        composeRule.onNodeWithTag("details_more").requestFocus()
        composeRule.onNodeWithTag("details_more").performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.onNodeWithTag("more_menu").assertExists()
        composeRule.onNodeWithTag("more_menu_item_0").assertIsFocused()
    }

    // The screen-reader path composes a different screen: reading stops, and the covered body
    // leaves the semantics tree while the menu is up.
    @Test
    fun pressingMoreOpensTheMenuOnItsFirstItemWithAScreenReaderRunning() {
        setShellContent(loadedState(), spokenAccessibilityEnabled = true)

        composeRule.onNodeWithTag("details_more").requestFocus()
        composeRule.onNodeWithTag("details_more").performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.onNodeWithTag("more_menu").assertExists()
        val first = composeRule.onNodeWithTag("more_menu_item_0")
        first.assertIsFocused()

        first.performKeyInput { pressKey(Key.DirectionUp) }
        first.assertIsFocused()
        first.performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("more_menu_item_1").assertIsFocused()

        composeRule.pressBack()

        composeRule.onNodeWithTag("more_menu").assertDoesNotExist()
        composeRule.onNodeWithTag("details_more").assertIsFocused()
    }

    @Test
    fun theMenuTrapsEveryDpadDirection() {
        setShellContent(loadedState())
        composeRule.onNodeWithTag("details_more").requestFocus()
        composeRule.onNodeWithTag("details_more").performKeyInput { pressKey(Key.DirectionCenter) }

        val first = composeRule.onNodeWithTag("more_menu_item_0")
        first.assertIsFocused()
        first.performKeyInput { pressKey(Key.DirectionUp) }
        first.assertIsFocused()

        first.performKeyInput { pressKey(Key.DirectionDown) }
        val second = composeRule.onNodeWithTag("more_menu_item_1")
        second.assertIsFocused()
        second.performKeyInput { pressKey(Key.DirectionLeft) }
        second.assertIsFocused()
        second.performKeyInput { pressKey(Key.DirectionRight) }
        second.assertIsFocused()

        second.performKeyInput { pressKey(Key.DirectionDown) }
        val last = composeRule.onNodeWithTag("more_menu_item_2")
        last.assertIsFocused()
        last.performKeyInput { pressKey(Key.DirectionDown) }
        last.assertIsFocused()
    }

    @Test
    fun backClosesTheMenuAndRestoresFocusToMore() {
        setShellContent(loadedState())
        composeRule.onNodeWithTag("details_more").requestFocus()
        composeRule.onNodeWithTag("details_more").performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onNodeWithTag("more_menu_item_0").assertIsFocused()

        composeRule.pressBack()

        composeRule.onNodeWithTag("more_menu").assertDoesNotExist()
        composeRule.onNodeWithTag("details_more").assertIsFocused()
    }

    @Test
    fun backWithTheMenuOpenDoesNotCloseTheDetailsOverlay() {
        setShellContent(loadedState())
        composeRule.onNodeWithTag("details_more").requestFocus()
        composeRule.onNodeWithTag("details_more").performKeyInput { pressKey(Key.DirectionCenter) }
        // Synchronizes on the open menu: a Back dispatched before the composition applies would
        // still find the host's details handler enabled.
        composeRule.onNodeWithTag("more_menu_item_0").assertIsFocused()

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_details").assertExists()

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_details").assertDoesNotExist()
    }

    @Test
    fun selectingAStubItemClosesTheMenuAndRestoresFocusToMore() {
        setShellContent(loadedState())
        composeRule.onNodeWithTag("details_more").requestFocus()
        composeRule.onNodeWithTag("details_more").performKeyInput { pressKey(Key.DirectionCenter) }

        // Item 0 opens Playback Settings, which suppresses this restore on purpose.
        composeRule.onNodeWithTag("more_menu_item_0")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("more_menu_item_1")
            .performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.onNodeWithTag("more_menu").assertDoesNotExist()
        composeRule.onNodeWithTag("details_more").assertIsFocused()
    }

    @Test
    fun adminItemsAreHiddenFromNonAdmins() {
        setShellContent(loadedState())
        composeRule.onNodeWithTag("details_more").requestFocus()
        composeRule.onNodeWithTag("details_more").performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.onNodeWithContentDescription("Playback Settings").assertExists()
        composeRule.onNodeWithContentDescription("Watch Together").assertExists()
        composeRule.onNodeWithContentDescription("Technical Details").assertExists()
        composeRule.onNodeWithContentDescription("Identify Movie").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Delete Movie").assertDoesNotExist()
        composeRule.onNodeWithTag("more_menu_item_3").assertDoesNotExist()
    }

    @Test
    fun adminItemsArePresentForAdmins() {
        setShellContent(loadedState(), user = testAuthUser.copy(isAdmin = true))
        composeRule.onNodeWithTag("details_more").requestFocus()
        composeRule.onNodeWithTag("details_more").performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.onNodeWithContentDescription("Identify Movie").assertExists()
        composeRule.onNodeWithTag("more_menu_item_4")
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ContentDescription,
                    listOf("Delete Movie"),
                ),
            )
        composeRule.onNodeWithTag("more_menu_item_5").assertDoesNotExist()
    }

    @Test
    fun theLongestResumeCaptionStaysInsideThePlayColumn() {
        setShellContent(loadedState(testMovieDetails(progress = subMinuteProgress)))

        // Focus parked elsewhere: focus scales Play 1.05x about its centre, shifting its left edge.
        composeRule.onNodeWithTag("details_watched").requestFocus()
        composeRule.onNodeWithTag("details_watched").assertIsFocused()

        val play = composeRule.onNodeWithTag("details_play").getUnclippedBoundsInRoot()
        val track = composeRule.onNodeWithTag("details_resume_track").getUnclippedBoundsInRoot()
        val captionLayouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithTag("details_resume_caption")
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                assertTrue(it(captionLayouts))
            }

        assertEquals(play.width.value, track.width.value, 0.5f)
        assertEquals(play.left.value, track.left.value, 0.5f)
        assertEquals(1, captionLayouts.single().lineCount)
        assertFalse(captionLayouts.single().hasVisualOverflow)

        val watched = composeRule.onNodeWithTag("details_watched").getUnclippedBoundsInRoot()
        assertTrue("the strip runs into Watch", track.right.value < watched.left.value)
    }

    @Test
    fun theShellLeavesTalkBackTraversalWhileTheOverlayIsOpen() {
        setShellContent()
        val shell = composeRule.onNodeWithTag("shell_content")
        shell.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.HideFromAccessibility))

        composeRule.onNodeWithTag("continue_card_1")
            .performKeyInput { pressKey(Key.DirectionCenter) }

        // Hidden from traversal, but still in the tree — so the assertion is meaningful.
        shell.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
    }
}
