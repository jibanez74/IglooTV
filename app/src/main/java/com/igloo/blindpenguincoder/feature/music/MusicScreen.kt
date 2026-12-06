package com.igloo.blindpenguincoder.feature.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.clearedSemanticsIf
import com.igloo.blindpenguincoder.core.ui.countNoun
import com.igloo.blindpenguincoder.core.ui.jsonSaver
import com.igloo.blindpenguincoder.feature.shared.AppendState
import com.igloo.blindpenguincoder.feature.shared.PagedState
import com.igloo.blindpenguincoder.feature.shared.PaneEmpty
import com.igloo.blindpenguincoder.feature.shared.PaneFirstPageError
import com.igloo.blindpenguincoder.feature.shared.PaneFocusHandoffCoordinator
import com.igloo.blindpenguincoder.feature.shared.PaneFocusOwnership
import com.igloo.blindpenguincoder.feature.shared.PaneGrid
import com.igloo.blindpenguincoder.feature.shared.PaneGridSkeleton
import com.igloo.blindpenguincoder.feature.shared.PaneGridWiring
import com.igloo.blindpenguincoder.feature.shared.PaneHeader
import com.igloo.blindpenguincoder.feature.shared.PaneListContent
import com.igloo.blindpenguincoder.feature.shared.PaneRefreshButton
import com.igloo.blindpenguincoder.feature.shared.PaneTabRow
import com.igloo.blindpenguincoder.feature.shared.TabPresentation
import com.igloo.blindpenguincoder.feature.shared.TrackRowColumn
import com.igloo.blindpenguincoder.feature.shared.TrackMenuLayer
import com.igloo.blindpenguincoder.feature.shared.loadedItems
import com.igloo.blindpenguincoder.feature.shared.paneCardlessAnchor
import com.igloo.blindpenguincoder.feature.shared.paneCountLine
import com.igloo.blindpenguincoder.feature.shared.rememberTrackMenu
import com.igloo.blindpenguincoder.feature.shared.showingCountLine
import com.igloo.blindpenguincoder.feature.shared.toPaneListContent
import kotlinx.serialization.Serializable

/** What the Music pane needs from its view model, bundled rather than threaded as ten lambdas. */
data class MusicActions(
    val onRefresh: () -> Unit,
    val onRetryFirstPage: () -> Unit,
    val onRetryAppend: () -> Unit,
    val onLoadMore: () -> Unit,
    /** A tab taking focus — debounced by the view model, because a slide crosses every tab. */
    val onSelectTab: (MusicTab) -> Unit,
    /** A press on a tab: deliberate, so it loads at once. */
    val onPressTab: (MusicTab) -> Unit,
    val onPlayTrack: (Long) -> Unit,
    val onPlayAll: () -> Unit,
    val onShuffleAll: () -> Unit,
    val onToggleLike: (Long) -> Unit,
)

/**
 * Which row and which of its three controls the Tracks tab last had focus on, so a return —
 * from the player, or from an album opened through More — lands on the exact control that led
 * away.
 */
@Serializable
data class TrackFocusMemory(val id: Long, val column: TrackRowColumn) {
    companion object {
        val Saver = jsonSaver<TrackFocusMemory>()
    }
}

/**
 * The music library index (docs/design-system.md section 11.5): a heading with the selected
 * section's count and a Refresh action, a tab strip (Musicians · Albums · Tracks), and one
 * infinite-scrolling surface per section — circular cards, square cards, or the flat track list
 * with letter headers and Play all / Shuffle all above it. Every section keeps its own pages,
 * scroll position and focus memory, so a switch shows what the section already holds and can
 * never fail.
 *
 * The focus contract is the Movies pane's: [contentStartRequester] lands on the selected
 * section's entry item, the strip is one press above it and the header a press above that, the
 * left column exits to the spine, the right edge is pinned, and the cardless states move the
 * anchor to whatever the section draws instead. [returnRequester] rides the entry item — on the
 * Tracks tab, the remembered control of the entry row — so an overlay's Back lands exactly
 * where the user left.
 */
@Composable
fun MusicScreen(
    state: MusicUiState,
    likes: TrackLikesUiState,
    actions: MusicActions,
    contentInset: PaddingValues,
    musiciansGridState: LazyGridState,
    albumsGridState: LazyGridState,
    tracksListState: LazyListState,
    contentStartRequester: FocusRequester,
    navigationRequester: FocusRequester,
    returnRequester: FocusRequester,
    lastFocusedMusicianId: Long?,
    onMusicianFocused: (Long) -> Unit,
    lastFocusedAlbumId: Long?,
    onAlbumFocused: (Long) -> Unit,
    lastFocusedTrack: TrackFocusMemory?,
    onTrackFocused: (TrackFocusMemory) -> Unit,
    onMusicianSelected: (Long) -> Unit,
    onAlbumSelected: (Long) -> Unit,
    spokenAccessibilityEnabled: Boolean,
) {
    val columns = IglooTheme.layout.gridColumns
    val tab = state.tab
    val paged = when (tab) {
        MusicTab.Musicians -> state.musicians
        MusicTab.Albums -> state.albums
        MusicTab.Tracks -> state.tracks
    }
    val content = paged.content.toPaneListContent()
    val refreshRequester = remember { FocusRequester() }
    val tabRowRequester = remember { FocusRequester() }
    val playAllRequester = remember { FocusRequester() }
    val shuffleAllRequester = remember { FocusRequester() }
    val firstItemRequester = remember { FocusRequester() }
    val cardlessHandoffRequester = remember { FocusRequester() }
    val focusOwnership = remember { PaneFocusOwnership(MUSIC_TAB_FOCUS_KEYS) }
    // The Tracks tab's action row exists only over a populated list; the strip's way down and
    // the first row's way up follow whether it is composed.
    val trackActionsShown = tab == MusicTab.Tracks && content is PaneListContent.Populated
    var lastFocusedTrackAction by remember { mutableStateOf(playAllRequester) }
    val contentUp = if (trackActionsShown) lastFocusedTrackAction else tabRowRequester
    // The row whose More menu is open; the menu is the pane's last child, over everything.
    val trackMenu = rememberTrackMenu(tab)
    val headerNotice = state.notice ?: likes.notice

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            // No horizontal padding here: each surface carries the pane's gutter as content
            // padding so the scroll surface spans the panel (section 8.3).
            modifier = Modifier
                .fillMaxSize()
                .testTag("music_body")
                .clearedSemanticsIf(trackMenu.isOpen),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
        ) {
            PaneHeader(
                title = "Music",
                countText = paneCountLine(state.selectedTotal, tab::noun),
                countDescription = spokenCount(
                    tab,
                    state.selectedTotal,
                    state.selectedLoadedCount,
                    paged.append,
                ),
                countTag = "music_count",
                notice = headerNotice,
                contentInset = contentInset,
                noticeTag = "music_notice",
            ) {
                PaneRefreshButton(
                    refreshing = state.refreshing,
                    semanticLabel = "Refresh the music library",
                    onRefresh = actions.onRefresh,
                    modifier = Modifier
                        .focusRequester(refreshRequester)
                        .onFocusChanged {
                            focusOwnership.onChromeFocusChanged(REFRESH_FOCUS_KEY, it.isFocused)
                        }
                        // Down is wired to the *selected* tab: tabs select on focus, and a spatial
                        // search would land on whichever tab happens to sit beneath and switch
                        // to it.
                        .focusProperties {
                            left = navigationRequester
                            down = tabRowRequester
                        },
                )
            }

            PaneTabRow(
                tabs = MusicTab.entries,
                selected = tab,
                presentation = { it.presentation },
                testTag = "music_tabs",
                contentInset = contentInset,
                tabRowRequester = tabRowRequester,
                navigationRequester = navigationRequester,
                upRequester = refreshRequester,
                downRequester = if (trackActionsShown) playAllRequester else contentStartRequester,
                onSelectTab = actions.onSelectTab,
                onPressTab = actions.onPressTab,
                onFocusChanged = focusOwnership::onChromeFocusChanged,
            )

            if (trackActionsShown) {
                TrackActionsRow(
                    shufflePending = state.shufflePending,
                    contentInset = contentInset,
                    playAllRequester = playAllRequester,
                    shuffleAllRequester = shuffleAllRequester,
                    navigationRequester = navigationRequester,
                    tabRowRequester = tabRowRequester,
                    contentStartRequester = contentStartRequester,
                    onActionFocused = { lastFocusedTrackAction = it },
                    onFocusChanged = focusOwnership::onChromeFocusChanged,
                    onPlayAll = actions.onPlayAll,
                    onShuffleAll = actions.onShuffleAll,
                )
            }

            val cardlessAnchor = Modifier.paneCardlessAnchor(
                contentStartRequester = contentStartRequester,
                returnRequester = returnRequester,
                cardlessHandoffRequester = cardlessHandoffRequester,
                navigationRequester = navigationRequester,
                upRequester = contentUp,
                focusOwnership = focusOwnership,
            )

            PaneFocusHandoffCoordinator(
                resetKey = tab,
                content = content,
                contentGeneration = paged.contentGeneration,
                scrollToTop = {
                    when (tab) {
                        MusicTab.Musicians -> musiciansGridState.scrollToItem(0)
                        MusicTab.Albums -> albumsGridState.scrollToItem(0)
                        MusicTab.Tracks -> tracksListState.scrollToItem(0)
                    }
                },
                firstItemRequester = firstItemRequester,
                cardlessHandoffRequester = cardlessHandoffRequester,
                focusOwnership = focusOwnership,
                screenReader = spokenAccessibilityEnabled,
            )

            when (content) {
                PaneListContent.Loading -> when (tab) {
                    MusicTab.Tracks -> TracksListSkeleton(
                        contentInset = contentInset,
                        anchorModifier = cardlessAnchor,
                    )

                    else -> PaneGridSkeleton(
                        columns = columns,
                        contentInset = contentInset,
                        loadingLabel = "Loading ${tab.presentation.semanticLabel.lowercase()}",
                        anchorModifier = cardlessAnchor,
                        cardAspect = IglooTheme.layout.albumAspect,
                        artworkRadius = tab.artworkRadius(),
                    )
                }

                is PaneListContent.Error -> PaneFirstPageError(
                    message = content.message,
                    retryLabel = "Retry loading ${tab.presentation.semanticLabel.lowercase()}",
                    onRetry = actions.onRetryFirstPage,
                    anchorModifier = cardlessAnchor,
                    contentInset = contentInset,
                )

                PaneListContent.Empty -> PaneEmpty(
                    icon = tab.emptyIcon(),
                    message = tab.emptyMessage(),
                    anchorModifier = cardlessAnchor,
                    contentInset = contentInset,
                )

                is PaneListContent.Populated -> {
                    val grid = PaneGridWiring(
                        contentInset = contentInset,
                        contentStartRequester = contentStartRequester,
                        navigationRequester = navigationRequester,
                        returnRequester = returnRequester,
                        firstItemRequester = firstItemRequester,
                        upRequester = contentUp,
                        focusOwnership = focusOwnership,
                        screenReader = spokenAccessibilityEnabled,
                        onLoadMore = actions.onLoadMore,
                        onRetryAppend = actions.onRetryAppend,
                    )
                    when (tab) {
                        MusicTab.Musicians -> MusicCardGrid(
                            tab = tab,
                            paged = state.musicians,
                            refreshing = state.refreshing,
                            gridState = musiciansGridState,
                            lastFocusedId = lastFocusedMusicianId,
                            onItemFocused = onMusicianFocused,
                            wiring = grid,
                            testTag = "musicians_grid",
                            cardTag = { "musician_card_${it.id}" },
                            retryLabel = "Retry loading more musicians",
                            itemId = { it.id },
                        ) { musician, modifier ->
                            MusicianCard(
                                musician = musician,
                                onClick = { onMusicianSelected(musician.id) },
                                width = Dp.Unspecified,
                                modifier = modifier,
                            )
                        }

                        MusicTab.Albums -> MusicCardGrid(
                            tab = tab,
                            paged = state.albums,
                            refreshing = state.refreshing,
                            gridState = albumsGridState,
                            lastFocusedId = lastFocusedAlbumId,
                            onItemFocused = onAlbumFocused,
                            wiring = grid,
                            testTag = "albums_grid",
                            cardTag = { "album_card_${it.id}" },
                            retryLabel = "Retry loading more albums",
                            itemId = { it.id },
                        ) { album, modifier ->
                            AlbumCard(
                                album = album,
                                onClick = { onAlbumSelected(album.id) },
                                width = Dp.Unspecified,
                                modifier = modifier,
                            )
                        }

                        MusicTab.Tracks -> TracksList(
                            entries = state.tracks.loadedItems().orEmpty(),
                            likes = likes,
                            paged = state.tracks,
                            refreshing = state.refreshing,
                            listState = tracksListState,
                            contentInset = contentInset,
                            contentStartRequester = contentStartRequester,
                            navigationRequester = navigationRequester,
                            returnRequester = returnRequester,
                            firstItemRequester = firstItemRequester,
                            menuReturnRequester = trackMenu.returnRequester,
                            menuOpenFor = trackMenu.openFor,
                            upRequester = contentUp,
                            lastFocusedTrack = lastFocusedTrack,
                            onTrackFocused = onTrackFocused,
                            focusOwnership = focusOwnership,
                            onLoadMore = actions.onLoadMore,
                            onRetryAppend = actions.onRetryAppend,
                            onPlayTrack = actions.onPlayTrack,
                            onToggleLike = actions.onToggleLike,
                            onOpenMore = trackMenu::open,
                        )
                    }
                }
            }
        }

        // Last child, over the body, like every anchored menu.
        TrackMenuLayer(trackMenu, onGoToAlbum = onAlbumSelected, onGoToArtist = onMusicianSelected)
    }
}

/** The Musicians and Albums tabs' paged card grid; the Search pane's category grids are its twin. */
@Composable
private fun <T> MusicCardGrid(
    tab: MusicTab,
    paged: PagedState<T>,
    refreshing: Boolean,
    gridState: LazyGridState,
    lastFocusedId: Long?,
    onItemFocused: (Long) -> Unit,
    wiring: PaneGridWiring,
    testTag: String,
    cardTag: (T) -> String,
    retryLabel: String,
    itemId: (T) -> Long,
    card: @Composable (item: T, modifier: Modifier) -> Unit,
) {
    PaneGrid(
        items = paged.loadedItems().orEmpty(),
        itemId = itemId,
        testTag = testTag,
        cardTag = cardTag,
        paged = paged,
        refreshing = refreshing,
        columns = IglooTheme.layout.gridColumns,
        gridState = gridState,
        screenReader = wiring.screenReader,
        contentInset = wiring.contentInset,
        contentStartRequester = wiring.contentStartRequester,
        navigationRequester = wiring.navigationRequester,
        returnRequester = wiring.returnRequester,
        firstItemRequester = wiring.firstItemRequester,
        upRequester = wiring.upRequester,
        lastFocusedId = lastFocusedId,
        onItemFocused = onItemFocused,
        focusOwnership = wiring.focusOwnership,
        onLoadMore = wiring.onLoadMore,
        onRetryAppend = wiring.onRetryAppend,
        retryLabel = retryLabel,
        cardAspect = IglooTheme.layout.albumAspect,
        artworkRadius = tab.artworkRadius(),
        card = card,
    )
}

internal val MusicTab.presentation: TabPresentation
    get() = when (this) {
        MusicTab.Musicians -> TabPresentation("Musicians", "Musicians", "music_tab_musicians")
        MusicTab.Albums -> TabPresentation("Albums", "Albums", "music_tab_albums")
        MusicTab.Tracks -> TabPresentation("Tracks", "Tracks", "music_tab_tracks")
    }

/** The chrome keys the tab strip reports under; see [PaneFocusOwnership.tabFocused]. */
private val MUSIC_TAB_FOCUS_KEYS: Set<String> =
    MusicTab.entries.mapTo(mutableSetOf()) { it.presentation.key }

/**
 * Play all and Shuffle all over a populated track list. Play all steps back while Shuffle all
 * holds focus (the action-row recess rule). Shuffle all shows its wait on itself — a label
 * swap, never a spinner — and stays enabled so the focused node survives the request.
 */
@Composable
private fun TrackActionsRow(
    shufflePending: Boolean,
    contentInset: PaddingValues,
    playAllRequester: FocusRequester,
    shuffleAllRequester: FocusRequester,
    navigationRequester: FocusRequester,
    tabRowRequester: FocusRequester,
    contentStartRequester: FocusRequester,
    onActionFocused: (FocusRequester) -> Unit,
    onFocusChanged: (String, Boolean) -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
) {
    var rowHasFocus by remember { mutableStateOf(false) }
    var playAllFocused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .padding(contentInset)
            .onFocusChanged { rowHasFocus = it.hasFocus },
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
    ) {
        IglooButton(
            text = "Play all",
            onClick = onPlayAll,
            icon = IglooIcons.Play,
            semanticLabel = "Play all tracks",
            recessed = rowHasFocus && !playAllFocused,
            modifier = Modifier
                .testTag("music_play_all")
                .focusRequester(playAllRequester)
                .focusProperties {
                    left = navigationRequester
                    right = shuffleAllRequester
                    up = tabRowRequester
                    down = contentStartRequester
                }
                .onFocusChanged {
                    playAllFocused = it.isFocused
                    onFocusChanged(PLAY_ALL_FOCUS_KEY, it.isFocused)
                    if (it.isFocused) onActionFocused(playAllRequester)
                },
        )
        IglooButton(
            text = if (shufflePending) SHUFFLING_LABEL else SHUFFLE_ALL_LABEL,
            labelVariants = listOf(SHUFFLE_ALL_LABEL, SHUFFLING_LABEL),
            onClick = onShuffleAll,
            variant = IglooButtonVariant.Ghost,
            icon = IglooIcons.Shuffle,
            semanticLabel = "Shuffle all tracks",
            stateDescription = "Loading".takeIf { shufflePending },
            modifier = Modifier
                .testTag("music_shuffle_all")
                .focusRequester(shuffleAllRequester)
                .focusProperties {
                    left = playAllRequester
                    right = FocusRequester.Cancel
                    up = tabRowRequester
                    down = contentStartRequester
                }
                .onFocusChanged {
                    onFocusChanged(SHUFFLE_ALL_FOCUS_KEY, it.isFocused)
                    if (it.isFocused) onActionFocused(shuffleAllRequester)
                },
        )
    }
}

@Composable
private fun MusicTab.artworkRadius(): Dp = when (this) {
    MusicTab.Musicians -> IglooTheme.radius.pill
    else -> IglooTheme.radius.lg
}

private fun MusicTab.noun(count: Long): String = countNoun(
    count,
    when (this) {
        MusicTab.Musicians -> "musician"
        MusicTab.Albums -> "album"
        MusicTab.Tracks -> "track"
    },
)

private fun MusicTab.emptyIcon(): ImageVector = when (this) {
    MusicTab.Musicians -> IglooIcons.Person
    else -> IglooIcons.Music
}

internal fun MusicTab.emptyMessage(): String =
    "No ${noun(2)} in your library yet. Add a music folder on the server and run a scan."

private fun spokenCount(tab: MusicTab, total: Long?, loadedCount: Int?, append: AppendState): String =
    when {
        total == null -> "Loading the music library"
        loadedCount == null -> paneCountLine(total, tab::noun)
        else -> showingCountLine(loadedCount, total, tab.noun(total), tab.noun(2), append)
    }

private const val SHUFFLE_ALL_LABEL = "Shuffle all"
private const val SHUFFLING_LABEL = "Shuffling…"

private const val REFRESH_FOCUS_KEY = "music_refresh"
private const val PLAY_ALL_FOCUS_KEY = "music_play_all"
private const val SHUFFLE_ALL_FOCUS_KEY = "music_shuffle_all"
