package com.igloo.blindpenguincoder.feature.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.letFocusRest
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// TalkBack re-reads a live region whenever its node changes, layout included, so nothing the
// header draws may move the 1dp count node.
@RunWith(AndroidJUnit4::class)
class PaneHeaderLiveRegionTest {

    @get:Rule
    val composeRule = createComposeRule(tvTestConfig)

    private var countText by mutableStateOf(WRAPPING_COUNT)
    private var countDescription by mutableStateOf("12 results")
    private var notice by mutableStateOf<String?>(null)
    private val focusOwnership = PaneFocusOwnership(tabKeys = emptySet())

    private fun setHeader() {
        composeRule.setIglooContent {
            // Narrow enough that the long caption wraps under itself beside the title.
            Box(Modifier.width(HEADER_WIDTH).testTag(HEADER_TAG)) {
                PaneHeader(
                    title = "Search",
                    countText = countText,
                    countDescription = countDescription,
                    countTag = COUNT_TAG,
                    notice = notice,
                    contentInset = PaddingValues(),
                    focusOwnership = focusOwnership,
                ) {
                    IglooButton(text = "Clear", onClick = {})
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun countNodeBounds() = composeRule.onNodeWithTag(COUNT_TAG).getUnclippedBoundsInRoot()

    private fun headerHeight() =
        composeRule.onNodeWithTag(HEADER_TAG).getUnclippedBoundsInRoot().let { it.bottom - it.top }

    @Test
    fun theSpokenCountNodeStaysPutWhenAWrappedCaptionGivesWayToAShortOne() {
        setHeader()
        val wrapped = countNodeBounds()
        val tall = headerHeight()

        countText = "Searching…"
        composeRule.waitForIdle()

        // The caption did wrap, or the move this guards against could not have happened.
        assertTrue("the long caption never wrapped", headerHeight() < tall)
        assertEquals(wrapped, countNodeBounds())
    }

    @Test
    fun theSpokenCountNodeStaysPutWhenANoticeArrives() {
        countText = "12 results"
        setHeader()
        val plain = countNodeBounds()

        notice = "Couldn't refresh. Showing what loaded before."
        composeRule.waitForIdle()

        assertEquals(plain, countNodeBounds())
    }

    @Test
    fun aCountThatChangesUnderACardWaitsForFocusToRest() {
        setHeader()
        focusOwnership.onItemFocusChanged(1, true)

        countDescription = "Loading more results"
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(COUNT_TAG).assertContentDescriptionEquals("12 results")

        composeRule.letFocusRest()
        composeRule.onNodeWithTag(COUNT_TAG).assertContentDescriptionEquals("Loading more results")
    }

    @Test
    fun aCountThatChangesAwayFromTheCardsIsSpokenAtOnce() {
        setHeader()
        focusOwnership.onChromeFocusChanged("tab", true)

        countDescription = "3 results"
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(COUNT_TAG).assertContentDescriptionEquals("3 results")
    }

    private companion object {
        const val COUNT_TAG = "pane_count"
        const val HEADER_TAG = "pane_header"
        val HEADER_WIDTH = 520.dp
        const val WRAPPING_COUNT =
            "12 movies, 4 shows, 31 albums, 9 musicians and 118 tracks match what you typed"
    }
}
