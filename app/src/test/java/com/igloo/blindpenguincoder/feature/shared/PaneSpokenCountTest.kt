package com.igloo.blindpenguincoder.feature.shared

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PaneSpokenCountTest {

    private val ownership = PaneFocusOwnership(tabKeys = setOf("tab"))

    private fun line(loaded: Int, append: AppendState) =
        showingCountLine(loaded, total = 96, noun = "shows", pluralNoun = "shows", append = append)

    @Test
    fun aPageLandingMidwayChangesNothingTheRegionSpeaks() {
        assertEquals("96 shows", line(48, AppendState.Idle))
        assertEquals("96 shows", line(72, AppendState.Idle))
    }

    @Test
    fun aSlowPageAFailedOneAndTheEndEachHaveTheirOwnLine() {
        assertEquals("Loading more shows", line(48, AppendState.Loading))
        assertEquals("Showing 48 of 96 shows", line(48, AppendState.Error("Something went wrong")))
        assertEquals("Showing 96 of 96 shows", line(96, AppendState.End))
    }

    @Test
    fun nothingWaitsWhileNoCardHasFocus() = runTest {
        ownership.onChromeFocusChanged("tab", true)
        val rest = async { ownership.awaitItemRest() }
        runCurrent()
        assertTrue(rest.isCompleted)
    }

    @Test
    fun everyMoveStartsTheRestAgain() = runTest {
        ownership.onItemFocusChanged(1, true)
        val rest = async { ownership.awaitItemRest() }

        advanceTimeBy(ITEM_REST_MS - 1)
        ownership.onItemFocusChanged(1, false)
        ownership.onItemFocusChanged(2, true)
        advanceTimeBy(ITEM_REST_MS - 1)
        // Leaving the cards is a move too: the tab's name must not wait either.
        ownership.onItemFocusChanged(2, false)
        ownership.onChromeFocusChanged("tab", true)
        advanceTimeBy(ITEM_REST_MS - 1)
        assertFalse(rest.isCompleted)

        advanceTimeBy(ITEM_REST_MS + 1)
        assertTrue(rest.isCompleted)
    }
}
