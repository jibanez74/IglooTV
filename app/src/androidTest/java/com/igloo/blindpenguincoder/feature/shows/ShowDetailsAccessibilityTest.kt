package com.igloo.blindpenguincoder.feature.shows

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.assertAccessibilityBoundsReachTheEnd
import com.igloo.blindpenguincoder.clickActionLabel
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.resumeProgressUi
import com.igloo.blindpenguincoder.isHeading
import com.igloo.blindpenguincoder.isPoliteLiveRegion
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testSeason
import com.igloo.blindpenguincoder.testShowDetails
import com.igloo.blindpenguincoder.testPlayTarget
import com.igloo.blindpenguincoder.testShowDetailsState
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §11.4.3, §12
@RunWith(AndroidJUnit4::class)
class ShowDetailsAccessibilityTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var state by mutableStateOf(testShowDetailsState())
    private var retries = 0
    private var seasonRetries = 0
    private val selectedSeasons = mutableListOf<Long>()
    private val pressed = mutableListOf<Pair<Long, EpisodeLaunchSite>>()
    private val watchedSets = mutableListOf<Pair<Long, Boolean>>()

    private fun setContent(
        initial: ShowDetailsUiState = testShowDetailsState(),
        progressSyncError: String? = null,
        // Explicit, never the ambient default: the Shield test device runs TalkBack, and these
        // cases pin the semantics that exist with and without the reading-stop chain.
        spokenAccessibilityEnabled: Boolean = false,
    ) {
        state = initial
        retries = 0
        seasonRetries = 0
        selectedSeasons.clear()
        pressed.clear()
        watchedSets.clear()
        composeRule.setIglooContent {
            ShowDetailsScreen(
                state = state,
                actions = ShowDetailsActions(
                    onRetry = { retries += 1 },
                    onSelectSeason = { selectedSeasons += it },
                    onRetrySeason = { seasonRetries += 1 },
                    onSetEpisodeWatched = { id, watched -> watchedSets += id to watched },
                ),
                onPlayEpisode = { episodeId, site -> pressed += episodeId to site },
                playReturnRequester = remember { FocusRequester() },
                episodeReturnRequester = remember { FocusRequester() },
                progressSyncError = progressSyncError,
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
            )
        }
        composeRule.waitForIdle()
    }

    @Test
    fun thePaneAnnouncesTheShowOnceLoaded() {
        setContent(testShowDetailsState(details = DetailsState.Loading))

        val pane = composeRule.onNodeWithTag("show_details")
        pane.assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Show details"))

        state = testShowDetailsState()
        composeRule.waitForIdle()

        pane.assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Severance"))
    }

    @Test
    fun theLoadingStateAnnouncesItselfAndHoldsFocus() {
        setContent(testShowDetailsState(details = DetailsState.Loading))

        composeRule.onNodeWithContentDescription("Loading show details")
            .assertIsFocused()
            .assert(isPoliteLiveRegion())
    }

    @Test
    fun theErrorStateOffersAFocusedRetry() {
        setContent(testShowDetailsState(details = DetailsState.Error("The server took too long.")))

        val retry = composeRule.onNodeWithContentDescription("Retry loading show details")
        retry.assertIsFocused().assertHasClickAction()
        retry.performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(1, retries)
    }

    @Test
    fun theMetadataChipsAreOneAnnouncement() {
        setContent()

        composeRule
            .onNodeWithContentDescription(
                "Rated 8.4 out of 10, TV-MA, Returning Series, 2 seasons, 5 episodes, " +
                    "aired 2022 to 2025",
            )
            .assertExists()
        composeRule.onAllNodesWithText("TV-MA").assertCountEquals(0)
    }

    @Test
    fun theHeroActionNamesItsEpisodeAndOffersItsAction() {
        setContent()

        val play = composeRule.onNodeWithTag("details_play")
        play
            .assertIsFocused()
            .assertContentDescriptionEquals("Resume season 1, episode 2, Half Loop")
            .assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        assertEquals("Resume", play.clickActionLabel())

        play.performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(listOf(902L to EpisodeLaunchSite.Hero), pressed)
    }

    @Test
    fun onlyTheEpisodeActionAnnouncesRemainingTime() {
        val progress = resumeProgressUi(400.0, 3100.0)
        setContent(testShowDetailsState(playTarget = testPlayTarget.copy(progress = progress)))

        composeRule.onNodeWithTag("details_play")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, progress.resumeStateDescription))
        composeRule.onNodeWithTag("details_resume_caption")
            .assert(hasText("45m left"))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
    }

    @Test
    fun aPlaybackNoticeIsAPoliteLiveRegionUnderTheHero() {
        val notice = "Couldn't prepare playback: no connection."
        setContent(testShowDetailsState().copy(playbackNotice = notice))

        composeRule.onNodeWithTag("details_playback_notice")
            .assert(hasText(notice))
            .assert(isPoliteLiveRegion())
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Focused))
    }

    @Test
    fun theProgressRetryCardSpeaksPolitelyAndNamesItsAction() {
        setContent(progressSyncError = "Couldn't save playback progress: no connection.")

        composeRule
            .onAllNodesWithText("Couldn't save playback progress: no connection.", substring = true)
            .filterToOne(hasAnyAncestor(hasTestTag("details_progress_error")))
            .assert(isPoliteLiveRegion())
        composeRule.onNodeWithTag("details_progress_retry")
            .assertContentDescriptionEquals("Retry saving playback progress")
            .assertHasClickAction()
    }

    @Test
    fun theActionSlotHoldsAStubWhileItsSeasonLoadsAndNothingWhenItHasNothingToPlay() {
        setContent(testShowDetailsState(episodes = IglooRailState.Loading, playTarget = null))

        composeRule.onNodeWithTag("details_play").assertDoesNotExist()
        composeRule.onNodeWithTag("details_play_stub")
            .assertExists()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Focused))

        state = testShowDetailsState(episodes = IglooRailState.Loaded(emptyList()), playTarget = null)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("details_play").assertDoesNotExist()
        composeRule.onNodeWithTag("details_play_stub").assertDoesNotExist()
    }

    @Test
    fun seasonChipsAnnounceNameCountSelectionAndWhatPressingDoes() {
        setContent()

        val selected = composeRule.onNodeWithTag("show_season_1")
        selected
            .assertContentDescriptionEquals("Season 1, 3 episodes")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Selected"))
        assertEquals("Show Season 1", selected.clickActionLabel())

        val specials = composeRule.onNodeWithTag("show_season_0")
        specials
            .assertContentDescriptionEquals("Specials, 1 episode")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        assertEquals("Show Specials", specials.clickActionLabel())

        composeRule.onNodeWithTag("show_season_2").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(2L), selectedSeasons)
    }

    // §6.3: TalkBack for TV moves by geometry, so what it can find is what it can land on.
    @Test
    fun fromOutsideTheSeasonsAScreenReaderFindsOnlyTheSelectedOne() {
        setContent(spokenAccessibilityEnabled = true)
        val hidden = SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility)
        val selected = composeRule.onNodeWithTag("show_season_1").assert(!hidden)
        val other = composeRule.onNodeWithTag("show_season_2").assert(hidden)

        selected.requestFocus()

        other.assert(!hidden)
    }

    // §6.3
    @Test
    fun theLastSeasonChipLeavesTalkBackNothingToItsRight() {
        setContent()

        composeRule.onNodeWithTag("show_season_0")
            .requestFocus()
            .assertAccessibilityBoundsReachTheEnd(composeRule)
    }

    @Test
    fun aSingleSeasonShowHasNoChipRow() {
        setContent(
            testShowDetailsState(
                details = DetailsState.Loaded(testShowDetails(seasons = listOf(testSeason(1, 3)))),
            ),
        )

        composeRule.onNodeWithTag("show_season_row").assertDoesNotExist()
        composeRule.onNode(hasText("Seasons")).assertDoesNotExist()
        composeRule.onNode(hasText("Season 1") and isHeading()).assertExists()
    }

    @Test
    fun episodeCardsSpeakOneSentenceAndPlayOnPress() {
        setContent()

        val card = composeRule.onNodeWithTag("episode_card_902")
        card
            .assertContentDescriptionEquals(
                "Season 1. Episode 2, Half Loop. 57 minutes, aired February 17, 2022. " +
                    "45 minutes remaining. Half Loop, the episode",
            )
            .assertHasClickAction()
        assertEquals("Play 2. Half Loop", card.clickActionLabel())
        card.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(902L to EpisodeLaunchSite.EpisodesRail), pressed)
        composeRule.onNodeWithTag("episode_card_901")
            .assertContentDescriptionEquals(
                "Season 1. Episode 1, Good News About Hell. 57 minutes, aired February 17, 2022. " +
                    "Watched. Good News About Hell, the episode",
            )
        composeRule.onAllNodesWithText("2. Half Loop").assertCountEquals(0)
    }

    @Test
    fun aLoadingFailedOrEmptySeasonNamesItsSeason() {
        setContent(testShowDetailsState(episodes = IglooRailState.Loading, playTarget = null))
        composeRule.onNodeWithContentDescription("Loading Season 1").assertExists()

        state = testShowDetailsState(episodes = IglooRailState.Error("Couldn't load episodes."), playTarget = null)
        composeRule.waitForIdle()
        val retry = composeRule.onNodeWithContentDescription("Retry loading Season 1")
        retry.assertHasClickAction()
        retry.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, seasonRetries)

        state = testShowDetailsState(episodes = IglooRailState.Loaded(emptyList()), playTarget = null)
        composeRule.waitForIdle()
        composeRule.onNode(
            hasText("No episodes of Season 1 are in this library."),
            useUnmergedTree = true,
        ).assertExists()
    }

    @Test
    fun castCardsAnnounceNameCharacterAndEpisodesWithNoAction() {
        setContent()

        composeRule.onNodeWithTag("cast_card_101")
            .assertContentDescriptionEquals("Cast. Adam Scott, Mark Scout, 19 episodes")
            .assertHasNoClickAction()
    }

    @Test
    fun extraVideoCardsAnnounceNoActionOnTheShowPage() {
        setContent()

        composeRule.onNodeWithTag("extra_card_201")
            .assertContentDescriptionEquals("Extra Videos. Official Trailer, Trailer")
            .assertHasNoClickAction()
    }

    @Test
    fun theKeyCrewStopListsTheCreators() {
        setContent(spokenAccessibilityEnabled = true)

        composeRule.onNodeWithTag("details_key_crew_stop")
            .assertContentDescriptionEquals("Key Crew. Creator: Dan Erickson")
    }

    @Test
    fun aShowWithoutCreatorsHasNoKeyCrew() {
        setContent(
            testShowDetailsState(details = DetailsState.Loaded(testShowDetails(keyCrew = emptyList()))),
            spokenAccessibilityEnabled = true,
        )

        composeRule.onNode(hasText("Key Crew")).assertDoesNotExist()
        composeRule.onNodeWithTag("details_key_crew_stop").assertDoesNotExist()
    }

    @Test
    fun theAboutBlockIsOneNodeCarryingEveryRow() {
        setContent()

        composeRule.onNodeWithTag("details_about")
            .assertContentDescriptionEquals(
                "About Severance. Network: Apple TV+. Status: Returning Series. " +
                    "First aired: February 17, 2022",
            )
            .assertHasNoClickAction()
    }

    @Test
    fun theReadingStopsSpeakTheProseAScreenReaderCannotOtherwiseReach() {
        setContent(spokenAccessibilityEnabled = true)

        composeRule.onNodeWithTag("details_hero_info")
            .assertContentDescriptionEquals(
                "Severance. Please enjoy each fact equally. Rated 8.4 out of 10, TV-MA, " +
                    "Returning Series, 2 seasons, 5 episodes, aired 2022 to 2025. Drama, Mystery",
            )
        composeRule.onNodeWithTag("details_overview_stop")
            .assertContentDescriptionEquals(
                "Overview. Mark leads a team of office workers whose memories have been split.",
            )
    }

    @Test
    fun sectionTitlesAreHeadings() {
        setContent()

        listOf(
            "Severance",
            "Overview",
            "Seasons",
            "Season 1",
            "Key Crew",
            "Cast",
            "Extra Videos",
            // Sits above the focusable panel, whose cleared semantics would otherwise erase it.
            "About Severance",
        ).forEach { title -> composeRule.onNode(hasText(title) and isHeading()).assertExists() }
    }

    // §6.3: a live region on a focus target is re-read whenever focus comes or goes.
    @Test
    fun noLoadedNodeCarriesALiveRegion() {
        setContent(spokenAccessibilityEnabled = true)

        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
            .assertCountEquals(0)
    }

    // §11.4.1
    @Test
    fun theHeroStaysWholeWhenPlayTakesEntryFocus() {
        setContent()

        composeRule.onNodeWithTag("details_play").assertIsFocused()
        composeRule.onNodeWithTag("details_hero").assertTopPositionInRootIsEqualTo(0.dp)
    }

    private fun SemanticsNodeInteraction.customActionLabels(): List<String> =
        fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }

    private fun SemanticsNodeInteraction.performCustomAction(label: String) {
        val action = fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == label }
        composeRule.runOnUiThread { action.action() }
        composeRule.waitForIdle()
    }

    @Test
    fun episodeCardsOfferMarkWatchedAsACustomAction() {
        setContent()

        val unwatched = composeRule.onNodeWithTag("episode_card_902")
        val watched = composeRule.onNodeWithTag("episode_card_901")
        assertEquals(listOf("Mark watched"), unwatched.customActionLabels())
        assertEquals(listOf("Mark unwatched"), watched.customActionLabels())
        assertEquals("Play 2. Half Loop", unwatched.clickActionLabel())

        unwatched.performCustomAction("Mark watched")
        watched.performCustomAction("Mark unwatched")

        assertEquals(listOf(902L to true, 901L to false), watchedSets)
        assertTrue(pressed.isEmpty())
    }

    @Test
    fun theEpisodeMenuNamesItselfAndClearsThePageBehindIt() {
        setContent()
        val card = composeRule.onNodeWithTag("episode_card_903")
        card.requestFocus()

        card.performKeyInput { keyDown(Key.DirectionCenter) }
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("more_menu").fetchSemanticsNodes().isNotEmpty()
        }
        // The card has left the tree under the menu; the release lands on the focused row.
        composeRule.onRoot().performKeyInput { keyUp(Key.DirectionCenter) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("more_menu")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Episode options"))
        composeRule.onNodeWithTag("more_menu_item_0").assertIsFocused().assertContentDescriptionEquals("Mark watched")
        composeRule.onNodeWithTag("episode_card_903").assertDoesNotExist()
        composeRule.onNodeWithTag("show_details")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Severance"))

        composeRule.onNodeWithTag("more_menu_item_0").performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertEquals(listOf(903L to true), watchedSets)
        composeRule.onNodeWithTag("more_menu").assertDoesNotExist()
        composeRule.onNodeWithTag("episode_card_903").assertIsFocused()
        assertTrue(pressed.isEmpty())
    }

    @Test
    fun theWatchedNoticeSpeaksPolitelyUnderTheRail() {
        setContent(testShowDetailsState(watchedNotice = "Couldn't update watched status: Offline."))

        composeRule.onNodeWithTag("episode_watched_notice")
            .assert(isPoliteLiveRegion())
            .assert(hasText("Couldn't update watched status: Offline."))
    }
}
