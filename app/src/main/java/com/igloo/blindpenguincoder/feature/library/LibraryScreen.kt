package com.igloo.blindpenguincoder.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import com.igloo.blindpenguincoder.data.model.SortOrder
import com.igloo.blindpenguincoder.feature.shared.AppendState
import com.igloo.blindpenguincoder.feature.shared.GRID_PREFETCH_ROWS
import com.igloo.blindpenguincoder.feature.shared.PaneEmpty
import com.igloo.blindpenguincoder.feature.shared.PaneFirstPageError
import com.igloo.blindpenguincoder.feature.shared.PaneFocusHandoffCoordinator
import com.igloo.blindpenguincoder.feature.shared.PaneFocusOwnership
import com.igloo.blindpenguincoder.feature.shared.PaneGrid
import com.igloo.blindpenguincoder.feature.shared.PaneGridSkeleton
import com.igloo.blindpenguincoder.feature.shared.PaneHeader
import com.igloo.blindpenguincoder.feature.shared.PaneRefreshButton
import com.igloo.blindpenguincoder.feature.shared.PaneTabRow
import com.igloo.blindpenguincoder.feature.shared.PosterItemCard
import com.igloo.blindpenguincoder.feature.shared.paneCardlessAnchor
import com.igloo.blindpenguincoder.feature.shared.paneCountLine
import com.igloo.blindpenguincoder.feature.shared.showingCountLine

data class LibraryActions(
    val onRefresh: () -> Unit,
    val onRetryFirstPage: () -> Unit,
    val onRetryAppend: () -> Unit,
    val onLoadMore: () -> Unit,
    /** Debounced by the view model, because a slide crosses every tab. */
    val onSelectTab: (LibraryTab) -> Unit,
    val onPressTab: (LibraryTab) -> Unit,
    val onSelectGenre: (LibraryFilter.Genre) -> Unit,
    val onToggleSort: () -> Unit,
)

/**
 * §11.4. The tab strip renders in every grid state: an empty Liked view or a failed first page
 * must still let the user switch sections.
 */
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    actions: LibraryActions,
    contentInset: PaddingValues,
    gridState: LazyGridState,
    contentStartRequester: FocusRequester,
    navigationRequester: FocusRequester,
    returnRequester: FocusRequester,
    lastFocusedId: Long?,
    onItemFocused: (Long) -> Unit,
    onItemSelected: (Long) -> Unit,
    spokenAccessibilityEnabled: Boolean,
) {
    val kind = state.kind
    val columns = IglooTheme.layout.gridColumns
    val content = state.toLibraryContent()
    val refreshRequester = remember { FocusRequester() }
    val sortRequester = remember { FocusRequester() }
    val tabRowRequester = remember { FocusRequester() }
    val genreRowRequester = remember { FocusRequester() }
    val firstCardRequester = remember { FocusRequester() }
    val cardlessHandoffRequester = remember { FocusRequester() }
    val focusOwnership = remember(kind) {
        PaneFocusOwnership(LibraryTab.entries.mapTo(mutableSetOf()) { kind.presentation(it).key })
    }
    val genreRowShown = state.tab == LibraryTab.Genres && state.genres.isNotEmpty()
    val contentUp = if (genreRowShown) genreRowRequester else tabRowRequester

    Column(
        // No horizontal padding: the grid's contentPadding spans the panel (§8.3); padding here
        // would re-clip it.
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
    ) {
        LibraryHeader(
            kind = kind,
            total = state.paged.total,
            loadedCount = content.loadedCount,
            filter = state.filter,
            genresLoading = content is LibraryContent.GenresLoading,
            append = state.paged.append,
            sort = state.sort,
            refreshing = state.refreshing,
            notice = state.notice,
            contentInset = contentInset,
            navigationRequester = navigationRequester,
            sortRequester = sortRequester,
            refreshRequester = refreshRequester,
            tabRowRequester = tabRowRequester,
            onToggleSort = actions.onToggleSort,
            onRefresh = actions.onRefresh,
            onFocusChanged = focusOwnership::onChromeFocusChanged,
        )

        PaneTabRow(
            tabs = state.tabs,
            selected = state.tab,
            presentation = kind::presentation,
            testTag = "${kind.tagPrefix}_tabs",
            contentInset = contentInset,
            tabRowRequester = tabRowRequester,
            navigationRequester = navigationRequester,
            upRequester = refreshRequester,
            downRequester = if (genreRowShown) genreRowRequester else contentStartRequester,
            onSelectTab = actions.onSelectTab,
            onPressTab = actions.onPressTab,
            onFocusChanged = focusOwnership::onChromeFocusChanged,
        )

        if (genreRowShown) {
            LibraryGenreRow(
                kind = kind,
                genres = state.genres,
                selected = state.genre,
                contentInset = contentInset,
                genreRowRequester = genreRowRequester,
                navigationRequester = navigationRequester,
                tabRowRequester = tabRowRequester,
                contentStartRequester = contentStartRequester,
                onSelectGenre = actions.onSelectGenre,
                onFocusChanged = focusOwnership::onChromeFocusChanged,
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
            resetKey = Unit,
            content = content,
            contentGeneration = state.paged.contentGeneration,
            scrollToTop = { gridState.scrollToItem(0) },
            firstItemRequester = firstCardRequester,
            cardlessHandoffRequester = cardlessHandoffRequester,
            focusOwnership = focusOwnership,
            silentReconcileGeneration = state.silentReconcileGeneration,
            containsItem = LibraryContent::containsItem,
            screenReader = spokenAccessibilityEnabled,
        )

        when (content) {
            LibraryContent.Loading, LibraryContent.GenresLoading -> PaneGridSkeleton(
                columns = columns,
                contentInset = contentInset,
                loadingLabel = content.loadingLabel(kind),
                anchorModifier = cardlessAnchor,
                cardAspect = IglooTheme.layout.posterAspect,
            )

            is LibraryContent.Error -> PaneFirstPageError(
                message = content.message,
                retryLabel = "Retry loading ${kind.libraryPhrase}",
                onRetry = actions.onRetryFirstPage,
                anchorModifier = cardlessAnchor,
                contentInset = contentInset,
            )

            // Same shape as the empty box so the focus coordinator treats both as one anchor.
            is LibraryContent.Empty, LibraryContent.NoGenres -> PaneEmpty(
                icon = kind.icon,
                message = if (content is LibraryContent.Empty) {
                    kind.emptyMessage(content.filter)
                } else {
                    NO_GENRES_MESSAGE
                },
                anchorModifier = cardlessAnchor,
                contentInset = contentInset,
            )

            is LibraryContent.Populated -> PaneGrid(
                items = content.items,
                itemId = { it.id },
                paged = state.paged,
                refreshing = state.refreshing,
                columns = columns,
                gridState = gridState,
                screenReader = spokenAccessibilityEnabled,
                contentInset = contentInset,
                contentStartRequester = contentStartRequester,
                navigationRequester = navigationRequester,
                returnRequester = returnRequester,
                firstItemRequester = firstCardRequester,
                upRequester = contentUp,
                lastFocusedId = lastFocusedId,
                onItemFocused = onItemFocused,
                focusOwnership = focusOwnership,
                onLoadMore = actions.onLoadMore,
                onRetryAppend = actions.onRetryAppend,
                retryLabel = "Retry loading more ${kind.plural}",
                testTag = "${kind.tagPrefix}_grid",
                cardTag = { kind.cardTag(it.id) },
                cardAspect = IglooTheme.layout.posterAspect,
            ) { item, modifier ->
                PosterItemCard(
                    item = item,
                    onClick = { onItemSelected(item.id) },
                    width = Dp.Unspecified,
                    fallbackIcon = kind.icon,
                    modifier = modifier,
                )
            }
        }
    }
}

@Composable
private fun LibraryHeader(
    kind: LibraryKind,
    total: Long?,
    loadedCount: Int?,
    filter: LibraryFilter?,
    genresLoading: Boolean,
    append: AppendState,
    sort: SortOrder,
    refreshing: Boolean,
    notice: String?,
    contentInset: PaddingValues,
    navigationRequester: FocusRequester,
    sortRequester: FocusRequester,
    refreshRequester: FocusRequester,
    tabRowRequester: FocusRequester,
    onToggleSort: () -> Unit,
    onRefresh: () -> Unit,
    onFocusChanged: (String, Boolean) -> Unit,
) {
    PaneHeader(
        title = kind.heading,
        countText = paneCountLine(total.takeIf { filter != null }, kind::noun),
        countDescription = spokenCount(kind, total, loadedCount, filter, genresLoading, append),
        countTag = "${kind.tagPrefix}_count",
        notice = notice,
        contentInset = contentInset,
    ) {
        IglooButton(
            // Direction-only on purpose: the backend sorts by title and offers no field choice.
            text = if (sort == SortOrder.Ascending) SORT_ASCENDING_LABEL else SORT_DESCENDING_LABEL,
            labelVariants = listOf(SORT_ASCENDING_LABEL, SORT_DESCENDING_LABEL),
            onClick = onToggleSort,
            variant = IglooButtonVariant.Ghost,
            // Never disabled: that would drop focus from the tree, as for Refresh.
            semanticLabel = "Sort order",
            stateDescription = if (sort == SortOrder.Ascending) "A to Z" else "Z to A",
            actionLabel = if (sort == SortOrder.Ascending) "Sort Z to A" else "Sort A to Z",
            modifier = Modifier
                .focusRequester(sortRequester)
                .onFocusChanged { onFocusChanged("${kind.tagPrefix}_sort", it.isFocused) }
                // Down goes to the *selected* tab: tabs select on focus, so a spatial search
                // would switch to whichever tab sits beneath.
                .focusProperties {
                    left = navigationRequester
                    down = tabRowRequester
                },
        )
        PaneRefreshButton(
            refreshing = refreshing,
            semanticLabel = "Refresh ${kind.libraryPhrase}",
            onRefresh = onRefresh,
            modifier = Modifier
                .focusRequester(refreshRequester)
                .onFocusChanged { onFocusChanged("${kind.tagPrefix}_refresh", it.isFocused) }
                .focusProperties {
                    left = sortRequester
                    down = tabRowRequester
                },
        )
    }
}

private val LibraryKind.icon: ImageVector
    get() = when (this) {
        LibraryKind.Movies -> IglooIcons.Movies
        LibraryKind.Shows -> IglooIcons.TvShows
    }

/**
 * Only the spoken form names the active filter. A null [total] over a loaded grid is a switch
 * in flight, so the line names the list being fetched.
 */
private fun spokenCount(
    kind: LibraryKind,
    total: Long?,
    loadedCount: Int?,
    filter: LibraryFilter?,
    genresLoading: Boolean,
    appendState: AppendState,
): String =
    when {
        // Not the anchor's own "Loading genres": the same phrase on two nodes is redundant (§12).
        filter == null -> if (genresLoading) "Loading the genre list" else "Genres unavailable"
        total == null && loadedCount != null -> "Loading ${filterNoun(kind, filter, PLURAL)}"
        total == null -> "Loading ${kind.libraryPhrase}"
        loadedCount == null -> paneCountLine(total, kind::noun)
        else -> showingCountLine(
            loadedCount = loadedCount,
            total = total,
            noun = filterNoun(kind, filter, total),
            pluralNoun = kind.plural,
            append = appendState,
        )
    }

private fun filterNoun(kind: LibraryKind, filter: LibraryFilter, count: Long): String =
    when (filter) {
        LibraryFilter.All -> kind.noun(count)
        LibraryFilter.Liked -> "liked ${kind.noun(count)}"
        is LibraryFilter.Genre -> "${filter.tag} ${kind.noun(count)}"
    }

private const val PLURAL = 2L
private const val NO_GENRES_MESSAGE = "Genres aren't available right now. Refresh to try again."
private const val SORT_ASCENDING_LABEL = "A–Z"
private const val SORT_DESCENDING_LABEL = "Z–A"
