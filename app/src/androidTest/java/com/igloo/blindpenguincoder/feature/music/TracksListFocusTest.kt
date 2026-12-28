package com.igloo.blindpenguincoder.feature.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestIglooApp
import com.igloo.blindpenguincoder.core.navigation.IglooDestination
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.feature.shared.AppendState
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.PagedState
import com.igloo.blindpenguincoder.openDestination
import com.igloo.blindpenguincoder.playback.model.MusicPlayRequest
import com.igloo.blindpenguincoder.playback.model.MusicPlayTrack
import com.igloo.blindpenguincoder.playback.model.MusicQueueSource
import com.igloo.blindpenguincoder.pressBack
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testAlbumDetails
import com.igloo.blindpenguincoder.testLibraryTrack
import com.igloo.blindpenguincoder.testMusicState
import com.igloo.blindpenguincoder.testTrackEntries
import com.igloo.blindpenguincoder.tvTestConfig
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §6.3, §11.5
@RunWith(AndroidJUnit4::class)
class TracksListFocusTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var musicState by mutableStateOf(testMusicState(tab = MusicTab.Tracks))
    private var albumDetailsState by mutableStateOf(AlbumDetailsUiState())
    private val played = mutableListOf<Long>()
    private val openedAlbums = mutableListOf<Long>()
    private var loadMoreCalls = 0
    private val playRequests = MutableSharedFlow<MusicPlayRequest>(extraBufferCapacity = 1)

    private fun setContent(initial: MusicUiState = testMusicState(tab = MusicTab.Tracks)) {
        musicState = initial
        albumDetailsState = AlbumDetailsUiState()
        played.clear()
        openedAlbums.clear()
        loadMoreCalls = 0
        composeRule.setIglooContent {
            TestIglooApp(
                music = musicState,
                musicActions = MusicActions(
                    onRefresh = {},
                    onRetryFirstPage = {},
                    onRetryAppend = {},
                    onLoadMore = { loadMoreCalls += 1 },
                    onSelectTab = {},
                    onPressTab = {},
                    onPlayTrack = { played += it },
                    onPlayAll = {},
                    onShuffleAll = {},
                    onToggleLike = {},
                ),
                musicPlayRequests = playRequests,
                albumDetails = albumDetailsState,
                onAlbumSelected = { albumId ->
                    openedAlbums += albumId
                    albumDetailsState = AlbumDetailsUiState(
                        openAlbumId = albumId,
                        details = DetailsState.Loaded(testAlbumDetails(id = albumId)),
                    )
                },
                onCloseDetails = { albumDetailsState = AlbumDetailsUiState() },
            )
        }
        composeRule.waitForIdle()
        composeRule.openDestination(IglooDestination.Music)
    }

    /** The last rows sit below a 540dp viewport; the lazy list composes them on demand. */
    private fun scrollTracksTo(tag: String) {
        composeRule.onNodeWithTag("tracks_list").performScrollToNode(hasTestTag(tag))
    }

    @Test
    fun theSpineEntersOnPlayAndTheThreeActionsChainRightWithThePinnedEdge() {
        setContent()

        val play = composeRule.onNodeWithTag("track_play_901")
        play.assertIsFocused()
        play.performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithContentDescription("Music").assertIsFocused()
        composeRule.onNodeWithContentDescription("Music").performKeyInput { pressKey(Key.DirectionRight) }
        play.assertIsFocused()

        play.performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("track_like_901").assertIsFocused()
        composeRule.onNodeWithTag("track_like_901").performKeyInput { pressKey(Key.DirectionRight) }
        val more = composeRule.onNodeWithTag("track_more_901")
        more.assertIsFocused()
        more.performKeyInput { pressKey(Key.DirectionRight) }
        more.assertIsFocused()
    }

    @Test
    fun verticalMovesKeepTheirColumnAcrossALetterHeader() {
        setContent()

        composeRule.onNodeWithTag("track_like_901").requestFocus()
        composeRule.onNodeWithTag("track_like_901").performKeyInput { pressKey(Key.DirectionDown) }
        // 902 opens the A bucket under a header the d-pad never lands on.
        composeRule.onNodeWithTag("track_like_902").assertIsFocused()
        composeRule.onNodeWithTag("track_like_902").performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("track_like_901").assertIsFocused()
    }

    @Test
    fun upFromTheFirstRowReturnsToTheLastFocusedActionButton() {
        setContent()

        composeRule.onNodeWithTag("track_play_901").performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("music_play_all").assertIsFocused()
        composeRule.onNodeWithTag("music_play_all").performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("music_shuffle_all").assertIsFocused()
        composeRule.onNodeWithTag("music_shuffle_all").performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("track_play_901").assertIsFocused()

        composeRule.onNodeWithTag("track_play_901").performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("music_shuffle_all").assertIsFocused()
        composeRule.onNodeWithTag("music_shuffle_all").performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("music_tab_tracks").assertIsFocused()
    }

    @Test
    fun trackPrefetchWaitsForRefreshAndRearmsWhenAnAppendAddsNoRows() {
        val page = PagedState(IglooRailState.Loaded(testTrackEntries), total = 500)
        val initial = testMusicState(tab = MusicTab.Tracks, tracks = page)
        setContent(initial.copy(refreshing = true))
        scrollTracksTo("track_play_905")
        composeRule.runOnIdle {
            assertEquals(0, loadMoreCalls)
            musicState = initial
        }
        composeRule.runOnIdle {
            assertEquals(1, loadMoreCalls)
            musicState = initial.copy(tracks = page.copy(appendGeneration = 1))
        }
        composeRule.runOnIdle { assertEquals(2, loadMoreCalls) }
    }

    @Test
    fun theLastRowIsPinnedUnderASkeletonTailAndThePrefetchFires() {
        setContent(
            testMusicState(
                tab = MusicTab.Tracks,
                tracks = PagedState(IglooRailState.Loaded(testTrackEntries), total = 500, append = AppendState.Idle),
            ),
        )

        scrollTracksTo("track_play_905")
        val last = composeRule.onNodeWithTag("track_play_905")
        last.requestFocus()
        last.performKeyInput { pressKey(Key.DirectionDown) }
        last.assertIsFocused()
        assertTrue("the prefetch should fire within six rows of the end", loadMoreCalls > 0)
    }

    @Test
    fun aRefreshThatDropsTheRowsOnScreenStillLeavesAWayBackFromTheRail() {
        leaveTrack40AndReturnAfterARefresh(1L..10L)

        composeRule.onNodeWithTag("track_play_1").assertIsFocused()
    }

    @Test
    fun aRefreshThatMovesTheRememberedTrackUpStillLeadsBackToIt() {
        leaveTrack40AndReturnAfterARefresh(21L..45L)

        composeRule.onNodeWithTag("track_play_40").assertIsFocused()
    }

    @Test
    fun aRefreshThatDropsOnlyTheRememberedTrackLeadsBackToOneOnScreen() {
        leaveTrack40AndReturnAfterARefresh(1L..39L)

        composeRule.onNode(isFocused()).assert(hasAnyAncestor(hasTestTag("tracks_list")))
    }

    private fun leaveTrack40AndReturnAfterARefresh(refreshed: LongRange) {
        fun page(ids: LongRange) = PagedState(
            IglooRailState.Loaded(tracksEntries(ids.map { testLibraryTrack(id = it, title = "Track $it") })),
            total = 500,
        )
        setContent(testMusicState(tab = MusicTab.Tracks, tracks = page(1L..40L)))
        scrollTracksTo("track_play_40")
        composeRule.onNodeWithTag("track_play_40").requestFocus()
        composeRule.onNodeWithTag("track_play_40").performKeyInput { pressKey(Key.DirectionLeft) }

        musicState = testMusicState(
            tab = MusicTab.Tracks,
            tracks = page(refreshed).copy(contentGeneration = 1),
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Music").performKeyInput { pressKey(Key.DirectionRight) }
    }

    @Test
    fun aRowsPlayReportsTheTrackAndThePlayerReturnsFocusToThatPlay() {
        setContent()

        val play = composeRule.onNodeWithTag("track_play_903")
        play.requestFocus()
        play.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        assertEquals(listOf(903L), played)

        composeRule.runOnUiThread {
            playRequests.tryEmit(
                MusicPlayRequest(
                    source = MusicQueueSource.TrackList,
                    startIndex = 2,
                    tracks = listOf(MusicPlayTrack(903, "All You Need Is Love", 125.0)),
                ),
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("music_player").assertExists()
        composeRule.onNodeWithTag("music_play_pause").assertIsFocused()

        composeRule.pressBack()

        composeRule.onNodeWithTag("music_player").assertDoesNotExist()
        composeRule.onNodeWithTag("track_play_903").assertIsFocused()
    }

    @Test
    fun goToAlbumFromMoreOpensTheAlbumAndBackLandsOnThatMore() {
        setContent()

        val more = composeRule.onNodeWithTag("track_more_902")
        more.requestFocus()
        more.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        val goToAlbum = composeRule.onNodeWithContentDescription("Go to album")
        goToAlbum.assertIsFocused()
        goToAlbum.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        assertEquals(listOf(11L), openedAlbums)
        composeRule.onNodeWithTag("album_details").assertExists()
        composeRule.onNodeWithTag("album_play").assertIsFocused()

        composeRule.pressBack()

        composeRule.onNodeWithTag("album_details").assertDoesNotExist()
        composeRule.onNodeWithTag("track_more_902").assertIsFocused()
    }

    @Test
    fun backOnTheMenuClosesTheMenuNotThePaneAndRestoresMore() {
        setContent()

        val more = composeRule.onNodeWithTag("track_more_902")
        more.requestFocus()
        more.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("more_menu").assertExists()

        composeRule.pressBack()

        composeRule.onNodeWithTag("more_menu").assertDoesNotExist()
        composeRule.onNodeWithTag("tracks_list").assertExists()
        composeRule.onNodeWithTag("track_more_902").assertIsFocused()
    }

    @Test
    fun aRowWithNowhereToGoHasAnInertMore() {
        setContent()

        // 905 has neither album nor musician on the wire.
        scrollTracksTo("track_more_905")
        composeRule.onNodeWithTag("track_more_905").requestFocus()
        composeRule.onNodeWithTag("track_more_905").performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("more_menu").assertDoesNotExist()
        composeRule.onNodeWithTag("track_more_905").assertIsFocused()
    }
}
