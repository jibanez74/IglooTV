package com.igloo.blindpenguincoder

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Two stored profiles put the picker up with no network call; the TEST-NET address never answers.
@RunWith(AndroidJUnit4::class)
class ProfilePickerGateTest {

    @get:Rule
    val composeRule = createEmptyComposeRule(tvTestConfig)

    @Test
    fun pickerListsProfilesMostRecentFirstWithoutNavChrome() {
        seedTwoProfiles()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Who's watching?")
            composeRule.onNodeWithText("Who's watching?").assertIsDisplayed()
            composeRule.onNodeWithTag("auth_surface").assert(
                SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Who's watching?"),
            )
            composeRule.onNodeWithContentDescription("Ana").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Jose, PIN required").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Add profile").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Change server address").assertIsDisplayed()

            composeRule.onAllNodesWithTag("navigation_rail").assertCountEquals(0)
        }
    }

    @Test
    fun theLastUsedProfileIsFocusedFirst() {
        seedInactiveProfiles(
            "http://192.0.2.1:8080/api",
            testUser(1, "Ana"),
            testUser(2, "Ana"),
        )

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Who's watching?")
            composeRule.onAllNodesWithContentDescription("Ana").assertCountEquals(2)
            composeRule.onNodeWithTag("profile_tile_2").assertIsFocused().assertFullyOnscreen(composeRule)
        }
    }

    @Test
    fun backFromThePinScreenReturnsToTheTileThatOpenedIt() {
        val server = LocalApiServer(hasPin = true)
        seedTwoProfiles(server.apiBaseUrl)

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Who's watching?")
            composeRule.onNodeWithContentDescription("Jose, PIN required").performClick()
            composeRule.awaitScreen("Enter Jose's PIN")
            composeRule.onNodeWithContentDescription("Back to profiles").performClick()
            composeRule.awaitScreen("Who's watching?")
            composeRule.waitForIdle()

            composeRule.onNodeWithContentDescription("Jose, PIN required").assertIsFocused()
        }
        server.close()
    }

    @Test
    fun dpadReachesEveryControlAndComesBack() {
        seedTwoProfiles()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Who's watching?")
            val ana = composeRule.onNodeWithContentDescription("Ana")
            val jose = composeRule.onNodeWithContentDescription("Jose, PIN required")
            val addProfile = composeRule.onNodeWithContentDescription("Add profile")
            val changeServer = composeRule.onNodeWithContentDescription("Change server address")

            ana.assertIsFocused()
            ana.performKeyInput { pressKey(Key.DirectionRight) }
            jose.assertIsFocused().assertFullyOnscreen(composeRule)
            jose.performKeyInput { pressKey(Key.DirectionRight) }
            addProfile.assertIsFocused().assertFullyOnscreen(composeRule)

            addProfile.performKeyInput { pressKey(Key.DirectionDown) }
            changeServer.assertIsFocused().assertFullyOnscreen(composeRule)
            changeServer.performKeyInput { pressKey(Key.DirectionUp) }
            addProfile.assertIsFocused()
        }
    }

    @Test
    fun theRowDoesNotWrapAtItsEnds() {
        seedTwoProfiles()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Who's watching?")
            val ana = composeRule.onNodeWithContentDescription("Ana")

            ana.assertIsFocused()
            ana.performKeyInput { pressKey(Key.DirectionLeft) }

            ana.assertIsFocused()
        }
    }

    /** Ana is committed last, so she is the most recently used. */
    private fun seedTwoProfiles(apiBaseUrl: String = "http://192.0.2.1:8080/api") = seedInactiveProfiles(
        apiBaseUrl,
        testUser(1, "Jose", hasPin = true),
        testUser(2, "Ana"),
    )
}
