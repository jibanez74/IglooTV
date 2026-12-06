package com.igloo.blindpenguincoder.feature.music

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.rememberSpokenAccessibilityEnabled
import com.igloo.blindpenguincoder.feature.shared.DetailsHero
import com.igloo.blindpenguincoder.feature.shared.DetailsHeroSkeleton
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.TrackRowRequesters
import com.igloo.blindpenguincoder.feature.shared.heroHeaderModifier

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
    MusicDetailsScaffold(
        state = state,
        paneTitle = loaded?.title ?: "Album details",
        tag = "album_details",
        trackRows = loaded?.discs?.flatMap { it.tracks }.orEmpty(),
        retrySemanticLabel = "Retry loading album details",
        onRetry = onRetry,
        onGoToAlbum = null,
        onGoToArtist = onOpenMusician,
        spokenAccessibilityEnabled = spokenAccessibilityEnabled,
        modifier = modifier,
        skeleton = { anchorRequester ->
            DetailsHeroSkeleton(
                artworkAspect = IglooTheme.layout.albumAspect,
                artworkShape = RoundedCornerShape(IglooTheme.radius.lg),
                anchorWidth = PLAY_ALBUM_STUB_WIDTH.scaled(),
                loadingLabel = "Loading album details",
                anchorRequester = anchorRequester,
                trailingStubWidths = listOf(SHUFFLE_STUB_WIDTH.scaled()),
            )
        },
    ) { album, entryRequester, trackRequesters, onOpenMore ->
        AlbumDetailsContent(
            album = album,
            likes = likes,
            spokenAccessibilityEnabled = spokenAccessibilityEnabled,
            entryRequester = entryRequester,
            playReturnRequester = playReturnRequester,
            trackRequesters = trackRequesters,
            onPlayAlbum = onPlayAlbum,
            onShuffle = onShuffle,
            onPlayTrack = onPlayTrack,
            onToggleLike = onToggleLike,
            onOpenMusician = onOpenMusician,
            onOpenMore = onOpenMore,
        )
    }
}

@Composable
private fun AlbumDetailsContent(
    album: AlbumDetailsUi,
    likes: TrackLikesUiState,
    spokenAccessibilityEnabled: Boolean,
    entryRequester: FocusRequester,
    playReturnRequester: FocusRequester,
    trackRequesters: List<TrackRowRequesters>,
    onPlayAlbum: () -> Unit,
    onShuffle: () -> Unit,
    onPlayTrack: (Int) -> Unit,
    onToggleLike: (Long) -> Unit,
    onOpenMusician: (Long) -> Unit,
    onOpenMore: (Int, Rect) -> Unit,
) {
    val layout = IglooTheme.layout
    // A trackless album composes no action row (web parity): a Play over zero tracks does nothing.
    val trackRows = album.discs.flatMap { it.tracks }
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
            DetailsHero(imageUrl = album.coverUrl, backdropTag = "album_backdrop") { overMedia ->
                MusicDetailsHeader(
                    focus = hero,
                    artworkUrl = album.coverUrl,
                    artworkRadius = IglooTheme.radius.lg,
                    fallbackIcon = IglooIcons.Music,
                    overMedia = overMedia,
                    playReturnRequester = playReturnRequester,
                    downRequester = belowActions,
                    primaryText = "Play Album",
                    primarySemanticLabel = "Play Album",
                    primaryTag = "album_play",
                    shuffleSemanticLabel = "Shuffle album",
                    shuffleTag = "album_shuffle",
                    onPrimary = onPlayAlbum,
                    onShuffle = onShuffle,
                    modifier = Modifier.heroHeaderModifier(this),
                ) { requester, down ->
                    AlbumHeroInfo(album, overMedia, hero.summaryFirst, requester, down)
                }
            }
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

private val PLAY_ALBUM_STUB_WIDTH = 168.dp
