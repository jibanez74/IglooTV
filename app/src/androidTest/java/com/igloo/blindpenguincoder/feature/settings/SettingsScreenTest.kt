package com.igloo.blindpenguincoder.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescriptionExactly
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestIglooApp
import com.igloo.blindpenguincoder.assertFullyOnscreen
import com.igloo.blindpenguincoder.clickActionLabelled
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.UiScale
import com.igloo.blindpenguincoder.core.navigation.IglooDestination
import com.igloo.blindpenguincoder.isHeading
import com.igloo.blindpenguincoder.openDestination
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §11.7
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var hevcCopy by mutableStateOf<HevcCopySetting?>(HevcCopySetting.On)
    private val presses = mutableListOf<Boolean>()

    private fun openSettings(uiScale: UiScale = UiScale.Standard) {
        composeRule.setContent {
            IglooTheme(uiScale = uiScale) {
                TestIglooApp(
                    settings = SettingsUiState(hevcCopy),
                    onSetHevcCopy = { enabled ->
                        presses += enabled
                        hevcCopy = if (enabled) HevcCopySetting.On else HevcCopySetting.Off
                    },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.openDestination(IglooDestination.Settings)
    }

    private fun row() = composeRule.onNodeWithTag("settings_hevc_copy")

    private fun announcement(state: String) = composeRule.onNode(
        hasContentDescriptionExactly(state) and
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite),
    )

    private fun press(key: Key) {
        row().performKeyInput { pressKey(key) }
        composeRule.waitForIdle()
    }

    @Test
    fun theSwitchTakesFocusAndSelectFlipsItInPlace() {
        openSettings()
        composeRule.onNode(hasText("Settings") and isHeading()).assertIsDisplayed()
        composeRule.onNode(hasText("Playback") and isHeading()).assertIsDisplayed()
        row().assertIsFocused().assertIsOn()

        press(Key.DirectionCenter)
        row().assertIsFocused().assertIsOff()
        press(Key.DirectionCenter)
        row().assertIsFocused().assertIsOn()

        assertEquals(listOf(false, true), presses)
    }

    @Test
    fun onlyLeftLeavesTheRow() {
        openSettings()
        for (key in listOf(Key.DirectionUp, Key.DirectionRight, Key.DirectionDown)) {
            press(key)
            row().assertIsFocused()
        }

        press(Key.DirectionLeft)
        composeRule.onNodeWithContentDescription("Settings").assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionRight) }
        row().assertIsFocused()
    }

    @Test
    fun theRowIsOneSwitchThatNamesItsNextAction() {
        openSettings()

        row()
            .assertContentDescriptionEquals("$HEVC_COPY_LABEL. $HEVC_COPY_DESCRIPTION")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assert(clickActionLabelled("Turn off"))

        press(Key.DirectionCenter)
        row().assert(clickActionLabelled("Turn on"))
    }

    @Test
    fun aFlipIsSpokenByItsOwnLiveNodeUntilFocusLeaves() {
        openSettings()
        announcement("On").assertDoesNotExist()

        press(Key.DirectionCenter)
        announcement("Off").assertExists()
        press(Key.DirectionCenter)
        announcement("Off").assertDoesNotExist()
        announcement("On").assertExists()

        press(Key.DirectionLeft)
        announcement("On").assertDoesNotExist()
    }

    @Test
    fun whereTheDeviceCheckFailsTheRowStaysReachableAndSaysWhy() {
        hevcCopy = HevcCopySetting.Unavailable
        openSettings()

        row()
            .assertIsFocused()
            .assertIsNotEnabled()
            .assertIsOff()
            .assertHasNoClickAction()
            .assertContentDescriptionEquals("$HEVC_COPY_LABEL. $HEVC_COPY_UNAVAILABLE")
        press(Key.DirectionCenter)
        assertEquals(emptyList<Boolean>(), presses)
    }

    // The press node is replaced when the row turns pressable, which would drop focus into the rail.
    @Test
    fun theDeviceCheckLandingUnderFocusKeepsFocusOnTheRow() {
        hevcCopy = null
        openSettings()
        row().assertIsFocused()

        for (next in listOf(HevcCopySetting.Unavailable, HevcCopySetting.On, HevcCopySetting.Unavailable)) {
            composeRule.runOnIdle { hevcCopy = next }
            composeRule.waitForIdle()
            row().assertIsFocused()
        }
    }

    @Test
    fun theRowFitsTheScreenAtLargeScale() {
        openSettings(uiScale = UiScale.Large)

        row().assertFullyOnscreen(composeRule)
    }
}
