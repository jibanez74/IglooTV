package com.igloo.blindpenguincoder

import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §11.1.2. `SessionManager` is a process singleton, so two `ActivityScenario.launch` calls are a
// warm relaunch; `recreate()` is the configuration change, which must not re-ask.
@RunWith(AndroidJUnit4::class)
class WarmRelaunchGateTest {

    @get:Rule
    val composeRule = createEmptyComposeRule(tvTestConfig)

    private val server = LocalApiServer(hasPin = true)

    @After
    fun tearDown() = server.close()

    // Passes against the broken build too; [theHomeRailsAreNotFetchedWhileTheGateIsUp] pins it.
    @Test
    fun aRelaunchWithTheProcessAliveOpensTheGate() {
        seedPinProtectedProfile(server.apiBaseUrl)
        signInThroughTheGate()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Enter Jose's PIN")
            assertTrue(
                "The signed-in shell was on screen behind the gate",
                displayedNodesWithContentDescription("Signed in as Jose").isEmpty(),
            )
        }
    }

    @Test
    fun theHomeRailsAreNotFetchedWhileTheGateIsUp() {
        seedPinProtectedProfile(server.apiBaseUrl)
        signInThroughTheGate()
        server.clearRequestLog()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Enter Jose's PIN")
            assertEquals(
                emptyList<String>(),
                server.requestedPaths.filter { path -> RAILS.any(path::endsWith) },
            )
        }
    }

    @Test
    fun aConfigurationChangeDoesNotReAskForThePin() {
        seedPinProtectedProfile(server.apiBaseUrl)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            enterThePin()

            scenario.recreate()

            composeRule.awaitContentDescription("Signed in as Jose")
            composeRule.onNodeWithContentDescription("Signed in as Jose").assertIsDisplayed()
            assertTrue(
                "The gate re-opened over a running session",
                displayedNodesWithText("Enter Jose's PIN").isEmpty(),
            )
        }
    }

    private fun signInThroughTheGate() {
        ActivityScenario.launch(MainActivity::class.java).use { enterThePin() }
    }

    private fun enterThePin() {
        server.pinValid = true
        composeRule.awaitScreen("Enter Jose's PIN")
        repeat(4) { composeRule.onNodeWithContentDescription("1").performClick() }
        composeRule.awaitContentDescription("Signed in as Jose")
    }

    // Bounds-filtered as in [awaitScreen]: a closed scenario's nodes linger with empty bounds.
    private fun displayedNodesWithContentDescription(description: String) =
        composeRule.onAllNodesWithContentDescription(description)
            .fetchSemanticsNodes()
            .filter { !it.boundsInWindow.isEmpty }

    private fun displayedNodesWithText(text: String) =
        composeRule.onAllNodesWithText(text)
            .fetchSemanticsNodes()
            .filter { !it.boundsInWindow.isEmpty }

}

private val RAILS = listOf(
    "/continue-watching",
    "/movies/latest",
    "/music/albums/latest",
    "/tmdb/movies/in-theaters",
)
