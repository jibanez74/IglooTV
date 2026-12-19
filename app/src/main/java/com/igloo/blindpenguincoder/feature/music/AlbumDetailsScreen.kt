package com.igloo.blindpenguincoder.feature.music

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.rememberSpokenAccessibilityEnabled
import com.igloo.blindpenguincoder.feature.shared.DetailsState

// §11.5.1
@Composable
fun AlbumDetailsScreen(
    state: DetailsState<AlbumDetailsUi>,
    onRetry: () -> Unit,
    onPlayAlbum: () -> Unit,
    onShuffle: () -> Unit,
    onPlayTrack: (Int) -> Unit,
    likes: TrackLikesUiState,
    onToggleLike: (Long) -> Unit,
    onOpenMusician: (Long) -> Unit,
    playReturnRequester: FocusRequester,
    modifier: Modifier = Modifier,
    // Parameterized so tests can force both states; TalkBack on a test device would pin it open.
    spokenAccessibilityEnabled: Boolean = rememberSpokenAccessibilityEnabled(),
) {
    val loaded = (state as? DetailsState.Loaded)?.value
    val trackRows = loaded?.discs?.flatMap { it.tracks }.orEmpty()
    MusicDetailsScaffold(
        state = state,
        page = MusicPage.Album,
        title = loaded?.title,
        trackRows = trackRows,
        onRetry = onRetry,
        onGoToAlbum = null,
        onGoToArtist = onOpenMusician,
        spokenAccessibilityEnabled = spokenAccessibilityEnabled,
        modifier = modifier,
    ) { album, entryRequester, trackRequesters, onOpenMore ->
        val layout = IglooTheme.layout
        // A trackless album composes no action row (web parity): a Play over zero tracks does nothing.
        val hasHeroActions = trackRows.isNotEmpty()

        // The vertical chain is hand-wired end to end: the shell composed underneath would be a
        // candidate for a spatial search.
        val factsStop = remember { FocusRequester() }
        val hero = rememberMusicHeroFocus(entryRequester, spokenAccessibilityEnabled, hasHeroActions)
        val actionableArtists = album.artists.all { it.id != null }
        val artistRequesters = remember(album.artists.size, actionableArtists) {
            if (actionableArtists) List(album.artists.size) { FocusRequester() } else emptyList()
        }
        val playReturnRow = hero.launchSite.rowIn(trackRows)
        val factsRequester = if (hasHeroActions || hero.summaryFirst) factsStop else entryRequester
        val belowActions = artistRequesters.firstOrNull() ?: trackRequesters.firstOrNull()?.play ?: factsRequester

        MusicDetailsBody(
            notice = likes.notice,
            noticeTag = "album_notice",
            hero = {
                MusicDetailsHeader(
                    page = MusicPage.Album,
                    title = album.title,
                    artistName = album.artistName,
                    artworkUrl = album.coverUrl,
                    description = album.heroInfoDescription,
                    chips = listOfNotNull(album.releaseDateText, album.trackCountText, album.totalDurationText),
                    genresLine = album.genresLine,
                    focus = hero,
                    playReturnRequester = playReturnRequester,
                    downRequester = belowActions,
                    onPrimary = onPlayAlbum,
                    onShuffle = onShuffle,
                )
            },
        ) {
            AlbumDetailsSections(
                album = album,
                likes = likes,
                artistRequesters = artistRequesters,
                trackRequesters = trackRequesters,
                factsRequester = factsRequester,
                upFromBelow = hero.upFromBelow,
                playReturnRow = playReturnRow,
                playReturnRequester = playReturnRequester,
                onOpenMusician = onOpenMusician.takeIf { actionableArtists },
                onPlayTrack = { index ->
                    hero.launchSite = PlayLaunchSite.Row(index)
                    onPlayTrack(index)
                },
                onToggleLike = onToggleLike,
                onOpenMore = onOpenMore,
                contentInset = PaddingValues(horizontal = layout.safeAreaHorizontal),
            )
        }
    }
}
