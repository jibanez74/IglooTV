package com.igloo.blindpenguincoder

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import com.igloo.blindpenguincoder.core.config.ServerAddress
import com.igloo.blindpenguincoder.data.repository.ProfileRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// With a stored server but no token, restore() reaches NeedsLogin with no network call. A failed
// initiate's banner scrolls the title out of view by design (§11.1.3).
@RunWith(AndroidJUnit4::class)
class QuickConnectGateTest {

    @get:Rule
    val composeRule = createEmptyComposeRule(tvTestConfig)

    private val server = LocalApiServer(hasPin = false)

    @After
    fun tearDown() = server.close()

    @Test
    fun signInDefaultsToQuickConnectWithFocusOnTheSwitchButton() {
        seedServerWithoutToken()
        val origin = server.apiBaseUrl.removeSuffix("/api")

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Sign in to Igloo")
            composeRule.onNodeWithText("Sign in to Igloo").assertIsDisplayed()
            composeRule.onNodeWithTag("auth_surface").assert(
                SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Sign in to Igloo"),
            )
            composeRule.onNodeWithText(origin).assertIsDisplayed()
            composeRule.onNodeWithText(
                "Scan the QR code to open Account settings. Sign in through your " +
                    "browser if asked, then enter the six-character TV code.",
            ).assertIsDisplayed()
            composeRule
                .onNodeWithText("$origin/settings/account")
                .assertIsDisplayed()
            composeRule
                .onNodeWithContentDescription("Requesting pairing code")
                .assertIsDisplayed()

            val passwordMode = composeRule
                .onNodeWithContentDescription("Use email and password instead")
            val changeServer = composeRule
                .onNodeWithContentDescription("Change server address")

            passwordMode
                .assertIsDisplayed()
                .assertIsFocused()
            changeServer.assertIsDisplayed()

            passwordMode.performKeyInput { pressKey(Key.DirectionRight) }
            changeServer.assertIsFocused()
            changeServer.performKeyInput { pressKey(Key.DirectionLeft) }
            passwordMode.assertIsFocused()
        }
    }

    @Test
    fun switchingToPasswordModeFocusesTheEmailField() {
        seedServerWithoutToken()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Sign in to Igloo")
            composeRule
                .onNodeWithContentDescription("Use email and password instead")
                .performClick()

            val email = composeRule.onNodeWithContentDescription("Email")
            val password = composeRule.onNodeWithContentDescription("Password")
            email.assertIsFocused().performTextInput("jose@example.com")
            email.performKeyInput { pressKey(Key.DirectionDown) }
            password.assertIsFocused().performTextInput("not-a-real-password")

            composeRule
                .onNodeWithContentDescription("Use pairing code instead")
                .performClick()

            composeRule
                .onNodeWithContentDescription("Use email and password instead")
                .assertIsFocused()
                .performClick()

            email.assertTextEquals("jose@example.com")
            password.assertTextEquals("")
        }
    }

    @Test
    fun passwordFormScrollsEveryFocusedControlFullyOnscreenAtTvViewport() {
        seedServerWithUnreachableToken()

        ActivityScenario.launch(MainActivity::class.java).use {
            // Not the title: the restore-error banner may have scrolled it out of view (§11.1.3).
            composeRule.awaitContentDescription("Use email and password instead")
            composeRule
                .onNodeWithContentDescription("Use email and password instead")
                .performClick()

            val recovery = composeRule.onNodeWithContentDescription("Retry connecting to server")
            val email = composeRule.onNodeWithContentDescription("Email")
            val password = composeRule.onNodeWithContentDescription("Password")
            val signIn = composeRule.onNodeWithContentDescription("Sign in")
            val pairing = composeRule.onNodeWithContentDescription("Use pairing code instead")
            val changeServer = composeRule.onNodeWithContentDescription("Change server address")

            email.assertIsFocused().assertFullyOnscreen(composeRule)
            email.performKeyInput { pressKey(Key.DirectionUp) }
            recovery.assertIsFocused().assertFullyOnscreen(composeRule)

            recovery.performKeyInput { pressKey(Key.DirectionDown) }
            email.assertIsFocused().assertFullyOnscreen(composeRule)
            email.performKeyInput { pressKey(Key.DirectionDown) }
            password.assertIsFocused().assertFullyOnscreen(composeRule)
            password.performKeyInput { pressKey(Key.DirectionDown) }
            signIn.assertIsFocused().assertFullyOnscreen(composeRule)
            signIn.performKeyInput { pressKey(Key.DirectionDown) }
            pairing.assertIsFocused().assertFullyOnscreen(composeRule)
            pairing.performKeyInput { pressKey(Key.DirectionDown) }
            changeServer.assertIsFocused().assertFullyOnscreen(composeRule)
        }
    }

    @Test
    fun failedInitiateOffersARetryThatRequestsANewCode() {
        server.quickConnectInitiate = QuickConnectInitiate.Fail
        seedServerWithoutToken()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitContentDescription("Request a new pairing code")
            composeRule
                .onNodeWithContentDescription("Use email and password instead")
                .assertIsFocused()

            server.quickConnectInitiate = QuickConnectInitiate.Hang
            composeRule
                .onNodeWithContentDescription("Request a new pairing code")
                .performClick()

            composeRule.awaitContentDescription("Requesting pairing code")
            composeRule
                .onAllNodesWithContentDescription("Request a new pairing code")
                .fetchSemanticsNodes()
                .let { assertTrue("Failure banner should be gone after retry", it.isEmpty()) }
        }
    }

    // The code is one of two trees depending on whether a screen reader listens (the Shield runs
    // TalkBack); only its arrival matters here.
    @Test
    fun issuedPairingCodeIsPresentedForTheDevicesAccessibilityState() {
        server.quickConnectInitiate = QuickConnectInitiate.Code("WXYZ42")
        seedServerWithoutToken()

        ActivityScenario.launch(MainActivity::class.java).use {
            if (spokenFeedbackEnabled()) {
                composeRule.awaitTestTag("pairing_code_character_0")
                composeRule.onNodeWithTag("pairing_code_character_0").assertIsFocused()
                composeRule.onAllNodesWithTag("pairing_code_character_5")
                    .fetchSemanticsNodes()
                    .let { assertTrue("Every character should be its own node", it.isNotEmpty()) }
            } else {
                composeRule.awaitContentDescription("Pairing code: W X Y Z 4 2")
                composeRule.onNodeWithText("WXYZ42").assertIsDisplayed()
                composeRule
                    .onNodeWithContentDescription("Use email and password instead")
                    .assertIsFocused()
            }
        }
    }

    @Test
    fun approvedPairingSignsInToTheHomeShell() {
        server.quickConnectInitiate = QuickConnectInitiate.Code("ABC123")
        server.quickConnectRedeemApproved = true
        seedServerWithoutToken()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitContentDescription("Signed in as Jose")
            composeRule.onNodeWithContentDescription("Signed in as Jose").assertIsDisplayed()
        }
    }

    private fun seedServerWithoutToken() = seed(server.apiBaseUrl)

    private fun seedServerWithUnreachableToken() = seed("http://127.0.0.1:1/api") { profiles ->
        // Port 1 refuses instantly and deterministically, which is exactly the restore error
        // this test's recovery banner needs. Pending, not committed: pairing resumes against
        // a server that never answers.
        profiles.setPending("igd_unreachable")
    }

    // A seeded address, not null: the session singleton may start pairing before restore()
    // re-reads the vault, and a null provider wedges that loop in `Failed`.
    private fun seed(
        apiBaseUrl: String,
        also: suspend (ProfileRepository) -> Unit = {},
    ) {
        val app = iglooApp()
        runBlocking {
            app.container.serverSettingsStore.save(apiBaseUrl)
            app.container.profileRepository.clearAll()
            also(app.container.profileRepository)
        }
        app.container.serverUrlProvider.set(ServerAddress.fromApiBaseUrl(apiBaseUrl))
    }
}
