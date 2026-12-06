package com.igloo.blindpenguincoder.feature.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequester.Companion.Cancel
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.SectionHeading
import com.igloo.blindpenguincoder.core.ui.clearedSemanticsIf
import com.igloo.blindpenguincoder.feature.shared.DetailChip
import com.igloo.blindpenguincoder.feature.shared.FactsSection
import com.igloo.blindpenguincoder.feature.shared.TrackRowRequesters

// §11.5.1
@Composable
internal fun AlbumDetailsSections(
    album: AlbumDetailsUi,
    likes: TrackLikesUiState,
    artistRequesters: List<FocusRequester>,
    trackRequesters: List<TrackRowRequesters>,
    factsRequester: FocusRequester,
    upFromBelow: FocusRequester?,
    playReturnRow: Int?,
    playReturnRequester: FocusRequester,
    onOpenMusician: ((Long) -> Unit)?,
    onPlayTrack: (Int) -> Unit,
    onToggleLike: (Long) -> Unit,
    onOpenMore: (Int, Rect) -> Unit,
    contentInset: PaddingValues,
) {
    var lastFocusedArtist by remember(artistRequesters) { mutableStateOf(artistRequesters.firstOrNull()) }
    val upFromRows = lastFocusedArtist ?: upFromBelow
    if (album.artists.isNotEmpty()) {
        ArtistsSection(
            artists = album.artists,
            requesters = artistRequesters,
            upRequester = upFromBelow,
            downRequester = trackRequesters.firstOrNull()?.play ?: factsRequester,
            onArtistFocused = { lastFocusedArtist = it },
            onOpenMusician = onOpenMusician,
            modifier = Modifier.padding(contentInset),
        )
    }
    MusicDetailsTrackList(
        heading = "Track List",
        emptyText = "No tracks in this album",
        isEmpty = album.discs.isEmpty(),
        likes = likes,
        trackRequesters = trackRequesters,
        upRequester = upFromRows,
        downRequester = factsRequester,
        playReturnRow = playReturnRow,
        playReturnRequester = playReturnRequester,
        canOpenAlbum = false,
        canOpenArtist = onOpenMusician != null,
        onPlayTrack = onPlayTrack,
        onToggleLike = onToggleLike,
        onOpenMore = onOpenMore,
        modifier = Modifier.padding(contentInset),
    ) { row ->
        var rowIndex = 0
        album.discs.forEach { disc ->
            if (album.hasMultipleDiscs) {
                // A TV screen reader never reaches this; the disc is folded into its first row at
                // mapping time.
                IglooText(
                    text = "Disc ${disc.disc}",
                    style = IglooTheme.typography.label,
                    color = IglooTheme.colors.mutedForeground,
                    modifier = Modifier
                        .padding(top = IglooTheme.spacing.sm)
                        .clearAndSetSemantics { },
                )
            }
            disc.tracks.forEach { track -> row(rowIndex++, track) }
        }
    }
    FactsSection(
        heading = "Album Details",
        tag = "album_details_facts",
        facts = album.facts,
        description = album.factsDescription,
        requester = factsRequester,
        upRequester = trackRequesters.lastOrNull()?.play ?: upFromRows,
        valueMaxLines = 2,
        modifier = Modifier.padding(contentInset),
    )
}

// Display-only chips when [requesters] is empty: a control that does nothing is worse than none.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArtistsSection(
    artists: List<AlbumArtistUi>,
    requesters: List<FocusRequester>,
    upRequester: FocusRequester?,
    downRequester: FocusRequester,
    onArtistFocused: (FocusRequester) -> Unit,
    onOpenMusician: ((Long) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val actionable = onOpenMusician != null && requesters.size == artists.size
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("album_artists")
            .clearedSemanticsIf(!actionable),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        SectionHeading(if (artists.size == 1) "Artist" else "Artists")
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
        ) {
            artists.forEachIndexed { index, artist ->
                if (actionable) {
                    IglooButton(
                        text = artist.name,
                        onClick = { artist.id?.let(onOpenMusician) },
                        variant = IglooButtonVariant.Ghost,
                        semanticLabel = artist.name,
                        actionLabel = "Open ${artist.name}",
                        modifier = Modifier
                            .testTag("album_artist_${artist.id}")
                            .focusRequester(requesters[index])
                            .focusProperties {
                                up = upRequester ?: Cancel
                                down = downRequester
                                left = requesters.getOrNull(index - 1) ?: Cancel
                                right = requesters.getOrNull(index + 1) ?: Cancel
                            }
                            .onFocusChanged { if (it.isFocused) onArtistFocused(requesters[index]) },
                    )
                } else {
                    DetailChip(text = artist.name, overMedia = false)
                }
            }
        }
    }
}

