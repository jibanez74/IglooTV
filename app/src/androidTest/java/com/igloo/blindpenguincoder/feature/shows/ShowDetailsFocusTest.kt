package com.igloo.blindpenguincoder.feature.shows

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestIglooApp
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.feature.home.HomeHeroState
import com.igloo.blindpenguincoder.feature.home.HomeUiState
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.inertShowDetailsActions
import com.igloo.blindpenguincoder.isHeading
import com.igloo.blindpenguincoder.pressBack
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testEpisode
import com.igloo.blindpenguincoder.testEpisodes
import com.igloo.blindpenguincoder.testHomeShows
import com.igloo.blindpenguincoder.testPlayTarget
import com.igloo.blindpenguincoder.testSeason
import com.igloo.blindpenguincoder.testSeasonTwoEpisodes
import com.igloo.blindpenguincoder.testShowDetails
import com.igloo.blindpenguincoder.testShowDetailsState
import com.igloo.blindpenguincoder.testShowHero
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §6.3, §11.4.3, §11.8
@RunWith(AndroidJUnit4::class)
class ShowDetailsFocusTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var showState by mutableStateOf(ShowDetailsUiState())
    private val opened = mutableListOf<Long>()
    private val watchedSets = mutableListOf<Pair<Long, Boolean>>()
    private val played = mutableListOf<Long>()
    private val selectedSeasons = mutableListOf<Long>()

    private var seasonOnSelect: (Long) -> IglooRailState<EpisodeUi> = { number ->
        when (number) {
            1L -> IglooRailState.Loaded(testEpisodes)
            2L -> IglooRailState.Loaded(testSeasonTwoEpisodes)
            else -> IglooRailState.Loaded(listOf(testEpisode(id = 921, number = 1, name = "Inside Lumon")))
        }
    }

    private fun setShellContent(
        initialShow: ShowDetailsUiState = ShowDetailsUiState(),
        hero: HomeHeroState = HomeHeroState.Hidden,
        // Explicit, never the ambient default: the Shield test device runs TalkBack, and this
        // suite pins the chain both with and without the reading stops.
        spokenAccessibilityEnabled: Boolean = false,
    ) {
        showState = initialShow
        opened.clear()
        watchedSets.clear()
        played.clear()
        selectedSeasons.clear()
        composeRule.setIglooContent {
            TestIglooApp(
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                home = HomeUiState(
                    hero = hero,
                    latestShows = IglooRailState.Loaded(testHomeShows),
                ),
                showDetails = showState,
                showDetailsActions = ShowDetailsActions(
                    onRetry = {},
                    onSelectSeason = { number ->
                        selectedSeasons += number
                        val episodes = seasonOnSelect(number)
                        showState = showState.copy(
                            selectedSeason = number,
                            episodes = episodes,
                            playTarget = if (episodes is IglooRailState.Loaded) {
                                PlayTargetUi(
                                    episodeId = episodes.items.first().id,
                                    label = "Play S$number E1",
                                    spokenLabel = "Play season $number, episode 1",
                                    actionLabel = "Play",
                                )
                            } else {
                                null
                            },
                        )
                    },
                    onRetrySeason = {},
                    onSetEpisodeWatched = { id, watched -> watchedSets += id to watched },
                ),
                onShowSelected = { id ->
                    opened += id
                    showState = testShowDetailsState(
                        details = DetailsState.Loaded(testShowDetails(id = id)),
                    )
                },
                onPlayShowEpisode = { played += it },
                onCloseDetails = { showState = ShowDetailsUiState() },
            )
        }
        composeRule.waitForIdle()
    }

    private fun node(tag: String) = composeRule.onNodeWithTag(tag)
    private fun play() = node("details_play")
    private fun chip(number: Long) = node("show_season_$number")
    private fun episode(id: Long) = node("episode_card_$id")

    private fun SemanticsNodeInteraction.press(key: Key): SemanticsNodeInteraction {
        performKeyInput { pressKey(key) }
        composeRule.waitForIdle()
        return this
    }

    private fun openShow(state: ShowDetailsUiState = testShowDetailsState()) =
        setShellContent(initialShow = state)

    @Test
    fun theRecentlyAddedShowsCardOpensTheShowAndBackRestoresIt() {
        setShellContent()
        val card = node("show_card_12")
        card.performScrollTo().requestFocus()
        card.press(Key.DirectionCenter)

        assertEquals(listOf(12L), opened)
        play().assertIsFocused()

        composeRule.pressBack()

        node("show_details").assertDoesNotExist()
        card.assertIsFocused()
    }

    @Test
    fun theHeroShowPageOpensTheShowAndBackReturnsToTheHero() {
        setShellContent(hero = HomeHeroState.Loaded(listOf(testShowHero)))
        val hero = node("home_hero")
        hero.assertIsFocused()

        hero.press(Key.DirectionCenter)

        assertEquals(listOf(testShowHero.id), opened)
        play().assertIsFocused()

        composeRule.pressBack()

        hero.assertIsFocused()
    }

    @Test
    fun theSkeletonAnchorHandsFocusToPlayWhenTheShowLoads() {
        setShellContent(ShowDetailsUiState(openShowId = 40, details = DetailsState.Loading))
        composeRule.onNodeWithContentDescription("Loading show details").assertIsFocused()

        showState = testShowDetailsState()
        composeRule.waitForIdle()

        play().assertIsFocused()
    }

    // The shell stays composed behind: an unpinned edge would walk focus onto a card nobody sees.
    @Test
    fun theLoadingAnchorAndTheErrorRetryNeverEscapeIntoTheShell() {
        setShellContent(ShowDetailsUiState(openShowId = 40, details = DetailsState.Loading))
        val anchor = composeRule.onNodeWithContentDescription("Loading show details")
        allDirections { anchor.press(it).assertIsFocused() }

        showState = ShowDetailsUiState(openShowId = 40, details = DetailsState.Error("Offline."))
        composeRule.waitForIdle()
        val retry = composeRule.onNodeWithContentDescription("Retry loading show details")
        retry.assertIsFocused()
        allDirections { retry.press(it).assertIsFocused() }
    }

    @Test
    fun downFromPlayWalksChipsEpisodesCastExtrasAboutAndStopsThenUpReturns() {
        openShow()
        play().assertIsFocused()

        play().press(Key.DirectionDown)
        chip(1).assertIsFocused()
        chip(1).press(Key.DirectionDown)
        episode(901).assertIsFocused()
        episode(901).press(Key.DirectionDown)
        node("cast_card_101").assertIsFocused()
        node("cast_card_101").press(Key.DirectionDown)
        node("extra_card_201").assertIsFocused()
        node("extra_card_201").press(Key.DirectionDown)
        node("details_about").assertIsFocused()
        node("details_about").press(Key.DirectionDown)
        node("details_about").assertIsFocused()

        node("details_about").press(Key.DirectionUp)
        node("extra_card_201").assertIsFocused()
        node("extra_card_201").press(Key.DirectionUp)
        node("cast_card_101").assertIsFocused()
        node("cast_card_101").press(Key.DirectionUp)
        episode(901).assertIsFocused()
        episode(901).press(Key.DirectionUp)
        chip(1).assertIsFocused()
        chip(1).press(Key.DirectionUp)
        play().assertIsFocused()
    }

    @Test
    fun playPinsEveryEdgeButDown() {
        openShow()
        listOf(Key.DirectionUp, Key.DirectionLeft, Key.DirectionRight).forEach { key ->
            play().press(key).assertIsFocused()
        }
    }

    @Test
    fun movingAcrossChipsChangesNothing() {
        openShow()
        play().press(Key.DirectionDown)

        chip(1).press(Key.DirectionRight)
        chip(2).assertIsFocused()
        chip(2).press(Key.DirectionRight)
        chip(0).assertIsFocused()
        chip(0).press(Key.DirectionRight)
        chip(0).assertIsFocused()

        assertEquals(emptyList<Long>(), selectedSeasons)
        episode(901).assertExists()
    }

    @Test
    fun pressingAChipLandsOnItsSeasonsFirstEpisode() {
        openShow()
        play().press(Key.DirectionDown)
        chip(1).press(Key.DirectionRight)

        chip(2).press(Key.DirectionCenter)

        assertEquals(listOf(2L), selectedSeasons)
        episode(911).assertIsFocused()
        node("episode_card_901").assertDoesNotExist()
    }

    @Test
    fun pressingAChipWhoseSeasonIsLoadingLandsOnTheSkeletonThenTheFirstCard() {
        seasonOnSelect = { IglooRailState.Loading }
        openShow()
        play().press(Key.DirectionDown)
        chip(1).press(Key.DirectionRight)

        chip(2).press(Key.DirectionCenter)

        composeRule.onNodeWithContentDescription("Loading Season 2").assertIsFocused()

        showState = showState.copy(episodes = IglooRailState.Loaded(testSeasonTwoEpisodes))
        composeRule.waitForIdle()

        episode(911).assertIsFocused()
    }

    @Test
    fun pressingTheSelectedChipMovesIntoTheRailWithoutReselecting() {
        openShow()
        play().press(Key.DirectionDown)

        chip(1).press(Key.DirectionCenter)

        assertEquals(emptyList<Long>(), selectedSeasons)
        episode(901).assertIsFocused()
    }

    @Test
    fun upFromTheRailReturnsToTheSelectedChip() {
        openShow(testShowDetailsState(selectedSeason = 2, episodes = IglooRailState.Loaded(testSeasonTwoEpisodes)))
        play().press(Key.DirectionDown)
        chip(2).assertIsFocused()
        chip(2).press(Key.DirectionDown)
        episode(911).press(Key.DirectionRight)
        episode(912).assertIsFocused()

        episode(912).press(Key.DirectionUp)

        chip(2).assertIsFocused()
    }

    @Test
    fun downFromAnyEpisodeReachesTheNextSection() {
        openShow()
        play().press(Key.DirectionDown)
        chip(1).press(Key.DirectionDown)
        episode(901).press(Key.DirectionRight)
        episode(902).press(Key.DirectionRight)
        episode(903).assertIsFocused()
        episode(903).press(Key.DirectionRight)
        episode(903).assertIsFocused()

        episode(903).press(Key.DirectionDown)

        node("cast_card_101").assertIsFocused()
    }

    @Test
    fun aSingleSeasonShowHasNoChipsAndTheRailFollowsPlay() {
        openShow(
            testShowDetailsState(
                details = DetailsState.Loaded(testShowDetails(seasons = listOf(testSeason(1, 3)))),
            ),
        )

        node("show_season_row").assertDoesNotExist()
        play().press(Key.DirectionDown)
        episode(901).assertIsFocused()
        episode(901).press(Key.DirectionUp)
        play().assertIsFocused()
    }

    // §11.4.2
    @Test
    fun aShowWithNoSeasonsHandsTheEntryAnchorToTheFirstSection() {
        openShow(
            testShowDetailsState(
                details = DetailsState.Loaded(testShowDetails(seasons = emptyList())),
                selectedSeason = null,
                episodes = IglooRailState.Loaded(emptyList()),
                playTarget = null,
            ),
        )

        play().assertDoesNotExist()
        node("cast_card_101").assertIsFocused()
        node("cast_card_101").press(Key.DirectionUp).assertIsFocused()
    }

    @Test
    fun aFailedSeasonsRetryIsReachableAndPinned() {
        openShow(
            testShowDetailsState(
                episodes = IglooRailState.Error("Couldn't load the episodes."),
                playTarget = null,
            ),
        )
        chip(1).assertIsFocused()

        chip(1).press(Key.DirectionDown)
        val retry = composeRule.onNodeWithContentDescription("Retry loading Season 1")
        retry.assertIsFocused()
        retry.press(Key.DirectionLeft).assertIsFocused()
        retry.press(Key.DirectionRight).assertIsFocused()
        retry.press(Key.DirectionDown)
        node("cast_card_101").assertIsFocused()
        node("cast_card_101").press(Key.DirectionUp)
        retry.assertIsFocused()
        retry.press(Key.DirectionUp)
        chip(1).assertIsFocused()
    }

    // Measured from the title to the Overview heading: focus leaving a disposed Play may scroll
    // the page, which moves both together.
    @Test
    fun theHeroDoesNotChangeHeightWhenTheSelectedSeasonRetargetsIt() {
        openShow()
        val title = composeRule.onNode(hasText("Severance") and isHeading())
        val overview = composeRule.onNode(hasText("Overview") and isHeading())
        fun heroSpan() = overview.getUnclippedBoundsInRoot().top.value -
            title.getUnclippedBoundsInRoot().top.value
        val before = heroSpan()

        showState = showState.copy(selectedSeason = 2, episodes = IglooRailState.Loading, playTarget = null)
        composeRule.waitForIdle()
        assertEquals(before, heroSpan(), 0.5f)

        showState = showState.copy(
            episodes = IglooRailState.Loaded(testSeasonTwoEpisodes),
            playTarget = PlayTargetUi(
                episodeId = 911,
                label = "Play S2 E1",
                spokenLabel = "Play season 2, episode 1, Hello, Ms. Cobel",
                actionLabel = "Play",
            ),
        )
        composeRule.waitForIdle()
        assertEquals(before, heroSpan(), 0.5f)

        showState = showState.copy(playTarget = testPlayTarget)
        composeRule.waitForIdle()
        assertEquals(before, heroSpan(), 0.5f)
    }

    // The skeleton giving way hands focus to the first focusable and TalkBack settles there, so
    // the summary is the entry on purpose.
    @Test
    fun underAScreenReaderThePageLandsOnTheHeroSummaryAndTheStopsJoinTheChain() {
        setShellContent(initialShow = testShowDetailsState(), spokenAccessibilityEnabled = true)
        val summary = node("details_hero_info")
        summary.assertIsFocused()
        summary.press(Key.DirectionUp).assertIsFocused()

        summary.press(Key.DirectionDown)
        play().assertIsFocused()
        play().press(Key.DirectionDown)
        settleSectionMove()
        node("details_overview_stop").assertIsFocused()
        node("details_overview_stop").press(Key.DirectionDown)
        settleSectionMove()
        chip(1).assertIsFocused()
        chip(1).press(Key.DirectionDown)
        settleSectionMove()
        episode(901).assertIsFocused()
        episode(901).press(Key.DirectionDown)
        settleSectionMove()
        node("details_key_crew_stop").assertIsFocused()
        node("details_key_crew_stop").press(Key.DirectionDown)
        settleSectionMove()
        node("cast_card_101").assertIsFocused()

        node("cast_card_101").press(Key.DirectionUp)
        settleSectionMove()
        node("details_key_crew_stop").assertIsFocused()
    }

    @Test
    fun underAScreenReaderAChipPressLandsOnItsFirstEpisode() {
        setShellContent(initialShow = testShowDetailsState(), spokenAccessibilityEnabled = true)
        chip(2).requestFocus()
        chip(2).press(Key.DirectionCenter)
        settleSectionMove()

        assertEquals(listOf(2L), selectedSeasons)
        episode(911).assertIsFocused()
    }

    @Test
    fun theShellLeavesTalkBackTraversalWhileTheOverlayIsOpen() {
        setShellContent()
        val shell = node("shell_content")
        shell.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.HideFromAccessibility))

        val card = node("show_card_12")
        card.performScrollTo().requestFocus()
        card.press(Key.DirectionCenter)

        shell.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
    }

    private fun setScreenContent(
        state: ShowDetailsUiState,
        progressSyncError: String,
        spokenAccessibilityEnabled: Boolean = false,
    ) {
        composeRule.setIglooContent {
            ShowDetailsScreen(
                state = state,
                actions = inertShowDetailsActions,
                onPlayEpisode = { _, _ -> },
                playReturnRequester = remember { FocusRequester() },
                episodeReturnRequester = remember { FocusRequester() },
                progressSyncError = progressSyncError,
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
            )
        }
        composeRule.waitForIdle()
    }

    @Test
    fun theProgressRetrySitsBetweenPlayAndTheChipsAndPinsItsSides() {
        setScreenContent(testShowDetailsState(), progressSyncError = SAVE_FAILED)
        play().assertIsFocused()

        play().press(Key.DirectionDown)
        val retry = node("details_progress_retry")
        retry.assertIsFocused()
        retry.press(Key.DirectionLeft).assertIsFocused()
        retry.press(Key.DirectionRight).assertIsFocused()
        retry.press(Key.DirectionDown)
        chip(1).assertIsFocused()
        chip(1).press(Key.DirectionUp)
        retry.assertIsFocused()
        retry.press(Key.DirectionUp)
        play().assertIsFocused()
    }

    @Test
    fun withoutPlayTheProgressRetryIsTheEntryAndTheTopOfTheChain() {
        setScreenContent(
            testShowDetailsState(episodes = IglooRailState.Loaded(emptyList()), playTarget = null),
            progressSyncError = SAVE_FAILED,
        )

        val retry = node("details_progress_retry")
        retry.assertIsFocused()
        retry.press(Key.DirectionUp).assertIsFocused()
        retry.press(Key.DirectionDown)
        chip(1).assertIsFocused()
    }

    @Test
    fun underAScreenReaderTheProgressRetryPrecedesTheOverviewStop() {
        setScreenContent(
            testShowDetailsState(),
            progressSyncError = SAVE_FAILED,
            spokenAccessibilityEnabled = true,
        )
        node("details_hero_info").assertIsFocused()

        node("details_hero_info").press(Key.DirectionDown)
        play().assertIsFocused()
        play().press(Key.DirectionDown)
        settleSectionMove()
        node("details_progress_retry").assertIsFocused()
        node("details_progress_retry").press(Key.DirectionDown)
        settleSectionMove()
        node("details_overview_stop").assertIsFocused()
        node("details_overview_stop").press(Key.DirectionUp)
        settleSectionMove()
        node("details_progress_retry").assertIsFocused()
    }

    private fun allDirections(check: (Key) -> Unit) =
        listOf(Key.DirectionLeft, Key.DirectionDown, Key.DirectionUp, Key.DirectionRight)
            .forEach(check)

    private fun settleSectionMove() {
        composeRule.mainClock.advanceTimeBy(SECTION_MOVE_MS)
        composeRule.waitForIdle()
    }

    // Foundation's long-press timer runs on real time, so the menu is awaited. The release goes
    // through the root (the card left the tree) and must not click the focused menu row.
    private fun SemanticsNodeInteraction.hold() {
        performKeyInput { keyDown(Key.DirectionCenter) }
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("more_menu").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onRoot().performKeyInput { keyUp(Key.DirectionCenter) }
        composeRule.waitForIdle()
    }

    private fun menuRow() = node("more_menu_item_0")

    @Test
    fun holdingCenterOnAnEpisodeOpensItsMenuOnMarkWatchedAndDoesNotPlay() {
        openShow()
        episode(903).requestFocus()

        episode(903).hold()

        menuRow().assertIsFocused()
        menuRow().assertContentDescriptionEquals("Mark watched")
        assertTrue(played.isEmpty())
        assertTrue(watchedSets.isEmpty())
    }

    @Test
    fun aShortPressOnAnEpisodeStillPlaysIt() {
        openShow()
        episode(903).requestFocus()

        episode(903).press(Key.DirectionCenter)

        assertEquals(listOf(903L), played)
        node("more_menu").assertDoesNotExist()
    }

    @Test
    fun theEpisodeMenuTrapsEveryDpadDirection() {
        openShow()
        episode(903).requestFocus()
        episode(903).hold()

        allDirections { menuRow().press(it).assertIsFocused() }
    }

    @Test
    fun backClosesTheEpisodeMenuAloneAndRestoresFocusToTheCard() {
        openShow()
        episode(903).requestFocus()
        episode(903).hold()

        composeRule.pressBack()

        node("more_menu").assertDoesNotExist()
        node("show_details").assertExists()
        episode(903).assertIsFocused()
        assertTrue(watchedSets.isEmpty())
    }

    @Test
    fun selectingMarkWatchedClosesTheMenuAndRestoresFocusToTheCard() {
        openShow()
        episode(903).requestFocus()
        episode(903).hold()

        menuRow().press(Key.DirectionCenter)

        assertEquals(listOf(903L to true), watchedSets)
        node("more_menu").assertDoesNotExist()
        episode(903).assertIsFocused()
        assertTrue(played.isEmpty())
    }

    @Test
    fun aWatchedCardOffersMarkUnwatched() {
        openShow()
        episode(901).requestFocus()

        episode(901).hold()

        menuRow().assertContentDescriptionEquals("Mark unwatched")
        menuRow().press(Key.DirectionCenter)
        assertEquals(listOf(901L to false), watchedSets)
    }

    private fun land(seasonNumber: Long, episodeId: Long, site: EpisodeLaunchSite, sequence: Int = 1) =
        EpisodeLanding(seasonNumber, episodeId, site, sequence)

    private val seasonTwoTarget = PlayTargetUi(
        episodeId = 911,
        label = "Play S2 E1",
        spokenLabel = "Play season 2, episode 1, Hello, Ms. Cobel",
        actionLabel = "Play",
    )

    @Test
    fun aLandingOnTheShownSeasonMovesFocusToTheLandedCard() {
        openShow()
        play().assertIsFocused()

        composeRule.runOnIdle { showState = showState.copy(landing = land(1, 903, EpisodeLaunchSite.EpisodesRail)) }
        composeRule.waitForIdle()

        episode(903).assertIsFocused()
    }

    @Test
    fun aLandingOnAnotherSeasonSelectsItsChipAndLandsOnItsCard() {
        openShow()

        composeRule.runOnIdle {
            showState = showState.copy(
                selectedSeason = 2,
                episodes = IglooRailState.Loaded(testSeasonTwoEpisodes),
                playTarget = seasonTwoTarget,
                landing = land(2, 912, EpisodeLaunchSite.EpisodesRail),
            )
        }
        composeRule.waitForIdle()

        episode(912).assertIsFocused()
        chip(2).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Selected"))
        node("episode_card_901").assertDoesNotExist()
    }

    @Test
    fun aLandingOnASeasonStillLoadingHoldsTheSkeletonThenLandsOnTheCard() {
        openShow()

        composeRule.runOnIdle {
            showState = showState.copy(
                selectedSeason = 2,
                episodes = IglooRailState.Loading,
                playTarget = null,
                landing = land(2, 912, EpisodeLaunchSite.EpisodesRail),
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Loading Season 2").assertExists()
        node("episode_card_912").assertDoesNotExist()

        composeRule.runOnIdle {
            showState = showState.copy(
                episodes = IglooRailState.Loaded(testSeasonTwoEpisodes),
                playTarget = seasonTwoTarget,
            )
        }
        composeRule.waitForIdle()

        episode(912).assertIsFocused()
    }

    @Test
    fun aHeroLandingKeepsPlayAndRelabelsIt() {
        openShow()
        play().assertIsFocused()

        composeRule.runOnIdle {
            showState = showState.copy(
                playTarget = PlayTargetUi(
                    episodeId = 903,
                    label = "Play S1 E3",
                    spokenLabel = "Play season 1, episode 3, In Perpetuity",
                    actionLabel = "Play",
                ),
                landing = land(1, 902, EpisodeLaunchSite.Hero),
            )
        }
        composeRule.waitForIdle()

        play().assertIsFocused()
        play().assertContentDescriptionEquals("Play season 1, episode 3, In Perpetuity")
    }

    @Test
    fun aHeroLandingOnALoadingSeasonReturnsFocusToPlayWhenItLands() {
        openShow()

        composeRule.runOnIdle {
            showState = showState.copy(
                selectedSeason = 2,
                episodes = IglooRailState.Loading,
                playTarget = null,
                landing = land(2, 911, EpisodeLaunchSite.Hero),
            )
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            showState = showState.copy(
                episodes = IglooRailState.Loaded(testSeasonTwoEpisodes),
                playTarget = seasonTwoTarget,
            )
        }
        composeRule.waitForIdle()

        play().assertIsFocused()
        play().assertContentDescriptionEquals("Play season 2, episode 1, Hello, Ms. Cobel")
    }

    @Test
    fun aLandingOnAnEpisodeTheSeasonNoLongerListsLandsOnItsFirstCard() {
        openShow()

        composeRule.runOnIdle { showState = showState.copy(landing = land(1, 999, EpisodeLaunchSite.EpisodesRail)) }
        composeRule.waitForIdle()

        episode(901).assertIsFocused()
    }

    @Test
    fun aSecondLandingOnTheSameEpisodeLandsAgain() {
        openShow()
        composeRule.runOnIdle { showState = showState.copy(landing = land(1, 903, EpisodeLaunchSite.EpisodesRail)) }
        composeRule.waitForIdle()
        episode(903).assertIsFocused()
        play().requestFocus()
        play().assertIsFocused()

        composeRule.runOnIdle {
            showState = showState.copy(landing = land(1, 903, EpisodeLaunchSite.EpisodesRail, sequence = 2))
        }
        composeRule.waitForIdle()

        episode(903).assertIsFocused()
    }

    @Test
    fun aLandingOnAnotherSeasonIsHeardThroughTheSectionMoveUnderAScreenReader() {
        setShellContent(initialShow = testShowDetailsState(), spokenAccessibilityEnabled = true)

        composeRule.runOnIdle {
            showState = showState.copy(
                selectedSeason = 2,
                episodes = IglooRailState.Loaded(testSeasonTwoEpisodes),
                playTarget = seasonTwoTarget,
                landing = land(2, 912, EpisodeLaunchSite.EpisodesRail),
            )
        }
        composeRule.waitUntil(timeoutMillis = SECTION_MOVE_MS) {
            composeRule.onAllNodesWithTag("episode_card_912").fetchSemanticsNodes()
                .any { it.config.getOrNull(SemanticsProperties.Focused) == true }
        }

        episode(912).assertIsFocused()
    }
}

private const val SECTION_MOVE_MS = 3_000L
private const val SAVE_FAILED = "Couldn't save playback progress: no connection."
