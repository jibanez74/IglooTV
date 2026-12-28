package com.igloo.blindpenguincoder.feature.music

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequester.Companion.Cancel
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.testTag
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooMediaRail
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.ui.rememberSpokenAccessibilityEnabled
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.FactsSection

// §11.5.2
@Composable
fun MusicianDetailsScreen(
    state: DetailsState<MusicianDetailsUi>,
    onRetry: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onPlayTrack: (Int) -> Unit,
    likes: TrackLikesUiState,
    onToggleLike: (Long) -> Unit,
    onOpenAlbum: (Long) -> Unit,
    playReturnRequester: FocusRequester,
    modifier: Modifier = Modifier,
    spokenAccessibilityEnabled: Boolean = rememberSpokenAccessibilityEnabled(),
) {
    val loaded = (state as? DetailsState.Loaded)?.value
    MusicDetailsScaffold(
        state = state,
        page = MusicPage.Musician,
        title = loaded?.name,
        trackRows = loaded?.tracks.orEmpty(),
        onRetry = onRetry,
        onGoToAlbum = onOpenAlbum,
        onGoToArtist = null,
        spokenAccessibilityEnabled = spokenAccessibilityEnabled,
        modifier = modifier,
    ) { musician, entryRequester, trackRequesters, onOpenMore ->
        val layout = IglooTheme.layout
        val hasHeroActions = musician.tracks.isNotEmpty()
        val hasAlbums = musician.albums.isNotEmpty()

        val albumsEntryRequester = remember { FocusRequester() }
        val factsStop = remember { FocusRequester() }
        // §11.4.1
        val hero = rememberMusicHeroFocus(entryRequester, spokenAccessibilityEnabled, hasHeroActions)
        val albumsEntry =
            if (!hero.summaryFirst && !hasHeroActions && hasAlbums) entryRequester else albumsEntryRequester
        val factsRequester =
            if (!hero.summaryFirst && !hasHeroActions && !hasAlbums) entryRequester else factsStop
        var lastFocusedAlbumId by rememberSaveable { mutableStateOf<Long?>(null) }
        val firstRowPlay = trackRequesters.firstOrNull()?.play
        val belowActions = if (hasAlbums) albumsEntry else firstRowPlay ?: factsRequester
        val upFromRail = hero.upFromBelow
        val upFromRows = if (hasAlbums) albumsEntry else upFromRail
        val playReturnRow = hero.launchSite.rowIn(musician.tracks)

        MusicDetailsBody(
            notice = likes.notice,
            noticeTag = "musician_notice",
            hero = {
                MusicDetailsHeader(
                    page = MusicPage.Musician,
                    title = musician.name,
                    artworkUrl = musician.thumbUrl,
                    description = musician.heroInfoDescription,
                    chips = listOf(musician.albumCountText, musician.trackCountText, musician.totalDurationText),
                    genresLine = musician.genresLine,
                    focus = hero,
                    playReturnRequester = playReturnRequester,
                    downRequester = belowActions,
                    onPrimary = onPlayAll,
                    onShuffle = onShuffle,
                )
            },
        ) {
            if (hasAlbums) {
                IglooMediaRail(
                    title = "Discography",
                    state = IglooRailState.Loaded(musician.albums),
                    itemKey = { it.id },
                    entryRequester = albumsEntry,
                    leftFocusRequester = Cancel,
                    lastFocusedKey = lastFocusedAlbumId,
                    onItemFocused = { lastFocusedAlbumId = it },
                    contentInset = PaddingValues(horizontal = layout.safeAreaHorizontal),
                    entryOnly = true,
                    cardAspect = layout.albumAspect,
                ) { album, itemModifier, aspect ->
                    AlbumCard(
                        album = album,
                        onClick = { onOpenAlbum(album.id) },
                        aspect = aspect,
                        modifier = itemModifier
                            .focusProperties {
                                up = upFromRail ?: Cancel
                                down = firstRowPlay ?: factsRequester
                            }
                            .testTag("musician_album_${album.id}"),
                    )
                }
            }

            MusicDetailsTrackList(
                heading = "All Tracks",
                emptyText = "No tracks by this artist",
                isEmpty = musician.tracks.isEmpty(),
                likes = likes,
                trackRequesters = trackRequesters,
                upRequester = upFromRows,
                downRequester = factsRequester,
                playReturnRow = playReturnRow,
                playReturnRequester = playReturnRequester,
                onPlayTrack = { index ->
                    hero.launchSite = PlayLaunchSite.Row(index)
                    onPlayTrack(index)
                },
                onToggleLike = onToggleLike,
                onOpenMore = onOpenMore,
                canOpenAlbum = true,
                canOpenArtist = false,
                modifier = Modifier.padding(horizontal = layout.safeAreaHorizontal),
            ) { row -> musician.tracks.forEachIndexed { index, track -> row(index, track) } }

            FactsSection(
                heading = "Artist Details",
                tag = "musician_details_facts",
                facts = musician.facts,
                description = musician.factsDescription,
                requester = factsRequester,
                upRequester = trackRequesters.lastOrNull()?.play ?: upFromRows,
                valueMaxLines = 4,
                modifier = Modifier.padding(horizontal = layout.safeAreaHorizontal),
            )
        }
    }
}
