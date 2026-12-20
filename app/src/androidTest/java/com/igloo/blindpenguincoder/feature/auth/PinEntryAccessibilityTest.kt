package com.igloo.blindpenguincoder.feature.auth

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.LocalApiServer
import com.igloo.blindpenguincoder.MainActivity
import com.igloo.blindpenguincoder.awaitScreen
import com.igloo.blindpenguincoder.feature.boot.SPLASH_LABEL
import com.igloo.blindpenguincoder.isPoliteLiveRegion
import com.igloo.blindpenguincoder.seedPinProtectedProfile
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Whether there is a PIN is the server's answer (§11.1.2), hence the canned local API.
@RunWith(AndroidJUnit4::class)
class PinEntryAccessibilityTest {

    @get:Rule
    val composeRule = createEmptyComposeRule(tvTestConfig)

    private val server = LocalApiServer(hasPin = true)

    @After
    fun tearDown() = server.close()

    @Test
    fun theGateOpensOnTheKeypadWithAnEmptyIndicator() {
        seedPinProtectedProfile(server.apiBaseUrl)

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Enter Jose's PIN")
            composeRule.onNodeWithText("Enter Jose's PIN").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("1").assertIsFocused()
            composeRule
                .onNodeWithContentDescription("PIN, 0 of 4 digits entered")
                .assertIsDisplayed()
            composeRule.onNodeWithTag("auth_surface").assert(
                SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Enter Jose's PIN"),
            )
        }
    }

    @Test
    fun theIndicatorAnnouncesProgressPolitelyWithoutTheDigits() {
        seedPinProtectedProfile(server.apiBaseUrl)

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Enter Jose's PIN")
            composeRule.onNodeWithContentDescription("7").performClick()
            composeRule.onNodeWithContentDescription("7").performClick()

            composeRule
                .onNodeWithContentDescription("PIN, 2 of 4 digits entered")
                .assert(isPoliteLiveRegion())
        }
    }

    @Test
    fun noEnteredDigitEverReachesTheAccessibilityTree() {
        seedPinProtectedProfile(server.apiBaseUrl)

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Enter Jose's PIN")
            // 8 and 9 are not on any key label used here, so finding them would mean the
            // entered PIN leaked into the tree.
            composeRule.onNodeWithContentDescription("8").performClick()
            composeRule.onNodeWithContentDescription("9").performClick()

            val tree = composeRule.onRoot().printToString(maxDepth = Int.MAX_VALUE)
            // Spoken text only: printToString's node ids and geometry could match "89" by chance.
            val spoken = tree.lineSequence()
                .filter { it.contains("Text = ") || it.contains("ContentDescription = ") }
                .joinToString("\n")
                // The screen legitimately shows the server address, whose random port can
                // contain any digit pair — mask it so the scan only sees potential PIN leaks.
                .replace(server.apiBaseUrl.removeSuffix("/api"), "<server>")
            assertFalse(
                "The entered PIN leaked into the semantics tree:\n$spoken",
                spoken.contains("89") || spoken.contains("PIN: 8"),
            )
            composeRule
                .onNodeWithContentDescription("PIN, 2 of 4 digits entered")
                .assertIsDisplayed()
        }
    }

    @Test
    fun deleteRemovesTheLastDigitOnly() {
        seedPinProtectedProfile(server.apiBaseUrl)

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Enter Jose's PIN")
            composeRule.onNodeWithContentDescription("1").performClick()
            composeRule.onNodeWithContentDescription("2").performClick()

            composeRule.onNodeWithContentDescription("Delete last digit").performClick()

            composeRule
                .onNodeWithContentDescription("PIN, 1 of 4 digits entered")
                .assertIsDisplayed()
        }
    }

    @Test
    fun clearEmptiesTheIndicator() {
        seedPinProtectedProfile(server.apiBaseUrl)

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Enter Jose's PIN")
            repeat(3) { composeRule.onNodeWithContentDescription("1").performClick() }

            composeRule.onNodeWithContentDescription("Clear PIN").performClick()

            composeRule
                .onNodeWithContentDescription("PIN, 0 of 4 digits entered")
                .assertIsDisplayed()
        }
    }

    // On the canvas, so the footer is the case that proves no key has to hold focus.
    @Test
    fun aKeyboardTypesAndDeletesFromAnyControl() {
        seedPinProtectedProfile(server.apiBaseUrl)

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Enter Jose's PIN")
            composeRule.onNodeWithContentDescription("Back to profiles").requestFocus()
            composeRule.onNodeWithContentDescription("Back to profiles").assertIsFocused()
                .performKeyInput {
                    pressKey(Key.Seven)
                    pressKey(Key.Three)
                    pressKey(Key.Backspace)
                }

            composeRule
                .onNodeWithContentDescription("PIN, 1 of 4 digits entered")
                .assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Back to profiles").assertIsFocused()
        }
    }

    @Test
    fun theKeypadIsTraversedRowMajorAndExitsToTheFooter() {
        seedPinProtectedProfile(server.apiBaseUrl)

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Enter Jose's PIN")
            composeRule.onNodeWithContentDescription("1").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionRight) }
            composeRule.onNodeWithContentDescription("2").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionRight) }
            composeRule.onNodeWithContentDescription("3").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionDown) }
            composeRule.onNodeWithContentDescription("6").assertIsFocused()
        }
    }

    @Test
    fun theLastRowLeadsToBackToProfiles() {
        seedPinProtectedProfile(server.apiBaseUrl)

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Enter Jose's PIN")

            composeRule.onNodeWithContentDescription("1").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionDown) }
            composeRule.onNodeWithContentDescription("4").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionDown) }
            composeRule.onNodeWithContentDescription("7").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionDown) }
            composeRule.onNodeWithContentDescription("Delete last digit").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionDown) }

            composeRule.onNodeWithContentDescription("Back to profiles").assertIsFocused()
        }
    }

    // A full grid: every direction has one answer, and an outer edge holds focus where it is.
    @Test
    fun everyColumnHasFourRowsAndTheOuterEdgesHoldFocus() {
        seedPinProtectedProfile(server.apiBaseUrl)

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Enter Jose's PIN")

            composeRule.onNodeWithContentDescription("1").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionUp) }
            composeRule.onNodeWithContentDescription("1").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionLeft) }
            composeRule.onNodeWithContentDescription("1").assertIsFocused()
                .performKeyInput {
                    pressKey(Key.DirectionRight)
                    pressKey(Key.DirectionRight)
                    pressKey(Key.DirectionRight)
                }
            composeRule.onNodeWithContentDescription("3").assertIsFocused()
                .performKeyInput {
                    pressKey(Key.DirectionDown)
                    pressKey(Key.DirectionDown)
                    pressKey(Key.DirectionDown)
                }
            composeRule.onNodeWithContentDescription("Clear PIN").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionUp) }
            composeRule.onNodeWithContentDescription("9").assertIsFocused()
                .performKeyInput {
                    pressKey(Key.DirectionDown)
                    pressKey(Key.DirectionDown)
                }
            composeRule.onNodeWithContentDescription("Back to profiles").assertIsFocused()
                .performKeyInput {
                    pressKey(Key.DirectionLeft)
                    pressKey(Key.DirectionRight)
                    pressKey(Key.DirectionDown)
                }
            composeRule.onNodeWithContentDescription("Back to profiles").assertIsFocused()
        }
    }

    // Inert, not disabled: a key that left the focus system took the ring off the screen with it.
    @Test
    fun deleteAndClearHoldFocusWithNothingEntered() {
        seedPinProtectedProfile(server.apiBaseUrl)

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Enter Jose's PIN")
            composeRule.onNodeWithContentDescription("Delete last digit").requestFocus()
            composeRule.onNodeWithContentDescription("Delete last digit")
                .assertIsFocused()
                .assertIsNotEnabled()
                .performKeyInput { pressKey(Key.DirectionCenter) }

            composeRule.onNodeWithContentDescription("Delete last digit").assertIsFocused()
            composeRule
                .onNodeWithContentDescription("PIN, 0 of 4 digits entered")
                .assertIsDisplayed()
        }
    }

    @Test
    fun leavingTheKeypadAndReturningLandsOnTheKeyTheUserLeft() {
        seedPinProtectedProfile(server.apiBaseUrl)

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Enter Jose's PIN")

            composeRule.onNodeWithContentDescription("1").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionRight) }
            composeRule.onNodeWithContentDescription("2").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionDown) }
            composeRule.onNodeWithContentDescription("5").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionDown) }
            composeRule.onNodeWithContentDescription("8").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionDown) }
            composeRule.onNodeWithContentDescription("0").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionDown) }

            composeRule.onNodeWithContentDescription("Back to profiles").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionUp) }

            composeRule.onNodeWithContentDescription("0").assertIsFocused()
        }
    }

    // The line under the dots, not a card above the pad: nothing moves, and focus never leaves.
    @Test
    fun focusStaysOnTheKeyThatSentThePinThroughCheckingAndRejection() {
        seedPinProtectedProfile(server.apiBaseUrl)
        server.pinVerifyDelayMillis = VERIFY_DELAY_MILLIS

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Enter Jose's PIN")
            // The splash swallows Select while it covers the screen (§11.1).
            composeRule.waitUntil(VERIFY_TIMEOUT_MILLIS) {
                composeRule.onAllNodesWithContentDescription(SPLASH_LABEL)
                    .fetchSemanticsNodes().isEmpty()
            }
            composeRule.onNodeWithContentDescription("5").requestFocus()
            val resting = composeRule.onNodeWithContentDescription("5").fetchSemanticsNode().boundsInRoot
            repeat(PIN_LENGTH) {
                composeRule.onNodeWithContentDescription("5")
                    .performKeyInput { pressKey(Key.DirectionCenter) }
            }

            composeRule.onNodeWithContentDescription("Checking PIN").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("5").assertIsFocused().assertIsNotEnabled()

            composeRule.waitUntil(VERIFY_TIMEOUT_MILLIS) {
                composeRule
                    .onAllNodesWithContentDescription("Incorrect PIN. PIN, 0 of 4 digits entered")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("pin_status").assert(
                SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive),
            )
            composeRule.onNodeWithContentDescription("5").assertIsFocused().assertIsEnabled()
            assertEquals(
                resting,
                composeRule.onNodeWithContentDescription("5").fetchSemanticsNode().boundsInRoot,
            )
        }
    }
}

private const val VERIFY_DELAY_MILLIS = 1_500L
private const val VERIFY_TIMEOUT_MILLIS = 5_000L
