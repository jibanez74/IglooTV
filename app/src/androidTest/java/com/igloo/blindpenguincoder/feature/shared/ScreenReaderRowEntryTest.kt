package com.igloo.blindpenguincoder.feature.shared

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.core.ui.ANNOUNCED_FOCUS_WAIT_MS
import com.igloo.blindpenguincoder.core.ui.IglooMediaRail
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §6.3: TalkBack for TV finds only nodes on screen, so a row must always leave it one.
@RunWith(AndroidJUnit4::class)
class ScreenReaderRowEntryTest {

    @get:Rule
    val composeRule = createComposeRule(tvTestConfig)

    private val hidden = SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility)

    @Test
    fun aRailWithOnlyItsHeadingAboveTheFoldIsEnteredThroughIt() {
        setRailBelowTheFold()

        heading().assert(!hidden).requestFocus()
        composeRule.mainClock.advanceTimeBy(2 * ANNOUNCED_FOCUS_WAIT_MS)

        composeRule.onNodeWithTag("card_1").assertIsFocused().assertIsDisplayed()
        heading().assert(hidden)
    }

    @Test
    fun movingOnFromTheHeadingEndsItsHandOff() {
        setRailBelowTheFold()
        heading().requestFocus()
        composeRule.mainClock.advanceTimeBy(ANNOUNCED_FOCUS_WAIT_MS / 2)

        composeRule.onNodeWithTag("above").requestFocus()
        composeRule.mainClock.advanceTimeBy(2 * ANNOUNCED_FOCUS_WAIT_MS)

        composeRule.onNodeWithTag("above").assertIsFocused()
    }

    @Test
    fun aRailScrolledAwayFromItsEntryCardKeepsTheCardsOnScreen() {
        composeRule.setIglooContent { Rail() }
        composeRule.onNodeWithTag("card_2").assert(hidden)

        scroll("rail_scroll_Below", 100_000f)

        composeRule.onNodeWithTag("card_$CARDS").assert(!hidden)
    }

    private fun heading() = composeRule.onNodeWithText("Below")

    private fun setRailBelowTheFold() = composeRule.setIglooContent {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Box(Modifier.testTag("above").fillMaxWidth().height(this@BoxWithConstraints.maxHeight - 40.dp).focusable())
                Rail()
            }
        }
    }

    @Composable
    private fun Rail() = IglooMediaRail(
        title = "Below",
        state = IglooRailState.Loaded((1L..CARDS).toList()),
        itemKey = { it },
        entryRequester = null,
        leftFocusRequester = FocusRequester.Cancel,
        lastFocusedKey = null,
        onItemFocused = {},
        contentInset = PaddingValues(),
        entryOnly = true,
        screenReader = true,
    ) { id, itemModifier, _ ->
        Box(itemModifier.testTag("card_$id").size(148.dp, 222.dp).focusable())
    }

    @Test
    fun aChipRowScrolledAwayFromItsSelectionKeepsTheChipsOnScreen() {
        val anchor = FocusRequester()
        composeRule.setIglooContent {
            SelectableChipRow(
                chips = (1L..20L).map { ChipSpec(it, "Season $it", "Season $it", "Show", "chip_$it") },
                selectedKey = 1,
                anchorRequester = anchor,
                upRequester = FocusRequester.Cancel,
                downRequester = FocusRequester.Cancel,
                leftRequester = FocusRequester.Cancel,
                contentInset = PaddingValues(),
                screenReader = true,
                rowTag = "chips",
                onPress = {},
            )
        }
        composeRule.onNodeWithTag("chip_20").assert(hidden)

        scroll("chips", 100_000f)
        composeRule.onNodeWithTag("chip_20").assert(!hidden)

        scroll("chips", -100_000f)
        composeRule.onNodeWithTag("chip_20").assert(hidden)
    }

    private fun scroll(tag: String, by: Float) {
        composeRule.onNodeWithTag(tag)
            .performSemanticsAction(SemanticsActions.ScrollBy) { scroll -> assertTrue(scroll(by, 0f)) }
        composeRule.waitForIdle()
    }

    private companion object {
        const val CARDS = 20L
    }
}
