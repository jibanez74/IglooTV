package com.igloo.blindpenguincoder.feature.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestIglooApp
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.focusAndPress
import com.igloo.blindpenguincoder.pressBack
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testAlbumDetails
import com.igloo.blindpenguincoder.testAlbums
import com.igloo.blindpenguincoder.testHomeShows
import com.igloo.blindpenguincoder.testHomeState
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §6.3, §11.5.1
@RunWith(AndroidJUnit4::class)
class AlbumDetailsFocusTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var albumDetailsState by mutableStateOf(AlbumDetailsUiState())
    private val opened = mutableListOf<Long>()
    private val openedMusicians = mutableListOf<Long>()

    private fun setShellContent(
        initialAlbumDetails: AlbumDetailsUiState = AlbumDetailsUiState(),
        // Explicit, never the ambient default: the Shield test device runs TalkBack, and this
        // suite pins the chain without the reading stops.
        spokenAccessibilityEnabled: Boolean = false,
        openLoads: (Long) -> DetailsState<AlbumDetailsUi> = { id ->
            DetailsState.Loaded(testAlbumDetails(id = id))
        },
    ) {
        albumDetailsState = initialAlbumDetails
        opened.clear()
        openedMusicians.clear()
        composeRule.setIglooContent {
            TestIglooApp(
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                // Hero hidden so the rails own the pane's entry anchor.
                home = testHomeState(latestAlbums = testAlbums, latestShows = testHomeShows),
                albumDetails = albumDetailsState,
                onAlbumSelected = { albumId ->
                    opened += albumId
                    albumDetailsState = AlbumDetailsUiState(
                        openAlbumId = albumId,
                        details = openLoads(albumId),
                    )
                },
                onCloseDetails = {
                    albumDetailsState = AlbumDetailsUiState()
                },
                onMusicianSelected = { musicianId ->
                    openedMusicians += musicianId
                    albumDetailsState = AlbumDetailsUiState()
                },
            )
        }
        composeRule.waitForIdle()
    }

    private fun loadedState() = testAlbumDetails().let { album ->
        AlbumDetailsUiState(openAlbumId = album.id, details = DetailsState.Loaded(album))
    }

    private fun openAlbumCard(id: Long) = composeRule.focusAndPress("album_card_$id")

    @Test
    fun openingFromAnAlbumCardLandsFocusOnPlayAlbum() {
        setShellContent()

        openAlbumCard(11)

        assertEquals(listOf(11L), opened)
        composeRule.onNodeWithTag("album_play").assertIsFocused()
    }

    @Test
    fun underAScreenReaderThePageLandsOnTheHeroSummary() {
        setShellContent(loadedState(), spokenAccessibilityEnabled = true)

        val summary = composeRule.onNodeWithTag("album_hero_info")
        summary.assertIsFocused()
        summary.performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("album_play").assertIsFocused()
        composeRule.onNodeWithTag("album_play").performKeyInput { pressKey(Key.DirectionUp) }
        summary.assertIsFocused()
    }

    @Test
    fun theSkeletonHoldsTheAnchorThroughTheLoadedSwap() {
        setShellContent(openLoads = { DetailsState.Loading })

        openAlbumCard(11)

        composeRule.onNodeWithContentDescription("Loading album details").assertIsFocused()

        albumDetailsState = albumDetailsState.copy(
            details = DetailsState.Loaded(testAlbumDetails(id = 11)),
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("album_play").assertIsFocused()
    }

    @Test
    fun backClosesTheOverlayAndRestoresTheOriginatingCard() {
        setShellContent()

        // Not the rail's first card, so a restore to the entry anchor would fail.
        openAlbumCard(12)
        composeRule.onNodeWithTag("album_play").assertIsFocused()

        composeRule.pressBack()

        composeRule.onNodeWithTag("album_details").assertDoesNotExist()
        composeRule.onNodeWithTag("album_card_12").assertIsFocused()
    }

    @Test
    fun downWalksActionsThenEveryTrackRowThenTheFactsPanel() {
        setShellContent(loadedState())

        val play = composeRule.onNodeWithTag("album_play")
        play.requestFocus()
        play.assertIsFocused()
        play.performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("album_artist_4").assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("track_play_901").assertIsFocused()
        composeRule.onNodeWithTag("track_play_901")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("track_play_902").assertIsFocused()
        composeRule.onNodeWithTag("track_play_902")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("track_play_903").assertIsFocused()
        composeRule.onNodeWithTag("track_play_903")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("album_details_facts").assertIsFocused()

        composeRule.onNodeWithTag("album_details_facts")
            .performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("track_play_903").assertIsFocused()
    }

    @Test
    fun aRowsThreeActionsChainRightAndVerticalMovesKeepTheirColumn() {
        setShellContent(loadedState())

        val play = composeRule.onNodeWithTag("track_play_901")
        play.requestFocus()
        play.performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("track_like_901").assertIsFocused()
        composeRule.onNodeWithTag("track_like_901")
            .performKeyInput { pressKey(Key.DirectionRight) }
        val more = composeRule.onNodeWithTag("track_more_901")
        more.assertIsFocused()
        more.performKeyInput { pressKey(Key.DirectionRight) }
        more.assertIsFocused()

        more.performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("track_more_902").assertIsFocused()
        composeRule.onNodeWithTag("track_more_902")
            .performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithTag("track_like_902").assertIsFocused()
        composeRule.onNodeWithTag("track_like_902")
            .performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("track_like_901").assertIsFocused()
        composeRule.onNodeWithTag("track_like_901")
            .performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithTag("album_artist_4").assertIsFocused()
    }

    @Test
    fun upFromTheFirstRowReturnsToTheLastFocusedAction() {
        setShellContent(loadedState())

        val play = composeRule.onNodeWithTag("album_play")
        play.requestFocus()
        play.performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("album_shuffle").assertIsFocused()
        composeRule.onNodeWithTag("album_shuffle")
            .performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("album_artist_4").assertIsFocused()

        composeRule.onNodeWithTag("album_artist_4")
            .performKeyInput { pressKey(Key.DirectionUp) }

        composeRule.onNodeWithTag("album_shuffle").assertIsFocused()
    }

    @Test
    fun noDirectionEscapesIntoTheShellUnderneath() {
        setShellContent(loadedState())

        val play = composeRule.onNodeWithTag("album_play")
        play.requestFocus()
        // Without a spoken screen reader there is no hero reading stop, so up is pinned.
        play.performKeyInput { pressKey(Key.DirectionUp) }
        play.assertIsFocused()
        play.performKeyInput { pressKey(Key.DirectionLeft) }
        play.assertIsFocused()

        play.performKeyInput { pressKey(Key.DirectionRight) }
        val shuffle = composeRule.onNodeWithTag("album_shuffle")
        shuffle.assertIsFocused()
        shuffle.performKeyInput { pressKey(Key.DirectionRight) }
        shuffle.assertIsFocused()

        val rowPlay = composeRule.onNodeWithTag("track_play_901")
        rowPlay.requestFocus()
        rowPlay.performKeyInput { pressKey(Key.DirectionLeft) }
        rowPlay.assertIsFocused()
        val rowMore = composeRule.onNodeWithTag("track_more_901")
        rowMore.requestFocus()
        rowMore.performKeyInput { pressKey(Key.DirectionRight) }
        rowMore.assertIsFocused()

        val facts = composeRule.onNodeWithTag("album_details_facts")
        facts.requestFocus()
        facts.performKeyInput { pressKey(Key.DirectionDown) }
        facts.assertIsFocused()
        facts.performKeyInput { pressKey(Key.DirectionLeft) }
        facts.assertIsFocused()
        facts.performKeyInput { pressKey(Key.DirectionRight) }
        facts.assertIsFocused()
    }

    @Test
    fun theArtistChipsJoinTheChainAndOpenTheArtist() {
        setShellContent(loadedState())

        val play = composeRule.onNodeWithTag("album_play")
        play.requestFocus()
        play.performKeyInput { pressKey(Key.DirectionDown) }
        val chip = composeRule.onNodeWithTag("album_artist_4")
        chip.assertIsFocused()
        chip.performKeyInput { pressKey(Key.DirectionLeft) }
        chip.assertIsFocused()
        chip.performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("track_play_901").assertIsFocused()
        composeRule.onNodeWithTag("track_play_901").performKeyInput { pressKey(Key.DirectionUp) }
        chip.assertIsFocused()

        chip.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        assertEquals(listOf(4L), openedMusicians)
    }

    @Test
    fun moreOffersGoToArtist() {
        setShellContent(loadedState())

        val more = composeRule.onNodeWithTag("track_more_901")
        more.requestFocus()
        more.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()

        val goToArtist = composeRule.onNodeWithContentDescription("Go to artist")
        goToArtist.assertIsFocused()
        goToArtist.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitForIdle()
        assertEquals(listOf(4L), openedMusicians)
    }

    @Test
    fun theErrorStateOffersAPinnedFocusedRetry() {
        setShellContent(
            AlbumDetailsUiState(
                openAlbumId = 11,
                details = DetailsState.Error("Couldn't load this album."),
            ),
        )

        val retry = composeRule.onNodeWithContentDescription("Retry loading album details")
        retry.assertIsFocused()
        retry.performKeyInput { pressKey(Key.DirectionUp) }
        retry.assertIsFocused()
        retry.performKeyInput { pressKey(Key.DirectionDown) }
        retry.assertIsFocused()
        retry.performKeyInput { pressKey(Key.DirectionLeft) }
        retry.assertIsFocused()
        retry.performKeyInput { pressKey(Key.DirectionRight) }
        retry.assertIsFocused()
    }

    // §11.4.1
    @Test
    fun theHeroStaysWholeWhenPlayTakesEntryFocus() {
        setShellContent()
        openAlbumCard(11)

        composeRule.onNodeWithTag("album_play").assertIsFocused()
        composeRule.onNodeWithTag("details_hero").assertTopPositionInRootIsEqualTo(0.dp)
    }
}
