package com.igloo.blindpenguincoder.feature.movies

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestIglooApp
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.playback.youtube.FakeTrailerPlayerEngine
import com.igloo.blindpenguincoder.pressBack
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testHomeShows
import com.igloo.blindpenguincoder.testHomeState
import com.igloo.blindpenguincoder.testTheaterMovieDetails
import com.igloo.blindpenguincoder.testTheaterMovies
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §11.4.2
@RunWith(AndroidJUnit4::class)
class TheaterMovieDetailsTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var detailsState by mutableStateOf(MovieDetailsUiState())
    private val engines = mutableListOf<FakeTrailerPlayerEngine>()

    private fun setShellContent(
        movie: MovieDetailsUi = testTheaterMovieDetails(),
        // Explicit, never the ambient default: the Shield test device runs TalkBack.
        spokenAccessibilityEnabled: Boolean = false,
    ) {
        detailsState = MovieDetailsUiState()
        engines.clear()
        composeRule.setIglooContent {
            TestIglooApp(
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                home = testHomeState(inTheaters = testTheaterMovies, latestShows = testHomeShows),
                details = detailsState,
                // The trailer opens through the host's player callback, so this holds Retry alone.
                detailsActions = MovieDetailsActions.Theater(onRetry = {}),
                onTheaterMovieSelected = {
                    detailsState = MovieDetailsUiState(
                        openMovieId = it,
                        details = DetailsState.Loaded(movie),
                    )
                },
                onCloseDetails = {
                    detailsState = detailsState.copy(
                        openMovieId = null,
                        details = DetailsState.Loading,
                    )
                },
                trailerEngineFactory = { _, _ ->
                    FakeTrailerPlayerEngine().also { engines += it }
                },
            )
        }
        composeRule.waitForIdle()
    }

    /** The second card, so a restore that regressed to the rail's anchor would not pass. */
    private fun openFromTheatersRail() {
        composeRule.onNodeWithTag("theater_card_22").requestFocus()
        composeRule.onNodeWithTag("theater_card_22").assertIsFocused()
        composeRule.onNodeWithTag("theater_card_22")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
    }

    @Test
    fun aTheaterCardOpensThePageWithPlayTrailerFocused() {
        setShellContent()

        openFromTheatersRail()

        composeRule.onNodeWithTag("movie_details").assertExists()
        composeRule.onNodeWithTag("details_play_trailer").assertIsFocused()
        composeRule.onNodeWithTag("details_play").assertDoesNotExist()
        composeRule.onNodeWithTag("details_watched").assertDoesNotExist()
        composeRule.onNodeWithTag("details_like").assertDoesNotExist()
        composeRule.onNodeWithTag("details_resume_track").assertDoesNotExist()
    }

    @Test
    fun backRestoresTheTheaterCardThatOpenedThePage() {
        setShellContent()
        openFromTheatersRail()

        composeRule.pressBack()

        composeRule.onNodeWithTag("movie_details").assertDoesNotExist()
        composeRule.onNodeWithTag("theater_card_22").assertIsFocused()
    }

    @Test
    fun playTrailerOpensThePlayerAndClosingItComesBackToTheButton() {
        setShellContent()
        openFromTheatersRail()

        composeRule.onNodeWithTag("details_play_trailer")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("trailer_player").assertExists()
        assertEquals(1, engines.size)

        composeRule.pressBack()

        // The same video is on both, so the restore must name the control that led away.
        composeRule.onNodeWithTag("trailer_player").assertDoesNotExist()
        composeRule.onNodeWithTag("movie_details").assertExists()
        composeRule.onNodeWithTag("details_play_trailer").assertIsFocused()
    }

    @Test
    fun theVerticalChainRunsFromPlayTrailerIntoTheSectionsAndBack() {
        setShellContent()
        openFromTheatersRail()

        composeRule.onNodeWithTag("details_play_trailer")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("cast_card_101").assertIsFocused()

        composeRule.onNodeWithTag("cast_card_101")
            .performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("details_play_trailer").assertIsFocused()

        composeRule.onNodeWithTag("details_play_trailer")
            .performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("details_play_trailer").assertIsFocused()
        composeRule.onNodeWithTag("details_play_trailer")
            .performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithTag("details_play_trailer").assertIsFocused()
    }

    @Test
    fun withNoTrailerTheFirstSectionTakesTheEntryAnchor() {
        setShellContent(testTheaterMovieDetails(heroTrailer = null))

        openFromTheatersRail()

        composeRule.onNodeWithTag("details_play_trailer").assertDoesNotExist()
        composeRule.onNodeWithTag("cast_card_101").assertIsFocused()
        composeRule.onNodeWithTag("cast_card_101")
            .performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("cast_card_101").assertIsFocused()
    }

    @Test
    fun theAboutBlockAnnouncesTheTmdbStatusRow() {
        setShellContent()
        openFromTheatersRail()

        // The panel includes the heading for users who land directly on it.
        composeRule.onNodeWithTag("details_about")
            .performScrollTo()
            .assertContentDescriptionEquals(
                "About Heat 2. Production: Regency Enterprises. Status: Released. " +
                    "Original language: English. Budget: $60,000,000. Revenue: $187,436,818",
            )
    }

    @Test
    fun withNoTrailerAndAScreenReaderTheHeroProseTakesTheEntryAnchor() {
        setShellContent(
            testTheaterMovieDetails(heroTrailer = null),
            spokenAccessibilityEnabled = true,
        )

        openFromTheatersRail()

        composeRule.onNodeWithTag("details_play_trailer").assertDoesNotExist()
        val heroInfo = composeRule.onNodeWithTag("details_hero_info")
        heroInfo.assertIsFocused()
        heroInfo.performKeyInput { pressKey(Key.DirectionUp) }
        heroInfo.assertIsFocused()

        heroInfo.performKeyInput { pressKey(Key.DirectionDown) }
        val overview = composeRule.onNodeWithTag("details_overview_stop")
        overview.assertIsFocused()
        overview.performKeyInput { pressKey(Key.DirectionUp) }
        heroInfo.assertIsFocused()
    }

    // §11.4.1: TV bring-into-view parks focus 30% down, which scrolled the bottom-anchored hero's
    // top off screen on entry.
    @Test
    fun theHeroStaysWholeWhileItsActionHoldsFocus() {
        setShellContent()
        openFromTheatersRail()
        composeRule.onNodeWithTag("details_play_trailer").assertIsFocused()

        composeRule.onNodeWithTag("details_hero").assertTopPositionInRootIsEqualTo(0.dp)
        val artworkTop = composeRule.onNodeWithTag("details_hero_artwork").getUnclippedBoundsInRoot().top
        assertTrue("the poster should sit inside the safe area, not at $artworkTop", artworkTop > 0.dp)

        composeRule.onNodeWithTag("details_play_trailer").performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cast_card_101").assertIsFocused()
        val heroTop = composeRule.onNodeWithTag("details_hero").getUnclippedBoundsInRoot().top
        assertTrue("the cast rail should pivot the hero up, not leave it at $heroTop", heroTop < 0.dp)

        composeRule.onNodeWithTag("cast_card_101").performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("details_play_trailer").assertIsFocused()
        composeRule.onNodeWithTag("details_hero").assertTopPositionInRootIsEqualTo(0.dp)
    }
}
