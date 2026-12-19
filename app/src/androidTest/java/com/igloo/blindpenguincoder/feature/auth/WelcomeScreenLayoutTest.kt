package com.igloo.blindpenguincoder.feature.auth

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.ReferenceTvPanel
import com.igloo.blindpenguincoder.assertWithinViewport
import com.igloo.blindpenguincoder.core.design.UiScale
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Composed directly so [UiScale] and the font scale can vary; Large at the 1.30 font-scale ceiling
// clears the budget by ~32dp.
@RunWith(AndroidJUnit4::class)
class WelcomeScreenLayoutTest {

    @get:Rule
    val composeRule = createComposeRule(tvTestConfig)

    private var uiScale by mutableStateOf(UiScale.Standard)
    private var fontScale by mutableStateOf(1.0f)

    @Test
    fun everythingFitsAtEveryScaleAndFontScale() {
        setWelcomeContent()

        listOf(UiScale.Compact, UiScale.Standard, UiScale.Large).forEach { scale ->
            listOf(1.0f, 1.30f).forEach { font ->
                composeRule.runOnUiThread {
                    uiScale = scale
                    fontScale = font
                }
                composeRule.waitForIdle()

                val case = "$scale at font scale $font"
                composeRule.onNodeWithText(WELCOME_HEADLINE).assertWithinViewport(composeRule, case)
                composeRule.onNodeWithText(WELCOME_INTRO).assertWithinViewport(composeRule, case)
                WelcomeSteps.forEach { step ->
                    composeRule.onNodeWithContentDescription(step.accessibilityLabel)
                        .assertWithinViewport(composeRule, case)
                }
                composeRule.onNodeWithContentDescription(WELCOME_ACTION)
                    .assertWithinViewport(composeRule, case)
            }
        }
    }

    @Test
    fun theActionIsFocusedImmediatelyUnderReducedMotion() {
        setWelcomeContent()

        composeRule.onNodeWithText(WELCOME_HEADLINE).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(WELCOME_ACTION).assertIsFocused()
    }

    private fun setWelcomeContent() {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
            ) {
                ReferenceTvPanel(uiScale = uiScale) {
                    WelcomeScreen(onGetStarted = {})
                }
            }
        }
    }
}
