package com.igloo.blindpenguincoder.feature.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestIglooApp
import com.igloo.blindpenguincoder.feature.movies.MovieDetailsUiState
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.playback.youtube.FakeTrailerPlayerEngine
import com.igloo.blindpenguincoder.pressBack
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testHomeState
import com.igloo.blindpenguincoder.testMovieDetails
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §6.3, §11.8.1
@RunWith(AndroidJUnit4::class)
class TrailerOverlayFocusTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var detailsState by mutableStateOf(MovieDetailsUiState())
    private val engines = mutableListOf<FakeTrailerPlayerEngine>()

    private fun setShellContent() {
        detailsState = MovieDetailsUiState(
            openMovieId = 1,
            details = DetailsState.Loaded(testMovieDetails(id = 1)),
        )
        engines.clear()
        composeRule.setIglooContent {
            TestIglooApp(
                home = testHomeState(),
                details = detailsState,
                onMovieSelected = {},
                onTheaterMovieSelected = {},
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

    private fun openPlayerFromSecondExtraCard() {
        // Not the rail's first card, so a restore to the entry anchor would fail.
        composeRule.onNodeWithTag("extra_card_202").requestFocus()
        composeRule.onNodeWithTag("extra_card_202").assertIsFocused()
        composeRule.onNodeWithTag("extra_card_202")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
    }

    @Test
    fun clickingAnExtraCardOpensThePlayerOverlay() {
        setShellContent()

        openPlayerFromSecondExtraCard()

        composeRule.onNodeWithTag("trailer_player").assertExists()
        composeRule.onNodeWithTag("trailer_play_pause").assertIsFocused()
        assertEquals(1, engines.size)
    }

    @Test
    fun theDetailsOverlayLeavesTalkBackTraversalWhileThePlayerIsUp() {
        setShellContent()
        val detailsLayer = composeRule.onNodeWithTag("details_layer")
        detailsLayer.assert(
            SemanticsMatcher.keyNotDefined(SemanticsProperties.HideFromAccessibility),
        )

        openPlayerFromSecondExtraCard()

        // Hidden from traversal, but still in the tree — so the assertion is meaningful.
        detailsLayer.assert(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility),
        )
    }

    @Test
    fun backClosesThePlayerAndRestoresFocusToTheLaunchingExtraCard() {
        setShellContent()
        openPlayerFromSecondExtraCard()

        composeRule.pressBack()

        composeRule.onNodeWithTag("trailer_player").assertDoesNotExist()
        assertEquals(true, engines.single().released)
        composeRule.onNodeWithTag("movie_details").assertExists()
        composeRule.onNodeWithTag("extra_card_202").assertIsFocused()
    }
}
