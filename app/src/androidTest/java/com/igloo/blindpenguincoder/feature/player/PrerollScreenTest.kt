package com.igloo.blindpenguincoder.feature.player

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestLifecycleOwner
import com.igloo.blindpenguincoder.data.model.PrerollTrailer
import com.igloo.blindpenguincoder.moveTo
import com.igloo.blindpenguincoder.playback.youtube.FakeTrailerPlayerEngine
import com.igloo.blindpenguincoder.playback.youtube.TrailerPlayerEvent
import com.igloo.blindpenguincoder.playback.youtube.TrailerPlayerState
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §11.8.3
@RunWith(AndroidJUnit4::class)
class PrerollScreenTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private val engines = mutableListOf<FakeTrailerPlayerEngine>()
    private val keys = mutableListOf<String>()
    private var movieStarts = 0
    private var closes = 0
    private lateinit var lifecycleOwner: TestLifecycleOwner

    // Two entries with one video, as the server may send.
    private fun setContent() {
        lifecycleOwner = TestLifecycleOwner()
        lifecycleOwner.registry.currentState = Lifecycle.State.RESUMED
        composeRule.setIglooContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                PrerollScreen(
                    trailers = listOf(PrerollTrailer("Dune", "same"), PrerollTrailer("Alien", "same")),
                    onStartMovie = { movieStarts += 1 },
                    onClose = { closes += 1 },
                    engineFactory = { _, key ->
                        keys += key
                        FakeTrailerPlayerEngine().also { engines += it }
                    },
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun emit(vararg events: TrailerPlayerEvent) {
        events.forEach(engines.last()::emit)
        composeRule.waitForIdle()
    }

    private fun waitOutTheWatchdog() {
        composeRule.mainClock.autoAdvance = false
        composeRule.mainClock.advanceTimeBy(12_500)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
    }

    @Test
    fun trailersPlayInOrderThenTheMovieStarts() {
        setContent()
        val skip = composeRule.onNodeWithTag("preroll_skip")
        skip.assertIsFocused()
        composeRule.onNodeWithText("Dune").assertExists()
        composeRule.onNodeWithText("Trailer 1 of 2").assertExists()

        emit(PLAYING, ENDED)

        composeRule.onNodeWithText("Alien").assertExists()
        composeRule.onNodeWithText("Trailer 2 of 2").assertExists()
        skip.assertIsFocused()
        assertEquals(listOf("same", "same"), keys)
        assertTrue(engines.first().released)
        assertEquals(0, movieStarts)

        emit(PLAYING, ENDED)
        assertEquals(1, movieStarts)
        assertEquals(0, closes)
    }

    @Test
    fun onePressSkipsATrailerHoweverLongItHasPlayed() {
        setContent()
        emit(PLAYING)
        waitOutTheWatchdog()

        composeRule.onNodeWithTag("preroll_skip").performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Alien").assertExists()
        assertEquals(emptyList<String>(), engines.first().playbackCommands)
        assertEquals(0, movieStarts)
    }

    @Test
    fun startMovieIsOneStepFromSkipAndLeavesTheRest() {
        setContent()

        composeRule.onNodeWithTag("preroll_skip").performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("preroll_start_movie").assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionCenter) }

        assertEquals(1, movieStarts)
        assertEquals(1, engines.size)
    }

    @Test
    fun aTrailerThatFailsGivesWayToTheNext() {
        setContent()

        emit(TrailerPlayerEvent.Error(150))

        composeRule.onNodeWithText("Alien").assertExists()
        composeRule.onNodeWithTag("preroll_skip").assertIsFocused()
        assertEquals(0, movieStarts)
    }

    @Test
    fun aMissingWebViewStartsTheMovieAtOnce() {
        setContent()

        emit(TrailerPlayerEvent.Error(TrailerPlayerState.WEB_VIEW_UNAVAILABLE))

        assertEquals(1, movieStarts)
        assertEquals(1, engines.size)
    }

    @Test
    fun aTrailerStuckBufferingStartsTheMovie() {
        setContent()
        emit(TrailerPlayerEvent.Ready(120.0), PLAYING, TrailerPlayerEvent.StateChange(3))

        waitOutTheWatchdog()

        assertEquals(1, movieStarts)
    }

    @Test
    fun aPausedTrailerWaitsForTheViewer() {
        setContent()
        emit(PLAYING, TrailerPlayerEvent.StateChange(3))
        emit(TrailerPlayerEvent.StateChange(2))

        waitOutTheWatchdog()

        assertEquals(0, movieStarts)
        assertEquals(1, engines.size)
    }

    @Test
    fun playOnAPausedTrailerThatNeverAnswersStartsTheMovie() {
        setContent()
        emit(PLAYING, TrailerPlayerEvent.StateChange(2))

        composeRule.onNodeWithTag("preroll_skip")
            .performKeyInput { pressKey(Key.MediaPlayPause) }
        assertEquals(listOf("play"), engines.single().playbackCommands)
        waitOutTheWatchdog()

        assertEquals(1, movieStarts)
    }

    @Test
    fun onePressPlaysATrailerThatWasStillLoadingAtStandby() {
        setContent()
        lifecycleOwner.moveTo(composeRule, Lifecycle.State.CREATED)
        lifecycleOwner.moveTo(composeRule, Lifecycle.State.RESUMED)

        composeRule.onNodeWithTag("preroll_skip")
            .performKeyInput { pressKey(Key.MediaPlayPause) }

        assertEquals(listOf("play"), engines.single().playbackCommands)
    }

    @Test
    fun nothingStartsWhileTheTvIsInStandby() {
        setContent()
        lifecycleOwner.moveTo(composeRule, Lifecycle.State.CREATED)

        waitOutTheWatchdog()
        emit(TrailerPlayerEvent.Error(TrailerPlayerState.API_LOAD_TIMEOUT))
        assertEquals(0, movieStarts)

        lifecycleOwner.moveTo(composeRule, Lifecycle.State.RESUMED)
        assertEquals(1, movieStarts)
    }

    private companion object {
        val PLAYING = TrailerPlayerEvent.StateChange(1)
        val ENDED = TrailerPlayerEvent.StateChange(0)
    }
}
