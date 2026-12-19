package com.igloo.blindpenguincoder

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.feature.boot.SPLASH_LABEL
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// [AnimationScaleRule] keeps the welcome backdrop from holding the Compose clock busy.
@RunWith(AndroidJUnit4::class)
class SplashBootGateTest {

    // Explicit order: lower is outermost, so animations are off before the compose rule sets up.
    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule(tvTestConfig)

    // `announce` drops at the start of the fade, so the node goes while the pixels remain; only
    // the silence is asserted here.
    @Test
    fun theSplashAnnouncesAtLaunchThenGoesSilentWithTheScreenBeneathLive() {
        clearStoredSetup()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitUntil(WAIT_MILLIS) { splashNodeCount() == 1 }

            // The hold outlasts the DataStore read, so the welcome arrives underneath the splash
            // and is already focusable by the time the splash leaves.
            composeRule.awaitScreen("Welcome to Igloo")

            composeRule.waitUntil(WAIT_MILLIS) { splashNodeCount() == 0 }
            composeRule.onAllNodesWithContentDescription(SPLASH_LABEL).assertCountEquals(0)

            composeRule.onNodeWithContentDescription("Get started").assertIsFocused()
        }
    }

    private fun splashNodeCount() = composeRule
        .onAllNodesWithContentDescription(SPLASH_LABEL)
        .fetchSemanticsNodes()
        .size

    private companion object {
        const val WAIT_MILLIS = 5_000L
    }
}
