package com.igloo.blindpenguincoder.feature.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestIglooApp
import com.igloo.blindpenguincoder.assertNavigationNodes
import com.igloo.blindpenguincoder.core.navigation.IglooDestination
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.feature.shared.AppendState
import com.igloo.blindpenguincoder.feature.shared.PagedState
import com.igloo.blindpenguincoder.isPoliteLiveRegion
import com.igloo.blindpenguincoder.letFocusRest
import com.igloo.blindpenguincoder.openDestination
import com.igloo.blindpenguincoder.pressBack
import com.igloo.blindpenguincoder.scrollToEndLikeAScreenReader
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testMusicState
import com.igloo.blindpenguincoder.testTrackEntries
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §11.5, §12
@RunWith(AndroidJUnit4::class)
class TracksListAccessibilityTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var musicState by mutableStateOf(testMusicState(tab = MusicTab.Tracks))

    private fun setContent(
        initial: MusicUiState = testMusicState(tab = MusicTab.Tracks),
    ) {
        musicState = initial
        composeRule.setIglooContent {
            TestIglooApp(
                music = musicState,
                onAlbumSelected = {},
            )
        }
        composeRule.waitForIdle()
        composeRule.openDestination(IglooDestination.Music)
    }

    @Test
    fun trackMenuIsolatesTheSidebarAndRestoresTheTrigger() {
        setContent(testMusicState(tab = MusicTab.Tracks))
        val trigger = composeRule.onNodeWithTag("track_more_901")
        trigger.requestFocus()
        trigger.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.assertNavigationNodes("Go to album" to false, "Go to artist" to false)
        composeRule.pressBack()
        trigger.assertIsFocused()
        composeRule.assertNavigationNodes("Music" to true)
    }

    @Test
    fun thePaneIsNamedMusic() {
        setContent()

        composeRule.onNodeWithTag("content_pane")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Music"))
    }

    @Test
    fun theCountReportsScaleWithoutReadingTheListBack() {
        setContent()

        composeRule.onNodeWithTag("music_count")
            .assertContentDescriptionEquals("Showing 5 of 5 tracks")
            .assert(isPoliteLiveRegion())

        musicState = testMusicState(
            tab = MusicTab.Tracks,
            tracks = PagedState(IglooRailState.Loaded(testTrackEntries), total = 500, append = AppendState.Loading),
        )
        composeRule.letFocusRest()
        composeRule.onNodeWithTag("music_count")
            .assertContentDescriptionEquals("Loading more tracks")
    }

    @Test
    fun playSpeaksTheSentenceWithTheLetterFoldedOnlyOnABucketsFirstRow() {
        setContent()

        composeRule.onNodeWithTag("track_play_901").assertContentDescriptionEquals(
            "Tracks starting with a number or symbol. 1999. The Beatles · Help!. 2 minutes and 5 seconds.",
        )
        composeRule.onNodeWithTag("track_play_902").assertContentDescriptionEquals(
            "Tracks starting with A. Abbey Road. The Beatles · Help!. 2 minutes and 5 seconds.",
        )
        composeRule.onNodeWithTag("track_play_903").assertContentDescriptionEquals(
            "All You Need Is Love. The Beatles · Help!. 2 minutes and 5 seconds.",
        )
        composeRule.onNodeWithTag("tracks_letter_A")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        composeRule.onNodeWithText("Abbey Road").assertDoesNotExist()
    }

    @Test
    fun moreNamesTheTrackAndSaysWhenItHasNowhereToGo() {
        setContent()

        composeRule.onNodeWithTag("track_more_902")
            .assertContentDescriptionEquals("More actions for Abbey Road")
        composeRule.onNodeWithTag("tracks_list").performScrollToNode(hasTestTag("track_more_905"))
        composeRule.onNodeWithTag("track_more_905")
            .assertContentDescriptionEquals("More actions for Come Together. None available.")
            .assertHasNoClickAction()
    }

    @Test
    fun theMenuTakesTheBodyOutOfTheTreeWhileItIsOpen() {
        setContent()

        composeRule.onNodeWithTag("track_more_902").requestFocus()
        composeRule.onNodeWithTag("track_more_902").performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("more_menu").assertExists()
        composeRule.onNodeWithTag("music_body")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        composeRule.onNodeWithTag("track_play_902").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Go to album").assertExists()
        composeRule.onNodeWithContentDescription("Go to artist").assertExists()
    }

    @Test
    fun aScreenReaderCannotScrollTheLastLoadedTrackAwayWhileItsNextPageIsOut() {
        val tracks = testTrackEntries.filterIsInstance<TracksEntry.Track>()
        setContent(
            testMusicState(
                tab = MusicTab.Tracks,
                tracks = PagedState(IglooRailState.Loaded(testTrackEntries), total = 500, append = AppendState.Loading),
            ),
        )
        composeRule.scrollToEndLikeAScreenReader("tracks_list")

        composeRule.onNodeWithTag("track_play_${tracks.last().track.id}").assertIsDisplayed()
    }

    @Test
    fun aFailedPagesRetryStaysReachableWhenItsMessageFillsTheList() {
        setContent(
            testMusicState(
                tab = MusicTab.Tracks,
                tracks = PagedState(
                    IglooRailState.Loaded(testTrackEntries),
                    append = AppendState.Error("The server is unreachable. ".repeat(60)),
                ),
            ),
        )
        composeRule.scrollToEndLikeAScreenReader("tracks_list")

        val lastTrack = testTrackEntries.filterIsInstance<TracksEntry.Track>().last().track
        composeRule.onNodeWithTag("track_play_${lastTrack.id}").assertIsNotDisplayed()
        val retry = composeRule.onNodeWithContentDescription("Retry loading more tracks")
        retry.requestFocus().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithContentDescription("Music")
            .assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionRight) }
        retry.assertIsFocused()
    }

    @Test
    fun theSkeletonAnchorAnnouncesTheWaitPolitely() {
        setContent(testMusicState(tab = MusicTab.Tracks, tracks = PagedState(IglooRailState.Loading)))

        composeRule.onNodeWithContentDescription("Loading tracks")
            .assert(isPoliteLiveRegion())
    }
}
