package com.igloo.blindpenguincoder.feature.home

import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestIglooApp
import com.igloo.blindpenguincoder.assertAccessibilityBoundsReachTheEnd
import com.igloo.blindpenguincoder.assertPlatformTree
import com.igloo.blindpenguincoder.clickActionLabel
import com.igloo.blindpenguincoder.clickActionLabelled
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.navigation.IglooDestination
import com.igloo.blindpenguincoder.core.ui.ANNOUNCED_FOCUS_WAIT_MS
import com.igloo.blindpenguincoder.core.ui.ANNOUNCED_LINE_WAIT_MS
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.feature.music.AlbumCardUi
import com.igloo.blindpenguincoder.feature.music.MusicTab
import com.igloo.blindpenguincoder.feature.shared.PosterItem
import com.igloo.blindpenguincoder.focusAndPress
import com.igloo.blindpenguincoder.inertMusicActions
import com.igloo.blindpenguincoder.openDestination
import com.igloo.blindpenguincoder.pressBack
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testAlbums
import com.igloo.blindpenguincoder.testContinueEpisode
import com.igloo.blindpenguincoder.testContinueItems
import com.igloo.blindpenguincoder.testContinueMovies
import com.igloo.blindpenguincoder.testHomeMovies
import com.igloo.blindpenguincoder.testHomeShows
import com.igloo.blindpenguincoder.testTheaterMovies
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §6.3, §11.3
@RunWith(AndroidJUnit4::class)
class HomeRailBehaviorTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private val continueMovies = testContinueMovies
    private val movies = testHomeMovies
    private val shows = testHomeShows
    private val albums = testAlbums
    private val theaterMovies = testTheaterMovies

    private var continueState by
        mutableStateOf<IglooRailState<HomeContinueItem>>(IglooRailState.Loading)
    private var latestState by
        mutableStateOf<IglooRailState<PosterItem>>(IglooRailState.Loading)
    private var showsState by mutableStateOf<IglooRailState<PosterItem>>(IglooRailState.Loading)
    private var albumsState by mutableStateOf<IglooRailState<AlbumCardUi>>(IglooRailState.Loading)
    private var theatersState by
        mutableStateOf<IglooRailState<HomeTheaterMovie>>(IglooRailState.Loading)
    private var continueRetries = 0
    private var latestRetries = 0
    private var showRetries = 0
    private var albumRetries = 0
    private var theaterRetries = 0
    private val opened = mutableListOf<Long>()
    private val resumedEpisodes = mutableListOf<Long>()
    private val musicTabsPressed = mutableListOf<MusicTab>()
    private val theatersOpened = mutableListOf<Long>()
    private val albumsOpened = mutableListOf<Long>()
    private val showsOpened = mutableListOf<Long>()
    private var expandedWidth: Dp = Dp.Unspecified

    private fun setShellContent(
        initialContinue: IglooRailState<HomeContinueItem>,
        initialLatest: IglooRailState<PosterItem> = IglooRailState.Loaded(movies),
        initialShows: IglooRailState<PosterItem> = IglooRailState.Loaded(shows),
        initialAlbums: IglooRailState<AlbumCardUi> = IglooRailState.Loaded(albums),
        initialTheaters: IglooRailState<HomeTheaterMovie> = IglooRailState.Loaded(theaterMovies),
        onTheaterMovieSelected: (Long) -> Unit = { theatersOpened += it },
        onAlbumSelected: (Long) -> Unit = { albumsOpened += it },
        onShowSelected: (Long) -> Unit = { showsOpened += it },
        spokenAccessibilityEnabled: Boolean = false,
    ) {
        continueState = initialContinue
        latestState = initialLatest
        showsState = initialShows
        albumsState = initialAlbums
        theatersState = initialTheaters
        continueRetries = 0
        latestRetries = 0
        showRetries = 0
        albumRetries = 0
        theaterRetries = 0
        opened.clear()
        theatersOpened.clear()
        albumsOpened.clear()
        showsOpened.clear()
        resumedEpisodes.clear()
        musicTabsPressed.clear()
        composeRule.setIglooContent {
            expandedWidth = IglooTheme.layout.navRailExpandedWidth
            TestIglooApp(
                // Hero hidden so the first rail owns the pane's entry anchor (§11.3.1).
                home = HomeUiState(
                    hero = HomeHeroState.Hidden,
                    continueWatching = continueState,
                    latestMovies = latestState,
                    latestShows = showsState,
                    latestAlbums = albumsState,
                    inTheaters = theatersState,
                ),
                onRetryRail = { rail ->
                    when (rail) {
                        HomeRail.ContinueWatching -> continueRetries += 1
                        HomeRail.LatestMovies -> latestRetries += 1
                        HomeRail.LatestShows -> showRetries += 1
                        HomeRail.LatestAlbums -> albumRetries += 1
                        HomeRail.InTheaters -> theaterRetries += 1
                    }
                },
                onMovieSelected = { opened += it },
                onTheaterMovieSelected = onTheaterMovieSelected,
                onAlbumSelected = onAlbumSelected,
                onShowSelected = onShowSelected,
                onResumeEpisode = { resumedEpisodes += it },
                musicActions = inertMusicActions.copy(onPressTab = { musicTabsPressed += it }),
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
            )
        }
        composeRule.waitForIdle()
        // Under a screen reader the shell's first focus request waits until it can be announced,
        // and waitForIdle does not fast-forward that delay.
        if (spokenAccessibilityEnabled) {
            composeRule.mainClock.advanceTimeBy(ANNOUNCED_FOCUS_WAIT_MS + FRAME_MS)
            composeRule.waitForIdle()
        }
    }

    private fun continueCard(id: Long) = composeRule.onNodeWithTag("continue_card_$id")

    private fun continueEpisodeCard(id: Long) =
        composeRule.onNodeWithTag("continue_episode_card_$id")

    private fun latestCard(id: Long) = composeRule.onNodeWithTag("poster_card_$id")

    private fun showCard(id: Long) = composeRule.onNodeWithTag("show_card_$id")

    private fun albumCard(id: Long) = composeRule.onNodeWithTag("album_card_$id")

    private fun seeAll(shelf: String) = composeRule.onNodeWithTag("home_see_all_$shelf")
    private fun theaterCard(id: Long) = composeRule.onNodeWithTag("theater_card_$id")

    @Test
    fun initialFocusLandsOnTheLoadingSkeleton() {
        setShellContent(IglooRailState.Loading)

        val skeleton = composeRule.onNodeWithContentDescription("Loading continue watching")
        skeleton.assertIsFocused()
        // Focused, so TalkBack reads it; a live region on top would re-read it on every focus
        // change (section 6.3).
        skeleton.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))

        skeleton.performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()
        composeRule.onNodeWithTag("navigation_rail").assertWidthIsEqualTo(expandedWidth)
    }

    @Test
    fun skeletonHandsFocusToTheFirstCardWhenContentArrives() {
        setShellContent(IglooRailState.Loading)
        composeRule.onNodeWithContentDescription("Loading continue watching").assertIsFocused()

        continueState = IglooRailState.Loaded(continueMovies)
        composeRule.waitForIdle()

        continueCard(1).assertIsFocused()
    }

    @Test
    fun focusNotInTheRailIsNotStolenWhenContentArrives() {
        setShellContent(IglooRailState.Loading)
        composeRule.onNodeWithContentDescription("Loading continue watching")
            .performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()

        continueState = IglooRailState.Loaded(continueMovies)
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Home").assertIsFocused()
    }

    // §11.3.2
    @Test
    fun seeAllClosesTheRecentlyAddedMoviesRailAndOpensTheMoviesShelf() {
        setShellContent(IglooRailState.Loaded(continueMovies))

        composeRule.onNodeWithTag("home_see_all_movies")
            .assert(clickActionLabelled("See all movies"))
        composeRule.focusAndPress("home_see_all_movies")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home_see_all_movies").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Movies")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        composeRule.onNode(isFocused()).assert(hasAnyAncestor(hasTestTag("content_pane")))
    }

    @Test
    fun seeAllOnRecentlyAddedShowsOpensTheTvShowsShelf() {
        setShellContent(IglooRailState.Loaded(continueMovies))

        composeRule.focusAndPress("home_see_all_shows")
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("TV Shows")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        composeRule.onNode(isFocused()).assert(hasAnyAncestor(hasTestTag("content_pane")))
    }

    @Test
    fun seeAllOnRecentlyAddedAlbumsOpensMusicOnItsAlbums() {
        setShellContent(IglooRailState.Loaded(continueMovies))

        composeRule.onNodeWithTag("home_see_all_albums")
            .assert(clickActionLabelled("See all albums"))
        composeRule.focusAndPress("home_see_all_albums")
        composeRule.waitForIdle()

        assertEquals(listOf(MusicTab.Albums), musicTabsPressed)
        composeRule.onNodeWithContentDescription("Music")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        composeRule.onNode(isFocused()).assert(hasAnyAncestor(hasTestTag("content_pane")))
    }

    @Test
    fun onlyARailWithCardsEndsInSeeAll() {
        setShellContent(
            initialContinue = IglooRailState.Loaded(continueMovies),
            initialLatest = IglooRailState.Loaded(emptyList()),
        )

        composeRule.onNodeWithTag("home_see_all_movies").assertDoesNotExist()
        composeRule.onNodeWithTag("home_see_all_shows").assertExists()
        composeRule.onAllNodesWithTag("home_see_all_continue").assertCountEquals(0)
    }

    @Test
    fun spineReentryRestoresTheLastFocusedCard() {
        setShellContent(IglooRailState.Loaded(continueMovies))
        continueCard(1).performKeyInput { pressKey(Key.DirectionRight) }
        continueCard(2).performKeyInput { pressKey(Key.DirectionRight) }
        continueCard(3).assertIsFocused()

        composeRule.pressBack()
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()

        composeRule.onNodeWithContentDescription("Home")
            .performKeyInput { pressKey(Key.DirectionRight) }
        continueCard(3).assertIsFocused()
    }

    @Test
    fun focusMemorySurvivesADestinationSwitch() {
        setShellContent(IglooRailState.Loaded(continueMovies))
        continueCard(1).performKeyInput { pressKey(Key.DirectionRight) }
        continueCard(2).assertIsFocused()

        composeRule.openDestination(IglooDestination.Movies)
        composeRule.openDestination(IglooDestination.Home)

        continueCard(2).assertIsFocused()
    }

    @Test
    fun lastCardPinsTheRightEdge() {
        setShellContent(IglooRailState.Loaded(continueMovies))
        continueCard(1).performKeyInput { pressKey(Key.DirectionRight) }
        continueCard(2).performKeyInput { pressKey(Key.DirectionRight) }
        continueCard(3).assertIsFocused()

        continueCard(3).performKeyInput { pressKey(Key.DirectionRight) }

        continueCard(3).assertIsFocused()
    }

    @Test
    fun dpadDownReachesTheLatestRailAndContinueMemorySurvivesTheTrip() {
        setShellContent(IglooRailState.Loaded(continueMovies))
        continueCard(1).performKeyInput { pressKey(Key.DirectionRight) }
        continueCard(2).assertIsFocused()

        continueCard(2).performKeyInput { pressKey(Key.DirectionDown) }
        latestCard(2).assertIsFocused()
        latestCard(2).performKeyInput { pressKey(Key.DirectionRight) }
        latestCard(3).assertIsFocused()

        composeRule.pressBack()
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()
        composeRule.onNodeWithContentDescription("Home")
            .performKeyInput { pressKey(Key.DirectionRight) }
        continueCard(2).assertIsFocused()
    }

    @Test
    fun errorStateAnchorsFocusOnRetry() {
        setShellContent(IglooRailState.Error("scan in progress"))

        val retry = composeRule.onNodeWithContentDescription("Retry loading Continue Watching")
        retry.assertIsFocused()

        retry.performClick()
        assertEquals(1, continueRetries)
        assertEquals(0, showRetries)
        assertEquals(0, latestRetries)

        retry.performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()
    }

    @Test
    fun latestRailRetryLeavesTheContinueRailAlone() {
        setShellContent(
            initialContinue = IglooRailState.Loaded(continueMovies),
            initialLatest = IglooRailState.Error("scan in progress"),
        )

        // The second rail can start below the fold, so bring its Retry into view before tapping.
        composeRule.onNodeWithContentDescription("Retry loading Recently Added Movies")
            .performScrollTo()
            .performClick()

        assertEquals(1, latestRetries)
        assertEquals(0, continueRetries)
    }

    @Test
    fun emptyStateIsFocusableAndAnnounced() {
        setShellContent(IglooRailState.Loaded(emptyList()))

        composeRule.onNodeWithContentDescription(
            "Continue Watching. Nothing in progress yet. Movies and episodes you start watching appear here.",
        )
            .assertIsFocused()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
    }

    // TalkBack for TV drops a focus event on a node still in its first frames, so the handoff
    // waits and nothing has focus until then.
    @Test
    fun underAScreenReaderTheSwapHandoffWaitsUntilItCanBeHeard() {
        setShellContent(IglooRailState.Loading, spokenAccessibilityEnabled = true)
        composeRule.onNodeWithContentDescription("Loading continue watching").assertIsFocused()

        composeRule.mainClock.autoAdvance = false
        continueState = IglooRailState.Loaded(continueMovies)
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        continueCard(1).assertExists().assertIsNotFocused()

        composeRule.mainClock.advanceTimeBy(ANNOUNCED_FOCUS_WAIT_MS + FRAME_MS)
        composeRule.mainClock.autoAdvance = true
        continueCard(1).assertIsFocused()
            .assertContentDescriptionEquals("Continue Watching. Heat, 1995, 2 hours and 7 minutes remaining")
    }

    @Test
    fun backDuringASkeletonSwapCancelsTheDelayedRestore() {
        setShellContent(IglooRailState.Loading, spokenAccessibilityEnabled = true)
        continueState = IglooRailState.Loaded(continueMovies)
        composeRule.waitForIdle()
        composeRule.pressBack()
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()
        composeRule.mainClock.advanceTimeBy(ANNOUNCED_FOCUS_WAIT_MS + FRAME_MS)
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()
    }

    @Test
    fun cardsAnnounceTitleAndYearAsOneButton() {
        setShellContent(IglooRailState.Loaded(continueMovies))

        latestCard(1)
            .assertContentDescriptionEquals("Recently Added Movies. Heat, 1995")
            .assert(hasClickAction())
        composeRule.onAllNodesWithText("Heat").assertCountEquals(0)
    }

    @Test
    fun continueCardsAnnounceTitleYearAndProgressAsOneButton() {
        setShellContent(IglooRailState.Loaded(continueMovies))

        // §12
        continueCard(1)
            .assertContentDescriptionEquals("Continue Watching. Heat, 1995, 2 hours and 7 minutes remaining")
            .assert(hasClickAction())
        composeRule.onAllNodesWithText("2 hours and 7 minutes remaining").assertCountEquals(0)
    }

    @Test
    fun episodeCardsAnnounceShowCodeNameAndProgressWithAResumeAction() {
        setShellContent(IglooRailState.Loaded(testContinueItems))

        continueEpisodeCard(900)
            .assertContentDescriptionEquals("Continue Watching. Severance, S1 E3 · In Perpetuity, 42 minutes remaining")
            .assert(hasClickAction())
        composeRule.onAllNodesWithText("42 minutes remaining").assertCountEquals(0)
        assertEquals(
            "Resume Severance S1 E3",
            continueEpisodeCard(900).fetchSemanticsNode()
                .config[SemanticsActions.OnClick].label,
        )
    }

    @Test
    fun okOnAnEpisodeCardAsksHomeToResumeIt() {
        setShellContent(IglooRailState.Loaded(testContinueItems))

        // Server order puts the episode first, so it owns the rail's entry anchor.
        continueEpisodeCard(testContinueEpisode.episodeId).assertIsFocused()
        continueEpisodeCard(testContinueEpisode.episodeId)
            .performKeyInput { pressKey(Key.DirectionCenter) }

        assertEquals(listOf(900L), resumedEpisodes)
        assertEquals(emptyList<Long>(), opened)
    }

    @Test
    fun okOnACardOpensIt() {
        setShellContent(IglooRailState.Loaded(continueMovies))

        continueCard(1).assertIsFocused()
        continueCard(1).performKeyInput { pressKey(Key.DirectionCenter) }

        assertEquals(listOf(movies[0].id), opened)
    }

    @Test
    fun dpadDownReachesTheAlbumsRailAndItKeepsItsOwnFocusMemory() {
        setShellContent(IglooRailState.Loaded(continueMovies))

        continueCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        latestCard(1).assertIsFocused()
        latestCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        showCard(40).assertIsFocused()
        showCard(40).performKeyInput { pressKey(Key.DirectionDown) }
        albumCard(11).assertIsFocused()

        albumCard(11).performKeyInput { pressKey(Key.DirectionRight) }
        albumCard(12).assertIsFocused()

        // A memory cross-wired to another rail would fall back to the first album instead.
        albumsState = IglooRailState.Loading
        composeRule.waitForIdle()
        albumsState = IglooRailState.Loaded(albums)
        composeRule.waitForIdle()
        albumCard(12).assertIsFocused()

        albumCard(12).performKeyInput { pressKey(Key.DirectionLeft) }
        albumCard(11).performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()
        composeRule.onNodeWithContentDescription("Home")
            .performKeyInput { pressKey(Key.DirectionRight) }
        continueCard(1).assertIsFocused()
    }

    @Test
    fun seeAllFollowsTheLastAlbumAndPinsTheRightEdge() {
        setShellContent(IglooRailState.Loaded(continueMovies))
        continueCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        latestCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        showCard(40).assertIsFocused()
        showCard(40).performKeyInput { pressKey(Key.DirectionDown) }
        albumCard(11).performKeyInput { pressKey(Key.DirectionRight) }
        albumCard(12).performKeyInput { pressKey(Key.DirectionRight) }
        albumCard(13).assertIsFocused()

        albumCard(13).performKeyInput { pressKey(Key.DirectionRight) }
        seeAll("albums").assertIsFocused()
        seeAll("albums").performKeyInput { pressKey(Key.DirectionRight) }

        seeAll("albums").assertIsFocused()
    }

    // §6.3
    @Test
    fun theLastCardOfARailLeavesTalkBackNothingToItsRight() {
        setShellContent(IglooRailState.Loaded(continueMovies))

        continueCard(3).requestFocus().assertAccessibilityBoundsReachTheEnd(composeRule)
        seeAll("movies").requestFocus().assertAccessibilityBoundsReachTheEnd(composeRule)
    }

    // §6.3
    @Test
    fun aRailWithoutCardsLeavesTalkBackNothingToItsRight() {
        setShellContent(IglooRailState.Loading)
        composeRule.onNodeWithContentDescription("Loading continue watching")
            .assertAccessibilityBoundsReachTheEnd(composeRule)

        continueState = IglooRailState.Loaded(emptyList())
        composeRule.onNodeWithContentDescription("Nothing in progress yet", substring = true)
            .assertAccessibilityBoundsReachTheEnd(composeRule)
    }

    @Test
    fun albumsRailRetryLeavesTheOtherRailsAlone() {
        setShellContent(
            initialContinue = IglooRailState.Loaded(continueMovies),
            initialAlbums = IglooRailState.Error("music scan in progress"),
        )

        composeRule.onNodeWithContentDescription("Retry loading Recently Added Albums")
            .performScrollTo()
            .performClick()

        assertEquals(1, albumRetries)
        assertEquals(0, showRetries)
        assertEquals(0, latestRetries)
        assertEquals(0, continueRetries)
    }

    @Test
    fun anEmptyMusicLibraryIsFocusableAndAnnounced() {
        setShellContent(
            initialContinue = IglooRailState.Loaded(continueMovies),
            initialAlbums = IglooRailState.Loaded(emptyList()),
        )

        // The empty rail must still be a landing site, or d-pad down would stop at the rail above.
        continueCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        latestCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        showCard(40).assertIsFocused()
        showCard(40).performKeyInput { pressKey(Key.DirectionDown) }

        composeRule.onNodeWithContentDescription(
            "Recently Added Albums. No albums in your library yet. Add a music folder on the server and run a scan.",
        ).assertIsFocused()
    }

    @Test
    fun albumCardsAnnounceTitleAndMusicianAndOpenTheirPage() {
        setShellContent(IglooRailState.Loaded(continueMovies))

        albumCard(11)
            .performScrollTo()
            .assertContentDescriptionEquals("Recently Added Albums. Help!, The Beatles")
            .assertHasClickAction()
            .requestFocus()
        albumCard(11).performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onAllNodesWithText("The Beatles").assertCountEquals(0)
        assertEquals(listOf(11L), albumsOpened)
        // The album id goes to its own callback: a movie with the same id must not open.
        assertEquals(emptyList<Long>(), opened)
    }

    @Test
    fun dpadDownReachesTheTheatersRailAndItKeepsItsOwnFocusMemory() {
        setShellContent(IglooRailState.Loaded(continueMovies))

        continueCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        latestCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        showCard(40).assertIsFocused()
        showCard(40).performKeyInput { pressKey(Key.DirectionDown) }
        albumCard(11).performKeyInput { pressKey(Key.DirectionDown) }
        theaterCard(21).assertIsFocused()

        theaterCard(21).performKeyInput { pressKey(Key.DirectionRight) }
        theaterCard(22).assertIsFocused()

        theatersState = IglooRailState.Loading
        composeRule.waitForIdle()
        theatersState = IglooRailState.Loaded(theaterMovies)
        composeRule.waitForIdle()
        theaterCard(22).assertIsFocused()
    }

    @Test
    fun theLastTheaterCardPinsTheRightEdge() {
        setShellContent(IglooRailState.Loaded(continueMovies))
        continueCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        latestCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        showCard(40).assertIsFocused()
        showCard(40).performKeyInput { pressKey(Key.DirectionDown) }
        albumCard(11).performKeyInput { pressKey(Key.DirectionDown) }
        theaterCard(21).performKeyInput { pressKey(Key.DirectionRight) }
        theaterCard(22).performKeyInput { pressKey(Key.DirectionRight) }
        theaterCard(23).assertIsFocused()

        theaterCard(23).performKeyInput { pressKey(Key.DirectionRight) }

        theaterCard(23).assertIsFocused()
    }

    @Test
    fun theatersRailRetryLeavesTheOtherRailsAlone() {
        setShellContent(
            initialContinue = IglooRailState.Loaded(continueMovies),
            initialTheaters = IglooRailState.Error("tmdb unavailable"),
        )

        composeRule.onNodeWithContentDescription("Retry loading Now Playing in Theaters")
            .performScrollTo()
            .performClick()

        assertEquals(1, theaterRetries)
        assertEquals(0, albumRetries)
        assertEquals(0, showRetries)
        assertEquals(0, latestRetries)
        assertEquals(0, continueRetries)
    }

    @Test
    fun noTheaterMoviesIsFocusableAndAnnounced() {
        setShellContent(
            initialContinue = IglooRailState.Loaded(continueMovies),
            initialTheaters = IglooRailState.Loaded(emptyList()),
        )

        continueCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        latestCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        showCard(40).assertIsFocused()
        showCard(40).performKeyInput { pressKey(Key.DirectionDown) }
        albumCard(11).performKeyInput { pressKey(Key.DirectionDown) }

        composeRule.onNodeWithContentDescription(
            "Now Playing in Theaters. No movies are playing in theaters right now. Check back later.",
        ).assertIsFocused()
    }

    @Test
    fun theaterCardsAnnounceTitleYearAndRatingAndOpenTheirPage() {
        setShellContent(IglooRailState.Loaded(continueMovies))

        // §11.4.2
        theaterCard(21)
            .performScrollTo()
            .assertContentDescriptionEquals("Now Playing in Theaters. Heat 2, 2026, Rated 7.9 out of 10")
            .assertHasClickAction()
            .requestFocus()
        theaterCard(21).performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onAllNodesWithText("Heat 2").assertCountEquals(0)
        assertEquals(listOf(21L), theatersOpened)
        // The TMDB id goes to its own callback: a library movie with the same id must not open.
        assertEquals(emptyList<Long>(), opened)
    }

    @Test
    fun anUnratedTheaterCardAnnouncesNoRating() {
        setShellContent(IglooRailState.Loaded(continueMovies))

        theaterCard(23)
            .performScrollTo()
            .assertContentDescriptionEquals("Now Playing in Theaters. Unrated")
    }

    @Test
    fun showsKeepFocusMemoryAcrossStateSwapsAndRespectBothHorizontalEdges() {
        setShellContent(IglooRailState.Loaded(continueMovies))
        continueCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        latestCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        showCard(40).assertIsFocused()
        showCard(40).performKeyInput { pressKey(Key.DirectionRight) }
        showCard(12).assertIsFocused()

        showsState = IglooRailState.Loading
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Loading recently added shows").assertIsFocused()
        showsState = IglooRailState.Loaded(shows)
        composeRule.waitForIdle()
        showCard(12).assertIsFocused()
        showCard(12).performKeyInput { pressKey(Key.DirectionRight) }
        showCard(7).performKeyInput { pressKey(Key.DirectionRight) }
        seeAll("shows").performKeyInput { pressKey(Key.DirectionRight) }
        seeAll("shows").assertIsFocused()
        seeAll("shows").performKeyInput { pressKey(Key.DirectionLeft) }
        showCard(7).assertIsFocused()
        showCard(7).performKeyInput { pressKey(Key.DirectionLeft) }
        showCard(12).performKeyInput { pressKey(Key.DirectionLeft) }
        showCard(40).performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()
        composeRule.onNodeWithContentDescription("Home")
            .performKeyInput { pressKey(Key.DirectionRight) }
        continueCard(1).assertIsFocused()
    }

    @Test
    fun showLoadingErrorEmptyAndLoadedStatesKeepAnAnchorWithoutStealingFocus() {
        setShellContent(
            initialContinue = IglooRailState.Loaded(continueMovies),
            initialShows = IglooRailState.Loading,
        )
        continueCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        latestCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithContentDescription("Loading recently added shows").assertIsFocused()

        showsState = IglooRailState.Error("shows scan in progress")
        composeRule.waitForIdle()
        val retry = composeRule.onNodeWithContentDescription("Retry loading Recently Added Shows")
        retry.assertIsFocused().performClick()
        assertEquals(1, showRetries)
        assertEquals(0, continueRetries)
        assertEquals(0, latestRetries)
        assertEquals(0, albumRetries)
        assertEquals(0, theaterRetries)

        showsState = IglooRailState.Loaded(emptyList())
        composeRule.waitForIdle()
        val empty = composeRule.onNodeWithContentDescription(
            "Recently Added Shows. No shows in your library yet. Add a shows folder on the server and run a scan.",
        )
        empty.assertIsFocused().assertHasNoClickAction()
        empty.performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNode(
            isFocused() and hasAnyAncestor(hasTestTag("rail_scroll_Recently Added Albums")),
        ).performKeyInput { pressKey(Key.DirectionUp) }
        empty.assertIsFocused()
        empty.performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()

        showsState = IglooRailState.Loaded(shows)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()
    }

    @Test
    fun showCardsSpeakNameAndOptionalYearAndOpenTheShow() {
        setShellContent(IglooRailState.Loaded(continueMovies))
        showCard(40).performScrollTo().requestFocus()
        showCard(40).assertIsFocused()
            .assertContentDescriptionEquals("Recently Added Shows. Severance, 2022")
            .assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        assertEquals("Open Severance", showCard(40).clickActionLabel())
        composeRule.onAllNodesWithText("Severance").assertCountEquals(0)
        composeRule.onAllNodesWithText("2022").assertCountEquals(0)
        assertShowCardInPlatformTree()
        showCard(40).performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(listOf(40L), showsOpened)
        assertEquals(emptyList<Long>(), opened)
        assertEquals(emptyList<Long>(), resumedEpisodes)
        assertEquals(emptyList<Long>(), albumsOpened)
        assertEquals(emptyList<Long>(), theatersOpened)
        // Focus is inside the rail and did not enter on this card: it speaks itself alone.
        showCard(7).assertContentDescriptionEquals("Untitled Show").assertHasClickAction()
    }

    private fun assertShowCardInPlatformTree() = assertPlatformTreeHolds(
        expected = listOf(Triple("Recently Added Shows. Severance, 2022", true, true)),
    ) { spoken -> spoken.contains("Severance") || spoken == "2022" }

    /** TalkBack reads the platform tree, not Compose semantics; allows for the export batch. */
    private fun assertPlatformTreeHolds(
        expected: List<Triple<String, Boolean, Boolean>>,
        matches: (String) -> Boolean,
    ) = composeRule.assertPlatformTree(expected) { root, into -> collectNodes(root, into, matches) }

    private fun collectNodes(
        node: AccessibilityNodeInfo,
        into: MutableList<Triple<String, Boolean, Boolean>>,
        matches: (String) -> Boolean,
    ) {
        val spoken = node.contentDescription?.toString() ?: node.text?.toString()
        if (spoken != null && matches(spoken)) {
            into += Triple(spoken, node.isClickable, node.isFocused)
        }
        for (i in 0 until node.childCount) node.getChild(i)?.let { collectNodes(it, into, matches) }
    }

    @Test
    fun theSectionIsSpokenOnEntryAndNotOnSidewaysMoves() {
        setShellContent(IglooRailState.Loaded(continueMovies))

        // §11.3.2: only the card focus entered on carries the rail's title.
        continueCard(1).assertIsFocused()
            .assertContentDescriptionEquals("Continue Watching. Heat, 1995, 2 hours and 7 minutes remaining")
        continueCard(2).assertContentDescriptionEquals("Arrival, 2016, 58 minutes remaining")

        continueCard(1).performKeyInput { pressKey(Key.DirectionRight) }
        continueCard(2).assertIsFocused()
            .assertContentDescriptionEquals("Arrival, 2016, 58 minutes remaining")
        assertPlatformTreeHolds(
            expected = listOf(Triple("Arrival, 2016, 58 minutes remaining", true, true)),
        ) { spoken -> spoken.contains("58 minutes remaining") }
        // The card just left keeps the description it was read with until TalkBack's cursor has
        // certainly moved on: a change before that is spoken as if the card were new.
        continueCard(1)
            .assertContentDescriptionEquals("Continue Watching. Heat, 1995, 2 hours and 7 minutes remaining")
        settleLeftCard()
        continueCard(1).assertContentDescriptionEquals("Heat, 1995, 2 hours and 7 minutes remaining")

        continueCard(2).performKeyInput { pressKey(Key.DirectionLeft) }
        continueCard(1).assertIsFocused()
            .assertContentDescriptionEquals("Heat, 1995, 2 hours and 7 minutes remaining")
        settleLeftCard()

        continueCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        latestCard(1).assertIsFocused()
            .assertContentDescriptionEquals("Recently Added Movies. Heat, 1995")
        continueCard(2).assertContentDescriptionEquals("Continue Watching. Arrival, 2016, 58 minutes remaining")
        continueCard(1).assertContentDescriptionEquals("Heat, 1995, 2 hours and 7 minutes remaining")
        settleLeftCard()
        continueCard(1)
            .assertContentDescriptionEquals("Continue Watching. Heat, 1995, 2 hours and 7 minutes remaining")

        latestCard(1).performKeyInput { pressKey(Key.DirectionUp) }
        continueCard(1).assertIsFocused()
            .assertContentDescriptionEquals("Continue Watching. Heat, 1995, 2 hours and 7 minutes remaining")
        settleLeftCard()
        latestCard(1).assertContentDescriptionEquals("Recently Added Movies. Heat, 1995")
    }

    // A rail below the fold is composed but off screen, so Compose would focus it unannounced.
    @Test
    fun underAScreenReaderAMoveIntoARailBelowTheFoldWaitsUntilItCanBeHeard() {
        setShellContent(IglooRailState.Loaded(continueMovies), spokenAccessibilityEnabled = true)
        continueCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.mainClock.advanceTimeBy(SECTION_MOVE_MS)
        latestCard(1).assertIsFocused()

        composeRule.mainClock.autoAdvance = false
        latestCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        latestCard(1).assertIsFocused()
        showCard(40).assertIsNotFocused()

        composeRule.mainClock.advanceTimeBy(SECTION_MOVE_MS)
        composeRule.mainClock.autoAdvance = true
        showCard(40).assertIsFocused()
            .assertContentDescriptionEquals("Recently Added Shows. Severance, 2022")
    }

    private fun settleLeftCard() {
        composeRule.mainClock.advanceTimeBy(ANNOUNCED_LINE_WAIT_MS + FRAME_MS)
        composeRule.waitForIdle()
    }

    @Test
    fun theSectionIsSpokenAgainWhenTheSpineHandsBackTheRememberedCard() {
        setShellContent(IglooRailState.Loaded(continueMovies))
        continueCard(1).performKeyInput { pressKey(Key.DirectionRight) }
        continueCard(2).assertIsFocused()
            .assertContentDescriptionEquals("Arrival, 2016, 58 minutes remaining")

        composeRule.pressBack()
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()
        settleLeftCard()
        composeRule.onNodeWithContentDescription("Home")
            .performKeyInput { pressKey(Key.DirectionRight) }

        continueCard(2).assertIsFocused()
            .assertContentDescriptionEquals("Continue Watching. Arrival, 2016, 58 minutes remaining")
    }

    @Test
    fun movieShowAlbumNavigationWorksInBothDirectionsAndRestoresShowMemory() {
        setShellContent(IglooRailState.Loaded(continueMovies))
        continueCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        latestCard(1).performKeyInput { pressKey(Key.DirectionDown) }
        showCard(40).performKeyInput { pressKey(Key.DirectionRight) }
        showCard(12).performKeyInput { pressKey(Key.DirectionDown) }
        albumCard(12).assertIsFocused()
        albumCard(12).performKeyInput { pressKey(Key.DirectionUp) }
        showCard(12).assertIsFocused()
        showCard(12).performKeyInput { pressKey(Key.DirectionUp) }
        latestCard(2).assertIsFocused()

        composeRule.openDestination(IglooDestination.Movies)
        composeRule.openDestination(IglooDestination.Home)
        showCard(12).performScrollTo().requestFocus()
        showsState = IglooRailState.Loading
        composeRule.waitForIdle()
        showsState = IglooRailState.Loaded(shows)
        composeRule.waitForIdle()
        showCard(12).assertIsFocused()
    }
}

/** One frame at the test clock's 60Hz: the wait starts after the swapped node's first frame. */
private const val FRAME_MS = 16L

/** Reveal scroll, snapshot wait, held focus and settle scroll: generous, so timing never flakes. */
private const val SECTION_MOVE_MS = 3_000L
