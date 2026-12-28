package com.igloo.blindpenguincoder.feature.auth

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.ReferenceTvPanel
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.UiScale
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.clickActionLabelled
import com.igloo.blindpenguincoder.core.ui.ANNOUNCED_FOCUS_WAIT_MS
import com.igloo.blindpenguincoder.data.model.ProfileSummary
import com.igloo.blindpenguincoder.isHeading
import com.igloo.blindpenguincoder.isPoliteLiveRegion
import com.igloo.blindpenguincoder.tvTestConfig
import com.igloo.blindpenguincoder.viewportBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// The stateless screen: the §11.1.2 budget at a fixed state, and the path a screen reader takes,
// which a full run cannot switch on (`UiAutomation` suppresses every accessibility service).
@RunWith(AndroidJUnit4::class)
class PinEntryContentTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var safeAreaVertical: Dp = Dp.Unspecified
    private var statusInset: Dp = Dp.Unspecified
    private var statusStyle = TextStyle.Default
    private lateinit var textMeasurer: TextMeasurer
    private var uiScale by mutableStateOf(UiScale.Standard)
    private var uiState by mutableStateOf(PinEntryUiState())

    private fun setScreen(spokenAccessibilityEnabled: Boolean) {
        composeRule.setContent {
            ReferenceTvPanel(uiScale = uiScale) {
                safeAreaVertical = IglooTheme.layout.safeAreaVertical
                statusInset = IglooTheme.spacing.md
                statusStyle = IglooTheme.typography.bodyMedium
                textMeasurer = rememberTextMeasurer()
                PinEntryContent(
                    profile = ProfileSummary(userId = 1, name = "Jose", avatarUrl = null, hasPin = true),
                    serverOrigin = "https://igloo.test",
                    uiState = uiState,
                    onDigit = { uiState = uiState.copy(enteredCount = uiState.enteredCount + 1) },
                    onDelete = { uiState = uiState.copy(enteredCount = uiState.enteredCount - 1) },
                    onClear = { uiState = uiState.copy(enteredCount = 0) },
                    onBack = {},
                    spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                )
            }
        }
        // The announced arrival, then the identity stop joining after it.
        composeRule.mainClock.advanceTimeBy(ANNOUNCED_FOCUS_WAIT_MS + HEADLINE_STOP_WAIT_MS + 100L)
        composeRule.waitForIdle()
    }

    private fun show(state: PinEntryUiState, scale: UiScale = uiScale) {
        composeRule.runOnUiThread {
            uiState = state
            uiScale = scale
        }
        composeRule.waitForIdle()
    }

    private fun key(label: String) = composeRule.onNodeWithContentDescription(label)

    private fun status() = composeRule.onNodeWithTag("pin_status")

    @Test
    fun theWholeFormFitsTheSafeAreaAtEveryScale() {
        setScreen(spokenAccessibilityEnabled = false)

        UiScale.entries.forEach { scale ->
            show(REJECTED, scale)
            val panel = composeRule.viewportBounds()
            val inset = with(composeRule.density) { safeAreaVertical.toPx() }
            val top = status().fetchSemanticsNode().boundsInRoot.top
            val bottom = key("Back to profiles").fetchSemanticsNode().boundsInRoot.bottom
            assertTrue(
                "at $scale the form $top..$bottom should sit inside ${panel.top + inset}..${panel.bottom - inset}",
                top >= panel.top + inset && bottom <= panel.bottom - inset,
            )
        }
    }

    @Test
    fun checkingAndARejectionLeaveEveryKeyWhereItWas() {
        setScreen(spokenAccessibilityEnabled = false)
        val resting = key("1").fetchSemanticsNode().boundsInRoot

        listOf(
            PinEntryUiState(enteredCount = PIN_LENGTH, isVerifying = true),
            REJECTED,
            REJECTED.copy(error = "$BACKEND_RATE_LIMIT. ".repeat(3)),
        ).forEach { state ->
            show(state)
            assertEquals("$state", resting, key("1").fetchSemanticsNode().boundsInRoot)
        }
    }

    @Test
    fun everyKnownWordingFitsTheStatusLineAtEveryScale() {
        setScreen(spokenAccessibilityEnabled = false)
        val wordings = listOf(AppError.Network, AppError.Timeout, AppError.TlsVerification, AppError.Unexpected(null))
            .map { it.toPinDisplayMessage() } + REJECTED.error!! + BACKEND_RATE_LIMIT

        UiScale.entries.forEach { scale ->
            show(PinEntryUiState(), scale)
            val inset = with(composeRule.density) { statusInset.toPx() }
            val room = status().fetchSemanticsNode().size.width - 2 * inset
            wordings.forEach { wording ->
                val width = textMeasurer.measure(wording, statusStyle, maxLines = 1).size.width
                assertTrue("at $scale \"$wording\" needs $width px of $room", width <= room)
            }
        }
    }

    @Test
    fun withoutAScreenReaderTheTextTakesNoFocus() {
        setScreen(spokenAccessibilityEnabled = false)

        key("1").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        key("1").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        key("1").assertIsFocused()
    }

    @Test
    fun aScreenReaderReachesTheIdentityAndReturnsToTheKeyItLeft() {
        setScreen(spokenAccessibilityEnabled = true)

        key("1").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        key("4").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithTag("pin_identity")
            .assertIsFocused()
            .assert(isHeading())
            .assertContentDescriptionEquals("Enter Jose's PIN. https://igloo.test")
            .performKeyInput { pressKey(Key.DirectionRight) }
        key("4").assertIsFocused()
    }

    @Test
    fun theFooterReachesTheIdentityForAScreenReader() {
        setScreen(spokenAccessibilityEnabled = true)

        repeat(4) { composeRule.onNodeWithTag("auth_surface").performKeyInput { pressKey(Key.DirectionDown) } }
        key("Back to profiles").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithTag("pin_identity").assertIsFocused()
    }

    // TalkBack's Select is the tree's click action, which the key relabels and must not replace.
    @Test
    fun aClickThroughTheAccessibilityTreePressesTheKey() {
        setScreen(spokenAccessibilityEnabled = true)

        key("7").assert(clickActionLabelled("enter 7")).performSemanticsAction(SemanticsActions.OnClick)
        key("Delete last digit").assert(clickActionLabelled("delete the last digit"))
        key("Clear PIN").assert(clickActionLabelled("clear the PIN"))
        key("Back to profiles").assert(clickActionLabelled("go back to the profiles"))

        status().assertContentDescriptionEquals("PIN, 1 of 4 digits entered")
    }

    // §6.3: TalkBack reads a live region as it appears and as focus comes and goes.
    @Test
    fun theProgressIsQuietUntilItChangesAndWhileItsStopIsRead() {
        setScreen(spokenAccessibilityEnabled = true)
        status().assert(NOT_LIVE)

        key("1").performKeyInput { pressKey(Key.DirectionCenter) }
        status()
            .assertContentDescriptionEquals("PIN, 1 of 4 digits entered")
            .assert(isPoliteLiveRegion())

        key("1").performKeyInput { pressKey(Key.DirectionUp) }
        status().assertIsFocused().assert(NOT_LIVE).performKeyInput { pressKey(Key.DirectionDown) }
        key("1").assertIsFocused()
        status().assert(NOT_LIVE)

        key("1").performKeyInput { pressKey(Key.DirectionCenter) }
        status()
            .assertContentDescriptionEquals("PIN, 2 of 4 digits entered")
            .assert(isPoliteLiveRegion())
    }
}

private val REJECTED = PinEntryUiState(error = "Incorrect PIN.", rejections = 1)
// `tooManyAttemptsMessage` in the backend's response_messages.go: the 429 a run of wrong PINs earns.
private const val BACKEND_RATE_LIMIT = "too many attempts, please try again later"
private val NOT_LIVE = SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion)
