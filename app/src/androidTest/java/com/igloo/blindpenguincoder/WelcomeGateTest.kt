package com.igloo.blindpenguincoder

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.feature.auth.WelcomeSteps
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// [AnimationScaleRule]: the ambient backdrop loops forever and would keep the test clock busy.
@RunWith(AndroidJUnit4::class)
class WelcomeGateTest {

    // Explicit order: lower is outermost, so animations are off before the compose rule sets up.
    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule(tvTestConfig)

    @Test
    fun freshLaunchShowsWelcomeWithGetStartedFocused() {
        clearStoredSetup()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Welcome to Igloo")
            composeRule.onNodeWithText("Welcome to Igloo").assertIsDisplayed()

            WelcomeSteps.forEach { step ->
                composeRule.onNodeWithContentDescription(step.accessibilityLabel)
                    .assertIsDisplayed()
            }

            composeRule.onNodeWithContentDescription("Get started").assertIsFocused()

            composeRule.onAllNodesWithText("Server address").assertCountEquals(0)
            composeRule.onAllNodesWithTag("navigation_rail").assertCountEquals(0)
        }
    }

    @Test
    fun getStartedLeadsToServerSetupWithTheFieldFocused() {
        clearStoredSetup()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Welcome to Igloo")
            composeRule.onNodeWithContentDescription("Get started").performClick()

            // The only focusable is removed in the same frame the field is added.
            composeRule.awaitScreen("Connect to your Igloo server")
            composeRule.onNodeWithContentDescription("Server address").assertIsFocused()
            composeRule.onAllNodesWithText("Welcome to Igloo").assertCountEquals(0)
        }
    }

    @Test
    fun changingTheServerSkipsTheWelcome() {
        seedProfile()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Who's watching?")
            composeRule.onNodeWithContentDescription("Change server address").performClick()

            composeRule.awaitScreen("Connect to your Igloo server")
            composeRule.onAllNodesWithText("Welcome to Igloo").assertCountEquals(0)
        }
    }

    @Test
    fun theBrandMarkAndStepNumeralsAreNotAnnounced() {
        clearStoredSetup()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.awaitScreen("Welcome to Igloo")

            // Exact match, so "Igloo" does not collide with the mark.
            composeRule.onAllNodesWithText("I").assertCountEquals(0)
            listOf("1", "2", "3").forEach { numeral ->
                composeRule.onAllNodesWithText(numeral).assertCountEquals(0)
            }
        }
    }

    private fun seedProfile() =
        seedInactiveProfiles("http://192.0.2.1:8080/api", testUser(1, "Jose"), testUser(2, "Ana"))
}
