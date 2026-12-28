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
import com.igloo.blindpenguincoder.feature.shared.LocalPaneTrackMenu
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
import com.igloo.blindpenguincoder.feature.shared.TrackMenuLayer
import com.igloo.blindpenguincoder.feature.shared.TrackRowColumn
import com.igloo.blindpenguincoder.feature.shared.cardlessAnchor
import com.igloo.blindpenguincoder.feature.shared.paneCountLine
import com.igloo.blindpenguincoder.feature.shared.rememberTrackMenu
import com.igloo.blindpenguincoder.feature.shared.showingCountLine
import com.igloo.blindpenguincoder.feature.shared.toPaneListContent
import kotlinx.serialization.Serializable

data class MusicActions(
    val onRefresh: () -> Unit,
    val onRetryFirstPage: () -> Unit,
    val onRetryAppend: () -> Unit,
    val onLoadMore: () -> Unit,
    // Debounced by the view model, because a slide crosses every tab.
    val onSelectTab: (MusicTab) -> Unit,
    val onPressTab: (MusicTab) -> Unit,
    val onPlayTrack: (Long) -> Unit,
    val onPlayAll: () -> Unit,
    val onShuffleAll: () -> Unit,
    val onToggleLike: (Long) -> Unit,
)

@Serializable
data class TrackFocusMemory(val id: Long, val column: TrackRowColumn) {
    companion object {
        val Saver = jsonSaver<TrackFocusMemory>()
    }
}

// §11.5. Each section keeps its own pages, scroll and focus memory, so a switch can never fail.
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
    val tab = state.tab
    val paged = when (tab) {
        MusicTab.Musicians -> state.musicians
        MusicTab.Albums -> state.albums
        MusicTab.Tracks -> state.tracks
    }
    val content = paged.content.toPaneListContent()
    val refreshRequester = remember { FocusRequester() }
    val playAllRequester = remember { FocusRequester() }
    val shuffleAllRequester = remember { FocusRequester() }
    val focusOwnership = remember { PaneFocusOwnership(MUSIC_TAB_FOCUS_KEYS) }
    val trackActionsShown = tab == MusicTab.Tracks && content is PaneListContent.Populated
    var lastFocusedTrackAction by remember { mutableStateOf(playAllRequester) }
    val contentUp = if (trackActionsShown) lastFocusedTrackAction else focusOwnership.selectedTab
    // The menu is the pane's last child, over everything.
    val trackMenu = LocalPaneTrackMenu.current ?: rememberTrackMenu(tab)
    val headerNotice = state.notice ?: likes.notice

    val grid = PaneGridWiring(
        contentInset = contentInset,
        contentStartRequester = contentStartRequester,
        navigationRequester = navigationRequester,
        returnRequester = returnRequester,
        upRequester = contentUp,
        focusOwnership = focusOwnership,
        screenReader = spokenAccessibilityEnabled,
        refreshing = state.refreshing,
        onLoadMore = actions.onLoadMore,
        onRetryAppend = actions.onRetryAppend,
    )

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            // Each surface carries the gutter as content padding so the scroll spans the panel
            // (§8.3).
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
                focusOwnership = focusOwnership,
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
                        // Down goes to the *selected* tab: tabs select on focus, so a spatial
                        // search would switch tabs.
                        .focusProperties {
                            left = navigationRequester
                            down = focusOwnership.selectedTab
                        },
                )
            }

            grid.PaneTabRow(
                tabs = MusicTab.entries,
                selected = tab,
                presentation = { it.presentation },
                testTag = "music_tabs",
                upRequester = refreshRequester,
                downRequester = if (trackActionsShown) playAllRequester else contentStartRequester,
                onSelectTab = actions.onSelectTab,
                onPressTab = actions.onPressTab,
            )

            if (trackActionsShown) {
                grid.TrackActionsRow(
                    shufflePending = state.shufflePending,
                    playAllRequester = playAllRequester,
                    shuffleAllRequester = shuffleAllRequester,
                    onActionFocused = { lastFocusedTrackAction = it },
                    onPlayAll = actions.onPlayAll,
                    onShuffleAll = actions.onShuffleAll,
                )
            }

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
                firstItemRequester = focusOwnership.firstItem,
                cardlessHandoffRequester = focusOwnership.cardless,
                focusOwnership = focusOwnership,
                screenReader = spokenAccessibilityEnabled,
            )

            when (content) {
                PaneListContent.Loading -> when (tab) {
                    MusicTab.Tracks -> TracksListSkeleton(
                        contentInset = contentInset,
                        anchorModifier = Modifier.cardlessAnchor(grid),
                    )

                    else -> grid.PaneGridSkeleton(
                        loadingLabel = "Loading ${tab.presentation.semanticLabel.lowercase()}",
                        cardAspect = IglooTheme.layout.albumAspect,
                        artworkRadius = tab.artworkRadius(),
                    )
                }

                is PaneListContent.Error -> grid.PaneFirstPageError(
                    message = content.message,
                    retryLabel = "Retry loading ${tab.presentation.semanticLabel.lowercase()}",
                    onRetry = actions.onRetryFirstPage,
                )

                PaneListContent.Empty -> grid.PaneEmpty(
                    icon = tab.emptyIcon(),
                    message = tab.emptyMessage(),
                )

                is PaneListContent.Populated -> when (tab) {
                    MusicTab.Musicians -> grid.PaneGrid(
                        paged = state.musicians,
                        gridState = musiciansGridState,
                        lastFocusedId = lastFocusedMusicianId,
                        onItemFocused = onMusicianFocused,
                        cardAspect = IglooTheme.layout.albumAspect,
                        artworkRadius = tab.artworkRadius(),
                        testTag = "musicians_grid",
                        retryLabel = "Retry loading more musicians",
                        cards = musicianCards,
                        onSelected = onMusicianSelected,
                    )

                    MusicTab.Albums -> grid.PaneGrid(
                        paged = state.albums,
                        gridState = albumsGridState,
                        lastFocusedId = lastFocusedAlbumId,
                        onItemFocused = onAlbumFocused,
                        cardAspect = IglooTheme.layout.albumAspect,
                        artworkRadius = tab.artworkRadius(),
                        testTag = "albums_grid",
                        retryLabel = "Retry loading more albums",
                        cards = albumCards,
                        onSelected = onAlbumSelected,
                    )

                    MusicTab.Tracks -> grid.TracksList(
                        likes = likes,
                        paged = state.tracks,
                        listState = tracksListState,
                        menu = trackMenu,
                        lastFocusedTrack = lastFocusedTrack,
                        onTrackFocused = onTrackFocused,
                        onPlayTrack = actions.onPlayTrack,
                        onToggleLike = actions.onToggleLike,
                    )
                }
            }
        }

        TrackMenuLayer(trackMenu, onGoToAlbum = onAlbumSelected, onGoToArtist = onMusicianSelected)
    }
}

internal val MusicTab.presentation: TabPresentation
    get() = when (this) {
        MusicTab.Musicians -> TabPresentation("Musicians", "Musicians", "music_tab_musicians")
        MusicTab.Albums -> TabPresentation("Albums", "Albums", "music_tab_albums")
        MusicTab.Tracks -> TabPresentation("Tracks", "Tracks", "music_tab_tracks")
    }

private val MUSIC_TAB_FOCUS_KEYS: Set<String> =
    MusicTab.entries.mapTo(mutableSetOf()) { it.presentation.key }

// Shuffle all stays enabled while waiting so the focused node survives the request.
@Composable
private fun PaneGridWiring.TrackActionsRow(
    shufflePending: Boolean,
    playAllRequester: FocusRequester,
    shuffleAllRequester: FocusRequester,
    onActionFocused: (FocusRequester) -> Unit,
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
                    up = focusOwnership.selectedTab
                    down = contentStartRequester
                }
                .onFocusChanged {
                    playAllFocused = it.isFocused
                    focusOwnership.onChromeFocusChanged(PLAY_ALL_FOCUS_KEY, it.isFocused)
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
                    up = focusOwnership.selectedTab
                    down = contentStartRequester
                }
                .onFocusChanged {
                    focusOwnership.onChromeFocusChanged(SHUFFLE_ALL_FOCUS_KEY, it.isFocused)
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
