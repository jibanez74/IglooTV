package com.igloo.blindpenguincoder.feature.watchrooms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleStartEffect
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.navigation.IglooDestination
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.ui.SkeletonAnchor
import com.igloo.blindpenguincoder.core.ui.countNoun
import com.igloo.blindpenguincoder.core.ui.countPhrase
import com.igloo.blindpenguincoder.core.ui.withRequester
import com.igloo.blindpenguincoder.feature.shared.MediaCards
import com.igloo.blindpenguincoder.feature.shared.PaneCardGrid
import com.igloo.blindpenguincoder.feature.shared.PaneFirstPageError
import com.igloo.blindpenguincoder.feature.shared.PaneFocusHandoffCoordinator
import com.igloo.blindpenguincoder.feature.shared.PaneFocusOwnership
import com.igloo.blindpenguincoder.feature.shared.PaneGridWiring
import com.igloo.blindpenguincoder.feature.shared.PaneHeader
import com.igloo.blindpenguincoder.feature.shared.PaneListContent
import com.igloo.blindpenguincoder.feature.shared.PaneRefreshButton
import com.igloo.blindpenguincoder.feature.shared.PaneSkeletonGrid
import com.igloo.blindpenguincoder.feature.shared.cardlessAnchor
import com.igloo.blindpenguincoder.feature.shared.paneCountLine
import com.igloo.blindpenguincoder.feature.shared.toPaneListContent

internal const val REFRESH_ROOMS_LABEL = "Refresh Watch Rooms"
internal const val REFRESH_ROOMS_SPOKEN = "Refresh watch rooms"

// §11.10. Re-read on this pane's start effect, not the host's, which would fetch on every
// foreground. With no rooms the anchor is Refresh, the one control that does anything.
@Composable
fun WatchRoomsScreen(
    state: WatchRoomsUiState,
    actions: WatchRoomsActions,
    contentInset: PaddingValues,
    gridState: LazyGridState,
    contentStartRequester: FocusRequester,
    navigationRequester: FocusRequester,
    returnRequester: FocusRequester,
    lastFocusedId: Long?,
    onItemFocused: (Long) -> Unit,
    onRoomSelected: (Long) -> Unit,
    spokenAccessibilityEnabled: Boolean,
) {
    val content = state.rooms.toPaneListContent()
    val rooms = (state.rooms as? IglooRailState.Loaded)?.items.orEmpty()
    val empty = content is PaneListContent.Empty
    val refreshRequester = remember { FocusRequester() }
    val focusOwnership = remember { PaneFocusOwnership(tabKeys = emptySet()) }

    LifecycleStartEffect(actions) {
        actions.onShown()
        onStopOrDispose { }
    }

    val grid = PaneGridWiring(
        contentInset = contentInset,
        contentStartRequester = contentStartRequester,
        navigationRequester = navigationRequester,
        returnRequester = returnRequester,
        upRequester = refreshRequester,
        focusOwnership = focusOwnership,
        screenReader = spokenAccessibilityEnabled,
    )

    Column(
        // The grid carries the gutter as contentPadding so the scroll spans the panel (§8.3).
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
    ) {
        PaneHeader(
            title = IglooDestination.WatchRooms.label,
            countText = paneCountLine(rooms.size.toLong().takeIf { state.rooms is IglooRailState.Loaded }) {
                countNoun(it, "room")
            },
            countDescription = spokenCount(state.rooms),
            countTag = "watch_rooms_count",
            notice = state.notice,
            contentInset = contentInset,
            focusOwnership = focusOwnership,
            noticeTag = "watch_rooms_notice",
        ) {
            PaneRefreshButton(
                refreshing = state.refreshing,
                semanticLabel = REFRESH_ROOMS_SPOKEN,
                onRefresh = actions.onRefresh,
                label = REFRESH_ROOMS_LABEL,
                restingState = NO_ROOMS_SPOKEN.takeIf { empty },
                modifier = Modifier
                    .focusRequester(refreshRequester)
                    .withRequester(contentStartRequester.takeIf { empty })
                    .withRequester(focusOwnership.cardless.takeIf { empty })
                    .onFocusChanged {
                        focusOwnership.onChromeFocusChanged(REFRESH_FOCUS_KEY, it.isFocused)
                    }
                    .focusProperties {
                        left = navigationRequester
                        up = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                        // With no rooms an unpinned edge lets spatial search leave for the rail's
                        // footer.
                        down = if (empty) FocusRequester.Cancel else contentStartRequester
                    },
            )
        }

        PaneFocusHandoffCoordinator(
            resetKey = Unit,
            content = content,
            contentGeneration = state.contentGeneration,
            scrollToTop = { gridState.scrollToItem(0) },
            firstItemRequester = focusOwnership.firstItem,
            cardlessHandoffRequester = focusOwnership.cardless,
            focusOwnership = focusOwnership,
            silentReconcileGeneration = state.reconcileGeneration,
            containsItem = { _, id -> rooms.any { it.id == id } },
            screenReader = spokenAccessibilityEnabled,
        )

        val columns = IglooTheme.layout.roomGridColumns
        when (content) {
            PaneListContent.Loading -> PaneSkeletonGrid(
                columns = columns,
                contentInset = contentInset,
                anchorCell = {
                    SkeletonAnchor(Modifier.cardlessAnchor(grid), loadingLabel = "Loading watch rooms") { focused, modifier ->
                        WatchRoomCardSkeleton(focused, modifier)
                    }
                },
                textureCell = {
                    WatchRoomCardSkeleton(
                        focused = false,
                        modifier = Modifier.semantics { hideFromAccessibility() },
                    )
                },
            )

            is PaneListContent.Error -> grid.PaneFirstPageError(
                message = content.message,
                retryLabel = "Retry loading watch rooms",
                onRetry = actions.onRefresh,
            )

            PaneListContent.Empty -> WatchRoomsEmptyScene(contentInset)

            PaneListContent.Populated -> grid.PaneCardGrid(
                items = rooms,
                cards = roomCards,
                onSelected = onRoomSelected,
                columns = columns,
                gridState = gridState,
                lastFocusedId = lastFocusedId,
                onItemFocused = onItemFocused,
                testTag = "watch_rooms_grid",
            )
        }
    }
}

private val roomCards = MediaCards(WatchRoomUi::id, { "watch_room_card_$it" }) { room, onClick, modifier, _ ->
    WatchRoomCard(room = room, onClick = onClick, modifier = modifier)
}

// Not the skeleton's "Loading watch rooms": §12 rules out the redundant announcement.
private fun spokenCount(rooms: IglooRailState<WatchRoomUi>): String = when (rooms) {
    IglooRailState.Loading -> "Loading your watch rooms"
    is IglooRailState.Error -> "Watch rooms unavailable"
    is IglooRailState.Loaded -> {
        val count = rooms.items.size.toLong()
        countPhrase(count, "watch room")
    }
}

private const val REFRESH_FOCUS_KEY = "watch_rooms_refresh"
