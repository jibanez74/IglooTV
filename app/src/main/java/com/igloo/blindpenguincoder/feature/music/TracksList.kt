package com.igloo.blindpenguincoder.feature.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.feature.shared.AppendError
import com.igloo.blindpenguincoder.feature.shared.AppendState
import com.igloo.blindpenguincoder.feature.shared.PagedState
import com.igloo.blindpenguincoder.feature.shared.PaneGridWiring
import com.igloo.blindpenguincoder.feature.shared.Prefetch
import com.igloo.blindpenguincoder.feature.shared.ReturnToEntryWhenLinesAreDropped
import com.igloo.blindpenguincoder.feature.shared.TrackMenuState
import com.igloo.blindpenguincoder.feature.shared.TrackRow
import com.igloo.blindpenguincoder.feature.shared.TrackRowColumn
import com.igloo.blindpenguincoder.feature.shared.TrackRowFocus
import com.igloo.blindpenguincoder.feature.shared.TrackRowRequesters
import com.igloo.blindpenguincoder.feature.shared.TrackRowSkeleton
import com.igloo.blindpenguincoder.feature.shared.asScrollPadding
import com.igloo.blindpenguincoder.feature.shared.loadedItems
import com.igloo.blindpenguincoder.feature.shared.screenReaderScrollEnd

@Composable
internal fun PaneGridWiring.TracksList(
    likes: TrackLikesUiState,
    paged: PagedState<TracksEntry>,
    listState: LazyListState,
    menu: TrackMenuState,
    lastFocusedTrack: TrackFocusMemory?,
    onTrackFocused: (TrackFocusMemory) -> Unit,
    onPlayTrack: (Long) -> Unit,
    onToggleLike: (Long) -> Unit,
) {
    val entries = paged.loadedItems().orEmpty()
    val menuOpenFor = menu.openFor
    val trackIds = remember(entries) { entries.mapNotNull { (it as? TracksEntry.Track)?.track?.id } }
    val entryId = remember(trackIds, lastFocusedTrack) {
        lastFocusedTrack?.id?.takeIf { it in trackIds } ?: trackIds.first()
    }
    val entryColumn = lastFocusedTrack?.column?.takeIf { lastFocusedTrack.id == entryId } ?: TrackRowColumn.Play
    val lastTrackIndex = entries.indexOfLast { it is TracksEntry.Track }
    val firstTrackIndex = entries.indexOfFirst { it is TracksEntry.Track }
    val append = paged.append
    val scope = rememberCoroutineScope()

    Prefetch(paged, entries.size - LIST_PREFETCH_ROWS) {
        listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
    }

    ReturnToEntryWhenLinesAreDropped(entries, { listState.firstVisibleItemIndex }) {
        // The first track is not the first line: its letter header is.
        val entryIndex = entries.indexOfFirst { it is TracksEntry.Track && it.track.id == entryId }
        listState.scrollToItem(if (entryIndex == firstTrackIndex) 0 else entryIndex)
    }

    LazyColumn(
        state = listState,
        contentPadding = contentInset.asScrollPadding(),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.xs),
        modifier = Modifier
            .fillMaxWidth()
            .screenReaderScrollEnd(
                append = append,
                scrollable = listState,
                scope = scope,
                firstVisibleItemIndex = { listState.firstVisibleItemIndex },
                firstVisibleItemScrollOffset = { listState.firstVisibleItemScrollOffset },
                remaining = {
                    val info = listState.layoutInfo
                    info.visibleItemsInfo.firstOrNull { it.index == lastTrackIndex }
                        ?.let { (it.offset + it.size - info.viewportEndOffset).coerceAtLeast(0).toFloat() }
                },
            )
            .testTag("tracks_list"),
    ) {
        itemsIndexed(
            entries,
            key = { _, entry ->
                when (entry) {
                    is TracksEntry.Letter -> "letter_${entry.letter}"
                    is TracksEntry.Track -> "track_${entry.track.id}"
                }
            },
        ) { index, entry ->
            when (entry) {
                // The next row announces the letter, so the visual header stays silent.
                is TracksEntry.Letter -> IglooText(
                    text = entry.letter,
                    style = IglooTheme.typography.titleMedium,
                    color = IglooTheme.colors.primary,
                    modifier = Modifier
                        .padding(
                            start = IglooTheme.spacing.sm,
                            top = if (index == 0) 0.dp else IglooTheme.spacing.md,
                        )
                        .testTag("tracks_letter_${entry.letter}")
                        .clearAndSetSemantics { },
                )

                is TracksEntry.Track -> {
                    val track = entry.track
                    val isEntry = track.id == entryId
                    val requesters = remember { TrackRowRequesters() }
                    val focus = remember(
                        requesters, index, isEntry, entryColumn, menu, menuOpenFor, upRequester, append,
                        firstTrackIndex, lastTrackIndex,
                    ) {
                        TrackRowFocus(
                            requesters = requesters,
                            up = { if (index == firstTrackIndex) upRequester else null },
                            down = {
                                if (index == lastTrackIndex && append !is AppendState.Error) {
                                    FocusRequester.Cancel
                                } else {
                                    null
                                }
                            },
                            left = navigationRequester,
                            riders = { column ->
                                listOfNotNull(
                                    focusOwnership.firstItem.takeIf { index == firstTrackIndex && column == TrackRowColumn.Play },
                                    contentStartRequester.takeIf { isEntry && column == TrackRowColumn.Play },
                                    returnRequester.takeIf { isEntry && column == entryColumn },
                                    menu.returnRequester.takeIf { menuOpenFor == track.id && column == TrackRowColumn.More },
                                )
                            },
                        )
                    }
                    TrackRow(
                        track = track,
                        liked = likes.isLiked(track.id),
                        likePending = track.id in likes.pendingIds,
                        focus = focus,
                        onPlay = { onPlayTrack(track.id) },
                        onToggleLike = { onToggleLike(track.id) },
                        onOpenMore = { bounds -> menu.open(track, bounds) },
                        onColumnFocused = { column ->
                            focusOwnership.onItemFocusChanged(track.id, true)
                            onTrackFocused(TrackFocusMemory(track.id, column))
                        },
                        modifier = Modifier.onFocusChanged {
                            if (!it.hasFocus) focusOwnership.onItemFocusChanged(track.id, false)
                        },
                    )
                }
            }
        }

        when (append) {
            AppendState.Idle, AppendState.Loading -> items(
                count = LIST_PREFETCH_ROWS,
                key = { "tail_skeleton_$it" },
            ) { index ->
                TrackRowSkeleton(modifier = Modifier.testTag("tail_skeleton_$index"))
            }

            is AppendState.Error -> item(key = "tail_error") {
                AppendError(append, "Retry loading more tracks")
            }

            AppendState.End -> Unit
        }
    }
}

// The anchor's modifier, not this composable's; lint's naming rule is about the latter.
@Suppress("ModifierParameter")
@Composable
internal fun TracksListSkeleton(
    contentInset: PaddingValues,
    anchorModifier: Modifier,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(contentInset),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.xs),
    ) {
        TrackRowSkeleton(anchorModifier = anchorModifier)
        repeat(LIST_SKELETON_ROWS - 1) { TrackRowSkeleton() }
    }
}

private const val LIST_PREFETCH_ROWS = 6
private const val LIST_SKELETON_ROWS = 8
