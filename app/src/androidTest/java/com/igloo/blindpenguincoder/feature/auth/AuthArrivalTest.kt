package com.igloo.blindpenguincoder.feature.auth

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.ReferenceTvPanel
import com.igloo.blindpenguincoder.core.ui.ANNOUNCED_FOCUS_WAIT_MS
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.isHeading
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// The screens behind the gate read the real service state, which `UiAutomation` turns off, so the
// path a screen reader takes is tested on the surface they share.
@RunWith(AndroidJUnit4::class)
class AuthArrivalTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var busy by mutableStateOf(false)
    private var retryEnabled by mutableStateOf(true)
    private var signInEnabled by mutableStateOf(true)
    private var landings by mutableIntStateOf(0)

    private fun setScreen(canvas: AuthCanvas, spokenAccessibilityEnabled: Boolean) {
        composeRule.setContent {
            ReferenceTvPanel {
                val arrival = rememberAuthArrival(spokenAccessibilityEnabled)
                val target = remember { FocusRequester() }
                AuthSurface(
                    title = "Sign in to Igloo",
                    subtitle = "https://igloo.test",
                    arrival = arrival,
                    canvas = canvas,
                    busy = busy,
                ) {
                    IglooButton(text = "Retry", onClick = {}, enabled = !busy && retryEnabled)
                    IglooButton(
                        text = "Sign in",
                        onClick = {},
                        enabled = !busy && signInEnabled,
                        modifier = Modifier.focusRequester(target),
                    )
                    IglooButton(text = "Change server", onClick = {}, enabled = !busy)
                }
                LaunchedEffect(arrival, landings) { arrival.land(target) }
            }
        }
        composeRule.waitForIdle()
    }

    private fun waitForAnnouncement() = advance(ANNOUNCED_FOCUS_WAIT_MS + 100L)

    private fun waitForTheStop() = advance(ANNOUNCED_FOCUS_WAIT_MS + HEADLINE_STOP_WAIT_MS + 100L)

    private fun advance(millis: Long) {
        composeRule.mainClock.advanceTimeBy(millis)
        composeRule.waitForIdle()
    }

    private fun identity() = composeRule.onNodeWithContentDescription("Sign in to Igloo. https://igloo.test")

    private fun button(label: String) = composeRule.onNodeWithContentDescription(label)

    // TalkBack for TV sends its own first focus to the first target in the tree (§11.1).
    @Test
    fun theIdentityBlockBecomesAStopOnlyAfterTheControlHasFocus() {
        setScreen(AuthCanvas.Stacked, spokenAccessibilityEnabled = true)
        composeRule.onNodeWithTag("auth_surface").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Sign in to Igloo"),
        )

        waitForAnnouncement()
        button("Sign in").assertIsFocused()
        // TalkBack can take longer than the announcement did, and its cursor can land on text.
        waitForAnnouncement()
        identity().assertDoesNotExist()
        composeRule.onNodeWithText("Sign in to Igloo").assertDoesNotExist()

        waitForTheStop()
        button("Sign in").assertIsFocused()
        identity().assert(isHeading())
    }

    @Test
    fun theStackedIdentityHandsFocusBackDownToTheScreensAnchor() {
        setScreen(AuthCanvas.Stacked, spokenAccessibilityEnabled = true)
        waitForTheStop()

        button("Sign in").performKeyInput { pressKey(Key.DirectionUp) }
        button("Retry").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        identity().assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        button("Sign in").assertIsFocused()
    }

    // Every control is disabled, so the block is where the focus they lose would go.
    @Test
    fun theIdentityIsNoStopWhileTheScreenIsBusy() {
        setScreen(AuthCanvas.Split, spokenAccessibilityEnabled = true)
        waitForTheStop()
        identity().assertExists()

        busy = true
        composeRule.waitForIdle()
        identity().assertDoesNotExist()
    }

    @Test
    fun aLaterLandingLeavesTheControlTheUserIsOnUntilItIsDisabled() {
        setScreen(AuthCanvas.Stacked, spokenAccessibilityEnabled = true)
        waitForTheStop()
        button("Sign in").performKeyInput { pressKey(Key.DirectionUp) }

        landings++
        waitForTheStop()
        button("Retry").assertIsFocused()

        retryEnabled = false
        landings++
        composeRule.waitForIdle()
        button("Sign in").assertIsFocused()
    }

    // On a SHIELD TalkBack's own first focus came 92 ms after the landing. It is the same action as a
    // move with the remote.
    @Test
    fun theFirstLandingTakesFocusBackOnceFromAMoveRightAfterIt() {
        setScreen(AuthCanvas.Stacked, spokenAccessibilityEnabled = true)
        waitForAnnouncement()

        button("Retry").performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()
        button("Sign in").assertIsFocused()

        button("Retry").performSemanticsAction(SemanticsActions.RequestFocus)
        waitForTheStop()
        button("Retry").assertIsFocused()
    }

    // As on the picker: the pressed tile is disabled at once, and the user goes on to another control.
    @Test
    fun aMoveStaysTheUsersIfTheFirstControlCannotTakeFocusBack() {
        setScreen(AuthCanvas.Stacked, spokenAccessibilityEnabled = true)
        waitForAnnouncement()
        signInEnabled = false
        composeRule.waitForIdle()
        button("Retry").assertIsFocused()
        button("Change server").performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()

        signInEnabled = true
        landings++
        waitForTheStop()
        button("Change server").assertIsFocused()
    }

    @Test
    fun theFirstLandingLeavesALaterMoveAlone() {
        setScreen(AuthCanvas.Stacked, spokenAccessibilityEnabled = true)
        waitForAnnouncement()
        advance(FIRST_FOCUS_ANSWER_WAIT_MS)
        button("Sign in").assertIsFocused()

        button("Retry").performSemanticsAction(SemanticsActions.RequestFocus)
        waitForTheStop()
        button("Retry").assertIsFocused()
    }

    // As on the picker: the pressed tile is disabled, and its focus falls on a control nobody chose.
    @Test
    fun aLaterLandingTakesFocusBackFromWhereALostControlDroppedIt() {
        setScreen(AuthCanvas.Stacked, spokenAccessibilityEnabled = false)
        signInEnabled = false
        composeRule.waitForIdle()
        button("Retry").assertIsFocused()

        signInEnabled = true
        landings++
        composeRule.waitForIdle()
        button("Sign in").assertIsFocused()
    }

    @Test
    fun withoutAScreenReaderTheIdentityStaysText() {
        setScreen(AuthCanvas.Stacked, spokenAccessibilityEnabled = false)
        waitForTheStop()
        identity().assertDoesNotExist()
        composeRule.onNodeWithText("Sign in to Igloo").assertExists()
    }
}
