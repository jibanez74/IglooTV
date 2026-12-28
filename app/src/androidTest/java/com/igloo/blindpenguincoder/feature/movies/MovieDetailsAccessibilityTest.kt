package com.igloo.blindpenguincoder.feature.movies

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.text.TextLayoutResult
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.clickActionLabel
import com.igloo.blindpenguincoder.core.ui.requestFocusSafely
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.isHeading
import com.igloo.blindpenguincoder.isPoliteLiveRegion
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testMovieDetails
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §12
@RunWith(AndroidJUnit4::class)
class MovieDetailsAccessibilityTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var state by mutableStateOf<DetailsState<MovieDetailsUi>>(
        DetailsState.Loaded(testMovieDetails()),
    )
    private var moreMenuOpen by mutableStateOf(false)
    private val moreRequester = FocusRequester()
    private var watchedToggles = 0
    private var likeToggles = 0
    private var retries = 0
    private var plays = 0
    private val playedExtras = mutableListOf<Long>()
    private val menuSelections = mutableListOf<String>()

    private fun setContent(
        initial: DetailsState<MovieDetailsUi> = DetailsState.Loaded(testMovieDetails()),
        mutationNotice: String? = null,
        isAdmin: Boolean = false,
        // Explicit, never the ambient default: the Shield test device runs TalkBack, and these
        // cases pin the semantics that exist with and without the reading-stop chain.
        spokenAccessibilityEnabled: Boolean = false,
    ) {
        state = initial
        moreMenuOpen = false
        watchedToggles = 0
        likeToggles = 0
        retries = 0
        plays = 0
        playedExtras.clear()
        menuSelections.clear()
        composeRule.setIglooContent {
            MovieDetailsScreen(
                state = state,
                mutationNotice = mutationNotice,
                actions = MovieDetailsActions.Library(
                    onToggleWatched = { watchedToggles += 1 },
                    onToggleLike = { likeToggles += 1 },
                    onSelectPlaybackMode = {},
                    onSelectAudioTrack = {},
                    onSelectSubtitle = {},
                    onRetry = { retries += 1 },
                ),
                isAdmin = isAdmin,
                onPlay = { plays += 1 },
                playReturnRequester = remember { FocusRequester() },
                onPlayVideo = { video, _ -> playedExtras += video.id },
                extrasReturnRequester = remember { FocusRequester() },
                heroTrailerReturnRequester = remember { FocusRequester() },
                moreMenuOpen = moreMenuOpen,
                onOpenMoreMenu = { moreMenuOpen = true },
                onDismissMoreMenu = {
                    moreMenuOpen = false
                    moreRequester.requestFocusSafely()
                },
                moreRequester = moreRequester,
                playbackSettingsOpen = false,
                onOpenPlaybackSettings = { menuSelections += "Playback Settings" },
                onDismissPlaybackSettings = {},
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
            )
        }
        composeRule.waitForIdle()
    }

    private fun openMenu() {
        composeRule.onNodeWithTag("details_more").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
    }

    @Test
    fun theMetadataChipsAreOneAnnouncement() {
        setContent()

        composeRule
            .onNodeWithContentDescription(
                "Rated 8.2 out of 10, R, 4K, HDR10, 5.1 surround sound, subtitles available, " +
                    "2 hours and 50 minutes, released December 15, 1995",
            )
            .assertExists()
        composeRule.onAllNodesWithText("4K").assertCountEquals(0)
    }

    @Test
    fun theWatchedToggleCarriesItsStateAndTheActionItWouldPerform() {
        setContent()

        // The label is the visible one: a constant "Watched" on a "Not watched" state contradicts.
        val watched = composeRule.onNodeWithTag("details_watched")
        watched
            .assertContentDescriptionEquals("Watch")
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Not watched"),
            )
            .assertHasClickAction()
        assertEquals(
            "Mark as watched",
            watched.clickActionLabel(),
        )

        state = DetailsState.Loaded(testMovieDetails(watched = true))
        composeRule.waitForIdle()

        watched
            .assertContentDescriptionEquals("Watched")
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "Marked as watched",
                ),
            )
        assertEquals(
            "Remove from watched",
            watched.clickActionLabel(),
        )
    }

    @Test
    fun theLikeToggleCarriesItsStateAndTheActionItWouldPerform() {
        setContent()

        val like = composeRule.onNodeWithTag("details_like")
        like.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Not liked"))

        state = DetailsState.Loaded(testMovieDetails(liked = true))
        composeRule.waitForIdle()

        like.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Liked"))
    }

    @Test
    fun likeHasNoActionUntilItsStatusIsKnown() {
        setContent(DetailsState.Loaded(testMovieDetails(liked = null)))

        val like = composeRule.onNodeWithTag("details_like")
        like
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled))
            .assertHasNoClickAction()

        state = DetailsState.Loaded(testMovieDetails(liked = false))
        composeRule.waitForIdle()

        like
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Disabled))
            .assertHasClickAction()
    }

    @Test
    fun mutationNoticeIsPoliteNonActionableAndDoesNotTakeFocus() {
        setContent(mutationNotice = "Couldn't update like status: backend refused it")

        composeRule.onNodeWithTag("details_mutation_notice")
            .assert(isPoliteLiveRegion())
            .assertHasNoClickAction()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Focused))
        composeRule.onNodeWithTag("details_play").assertIsFocused()
    }

    @Test
    fun castCardsAnnounceNameAndCharacterWithNoAction() {
        setContent()

        composeRule.onNodeWithTag("cast_card_101")
            .assertContentDescriptionEquals("Cast. Al Pacino, Vincent Hanna")
            .assertHasNoClickAction()
    }

    // Performing the announced action, not a synthetic click, proves label and behaviour agree.
    @Test
    fun extraVideoCardsAnnouncePlayAndPerformIt() {
        setContent()

        val card = composeRule.onNodeWithTag("extra_card_201")
        card
            .assertContentDescriptionEquals("Extra Videos. Official Trailer, Trailer")
            .assertHasClickAction()
        assertEquals("Play Official Trailer", card.clickActionLabel())

        card.performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(listOf(201L), playedExtras)
    }

    @Test
    fun theAboutBlockIsOneNodeCarryingEveryRow() {
        setContent()

        // The panel includes the heading for users who land directly on it.
        composeRule.onNodeWithTag("details_about")
            .assertContentDescriptionEquals(
                "About Heat. Production: Regency Enterprises. Original language: English. " +
                    "Budget: $60,000,000. Revenue: $187,436,818",
            )
            .assertHasNoClickAction()
    }

    @Test
    fun sectionTitlesAreHeadings() {
        setContent()

        composeRule.onNode(hasText("Overview") and isHeading()).assertExists()
        composeRule.onNode(hasText("Key Crew") and isHeading()).assertExists()
        composeRule.onNode(hasText("Cast") and isHeading()).assertExists()
        composeRule.onNode(hasText("Extra Videos") and isHeading()).assertExists()
        // Sits above the focusable panel, whose cleared semantics would otherwise erase it.
        composeRule.onNode(hasText("About Heat") and isHeading()).assertExists()
        composeRule.onNode(hasText("Heat") and isHeading()).assertExists()
    }

    @Test
    fun theOverviewIsClampedVisuallyButNotForTalkBack() {
        val long = "A ".repeat(400) + "end."
        setContent(
            DetailsState.Loaded(testMovieDetails().copy(overview = long)),
        )

        // The six-line clamp is visual only (§4.1), so a screen reader reaches the last sentence.
        composeRule.onNodeWithText(long).assertExists()
    }

    // Drawing creates no semantics nodes, so the fade's trigger is what a test can pin.
    @Test
    fun theOverviewFadeArmsOnlyWhenTheTextOverflows() {
        val long = "A ".repeat(400) + "end."
        setContent(DetailsState.Loaded(testMovieDetails().copy(overview = long)))

        assertTrue("six lines cannot hold this overview", overviewLayout(long).hasVisualOverflow)

        state = DetailsState.Loaded(testMovieDetails())
        composeRule.waitForIdle()

        val short = testMovieDetails().overview!!
        assertFalse("a fitting overview must not clamp", overviewLayout(short).hasVisualOverflow)
    }

    @Test
    fun theLoadingStateAnnouncesItselfAndHoldsFocus() {
        setContent(DetailsState.Loading)

        composeRule.onNodeWithContentDescription("Loading movie details")
            .assertIsFocused()
            .assert(isPoliteLiveRegion())
    }

    @Test
    fun theErrorStateOffersAFocusedRetry() {
        setContent(DetailsState.Error("Could not reach the server."))

        val retry = composeRule.onNodeWithContentDescription("Retry loading movie details")
        retry.assertIsFocused()
        composeRule.onNodeWithText("Could not reach the server.").assertExists()

        retry.performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(1, retries)
    }

    @Test
    fun theAnnouncedActionsPerformTheirWork() {
        setContent()

        composeRule.onNodeWithTag("details_play").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithTag("details_watched").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithTag("details_like").performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(1, plays)
        assertEquals(1, watchedToggles)
        assertEquals(1, likeToggles)
    }

    @Test
    fun theMoreTriggerAnnouncesMoreOptionsAsAButton() {
        setContent()

        val more = composeRule.onNodeWithTag("details_more")
        more
            .assertContentDescriptionEquals("More options")
            .assertHasClickAction()
        assertEquals("More options", more.clickActionLabel())
    }

    @Test
    fun theMenuCarriesAPaneTitleAndOneNodePerItem() {
        setContent()
        openMenu()

        composeRule.onNodeWithTag("more_menu")
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "More options"),
            )
        listOf("Playback Settings", "Watch Together", "Technical Details")
            .forEachIndexed { index, label ->
                val item = composeRule.onNodeWithTag("more_menu_item_$index")
                item.assertContentDescriptionEquals(label).assertHasClickAction()
                assertEquals(label, item.clickActionLabel())
            }
    }

    @Test
    fun theAnnouncedMenuActionPerformsItsWorkAndClosesTheMenu() {
        setContent()
        openMenu()

        composeRule.onNodeWithTag("more_menu_item_0")
            .performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(listOf("Playback Settings"), menuSelections)
        composeRule.onNodeWithTag("more_menu").assertDoesNotExist()
    }

    // A merely flagged node keeps TalkBack's focus on the More trigger: the menu's first row is
    // composed focused, so Compose emits no TYPE_VIEW_FOCUSED to move it.
    @Test
    fun theScreenBehindTheMenuLeavesTheSemanticsTree() {
        setContent()
        composeRule.onNodeWithTag("details_more").assertExists()

        openMenu()

        composeRule.onNodeWithTag("details_body").assertExists()
        composeRule.onNodeWithTag("details_more").assertDoesNotExist()
        composeRule.onNodeWithTag("details_play").assertDoesNotExist()
        composeRule.onNodeWithTag("more_menu_item_0").assertExists()
    }

    @Test
    fun theSeparatorIsSilent() {
        setContent(isAdmin = true)
        openMenu()

        // The hairline before Delete has no semantics of its own.
        composeRule.onNodeWithTag("more_menu_item_4")
            .assertContentDescriptionEquals("Delete Movie")
        composeRule
            .onAllNodes(
                hasAnyAncestor(hasTestTag("more_menu")) and
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription),
            )
            .assertCountEquals(5)
    }

    @Test
    fun theReadingStopsSpeakTheProseAScreenReaderCannotOtherwiseReach() {
        setContent(spokenAccessibilityEnabled = true)

        composeRule.onNodeWithTag("details_hero_info")
            .assertContentDescriptionEquals(
                "Heat. A Los Angeles crime saga. Rated 8.2 out of 10, R, 4K, HDR10, " +
                    "5.1 surround sound, subtitles available, 2 hours and 50 minutes, " +
                    "released December 15, 1995. Crime, Drama",
            )
            .assertHasNoClickAction()
        composeRule.onNodeWithTag("details_overview_stop")
            .assertContentDescriptionEquals(
                "Overview. Obsessive master thief Neil McCauley leads a top-notch crew.",
            )
            .assertHasNoClickAction()
        composeRule.onNodeWithTag("details_key_crew_stop")
            .assertContentDescriptionEquals("Key Crew. Director: Michael Mann")
            .assertHasNoClickAction()
    }

    @Test
    fun theSummaryTargetsPlayAndTheVisibleCaptionIsSilent() {
        setContent(spokenAccessibilityEnabled = true)

        val summary = composeRule.onNodeWithTag("details_hero_info").fetchSemanticsNode().boundsInRoot
        val play = composeRule.onNodeWithTag("details_play").fetchSemanticsNode().boundsInRoot
        val watch = composeRule.onNodeWithTag("details_watched").fetchSemanticsNode().boundsInRoot
        assertTrue(summary.bottom <= play.top)
        assertTrue(summary.center.x in play.left..play.right)
        assertTrue(summary.right < watch.left)
        composeRule.onNodeWithTag("details_resume_caption")
            .assert(hasText("2h 20m left"))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
    }

    @Test
    fun theReadingStopsStayOutOfTheTreeWithoutASpokenScreenReader() {
        setContent()

        composeRule.onNodeWithTag("details_hero_info").assertDoesNotExist()
        composeRule.onNodeWithTag("details_overview_stop").assertDoesNotExist()
        composeRule.onNodeWithTag("details_key_crew_stop").assertDoesNotExist()
    }

    @Test
    fun playCarriesItsExactResumeStateWhileThereIsProgress() {
        setContent()

        val play = composeRule.onNodeWithTag("details_play")
        play
            .assertContentDescriptionEquals("Play")
            .assertIsFocused()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "Resume from 1 hour, 3 minutes, and 17 seconds; " +
                        "2 hours and 20 minutes remaining",
                ),
            )
        assertEquals("Play", play.clickActionLabel())
        composeRule.onAllNodes(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                "Resume from 1 hour, 3 minutes, and 17 seconds; " +
                    "2 hours and 20 minutes remaining",
            ),
        ).assertCountEquals(1)

        play.performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(1, plays)

        state = DetailsState.Loaded(testMovieDetails(progress = null))
        composeRule.waitForIdle()

        play
            .assertContentDescriptionEquals("Play Heat")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        assertEquals("Play", play.clickActionLabel())
    }

    @Test
    fun theCompactRemainingTimeCaptionRendersUnderPlay() {
        setContent()

        composeRule.onNodeWithText("2h 20m left").assertExists()
    }

    @Test
    fun thePaneAnnouncesTheMovieOnceLoaded() {
        setContent(DetailsState.Loading)

        val pane = composeRule.onNodeWithTag("movie_details")
        pane.assert(
            SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Movie details"),
        )

        state = DetailsState.Loaded(testMovieDetails())
        composeRule.waitForIdle()

        pane.assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Heat"))
    }

    private fun overviewLayout(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(text)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(results)) }
        return results.first()
    }
}
