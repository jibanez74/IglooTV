package com.igloo.blindpenguincoder.feature.auth

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.ReferenceTvPanel
import com.igloo.blindpenguincoder.assertWithinViewport
import com.igloo.blindpenguincoder.core.design.UiScale
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.isPoliteLiveRegion
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val SERVER_ORIGIN = "http://192.0.2.1:8080"

private const val NOTICE =
    "Signed out on this TV. The server couldn't be reached, so it may still list " +
        "this TV as signed in."

private const val INSTRUCTIONS =
    "Scan the QR code to open Account settings. Sign in through your " +
        "browser if asked, then enter the six-character TV code."

/**
 * The quick-connect card must fit 960×540 without scrolling in its resting state. Focus lands on a
 * bottom control the moment the screen composes, so any overflow immediately scrolls the header out
 * of sight — see docs/design-system.md section 11.1.3.
 */
@RunWith(AndroidJUnit4::class)
class QuickConnectLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun theRestingCardFitsTheTvViewport() {
        setContent(phase = QuickConnectPhase.RequestingCode, restoreError = null)

        // Focus is already on the switch button, so anything below still onscreen means nothing
        // above it was scrolled away to get there.
        composeRule.onNodeWithContentDescription("Use email and password instead")
            .assertIsFocused()
            .assertWithinViewport(composeRule, "switch button", horizontal = false)

        composeRule.onNodeWithText("Sign in to Igloo")
            .assertWithinViewport(composeRule, "title", horizontal = false)
        composeRule.onNodeWithText(SERVER_ORIGIN)
            .assertWithinViewport(composeRule, "server address", horizontal = false)
        composeRule.onNodeWithContentDescription("Requesting pairing code")
            .assertWithinViewport(composeRule, "pairing box", horizontal = false)
        composeRule.onNodeWithText(INSTRUCTIONS)
            .assertWithinViewport(composeRule, "instructions", horizontal = false)
        composeRule.onNodeWithText("$SERVER_ORIGIN/settings/account")
            .assertWithinViewport(composeRule, "approval url", horizontal = false)
        composeRule.onNodeWithContentDescription("Change server address")
            .assertWithinViewport(composeRule, "leave button", horizontal = false)
    }

    /**
     * An inline error is a degraded state and may push the card past the viewport; section 11.1
     * gives the card form an internal scroll for exactly this. What must not degrade is reaching
     * the controls.
     */
    @Test
    fun anInlineErrorMayScrollButLeavesEveryControlReachable() {
        setContent(
            phase = QuickConnectPhase.Failed("Couldn't reach the server."),
            restoreError = AppError.Network,
        )

        composeRule.onNodeWithContentDescription("Use email and password instead")
            .assertIsFocused()
            .assertWithinViewport(composeRule, "switch button with errors", horizontal = false)
        composeRule.onNodeWithContentDescription("Change server address")
            .assertWithinViewport(composeRule, "leave button with errors", horizontal = false)
        composeRule.onNodeWithContentDescription("Request a new pairing code").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Retry connecting to server").assertIsDisplayed()
    }

    /**
     * The sign-out notice: signing out the last profile lands here rather than on the picker, so
     * this screen carries the announced-message slot too (section 11.1.3). Like an inline error it
     * is a degraded state and may scroll; what must hold is that it is announced and every control
     * stays reachable.
     */
    @Test
    fun aNoticeIsAnnouncedAndLeavesEveryControlReachable() {
        setContent(
            phase = QuickConnectPhase.RequestingCode,
            restoreError = null,
            notice = NOTICE,
        )

        composeRule.onNodeWithText(NOTICE)
            .assertIsDisplayed()
            .assert(isPoliteLiveRegion())
        composeRule.onNodeWithContentDescription("Use email and password instead")
            .assertIsFocused()
            .assertWithinViewport(composeRule, "switch button with a notice", horizontal = false)
        composeRule.onNodeWithContentDescription("Change server address")
            .assertWithinViewport(composeRule, "leave button with a notice", horizontal = false)
    }

    private fun setContent(
        phase: QuickConnectPhase,
        restoreError: AppError?,
        notice: String? = null,
    ) {
        composeRule.setContent {
            ReferenceTvPanel(uiScale = UiScale.Standard) {
                QuickConnectContent(
                    phase = phase,
                    serverOrigin = SERVER_ORIGIN,
                    restoreError = restoreError,
                    canCancel = false,
                    onRetryRestore = {},
                    onRetryPairing = {},
                    onSwitchToPassword = {},
                    onLeave = {},
                    notice = notice,
                )
            }
        }
    }
}
