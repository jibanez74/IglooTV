package com.igloo.blindpenguincoder.feature.library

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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.data.model.SortOrder
import com.igloo.blindpenguincoder.feature.shared.MediaCards
import com.igloo.blindpenguincoder.feature.shared.PaneEmpty
import com.igloo.blindpenguincoder.feature.shared.PaneFirstPageError
import com.igloo.blindpenguincoder.feature.shared.PaneFocusHandoffCoordinator
import com.igloo.blindpenguincoder.feature.shared.PaneFocusOwnership
import com.igloo.blindpenguincoder.feature.shared.PaneGrid
import com.igloo.blindpenguincoder.feature.shared.PaneGridSkeleton
import com.igloo.blindpenguincoder.feature.shared.PaneGridWiring
import com.igloo.blindpenguincoder.feature.shared.PaneHeader
import com.igloo.blindpenguincoder.feature.shared.PaneRefreshButton
import com.igloo.blindpenguincoder.feature.shared.PaneTabRow
import com.igloo.blindpenguincoder.feature.shared.PosterItem
import com.igloo.blindpenguincoder.feature.shared.PosterItemCard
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
    val content = state.toLibraryContent()
    val refreshRequester = remember { FocusRequester() }
    val genreRowRequester = remember { FocusRequester() }
    val focusOwnership = remember(kind) {
        PaneFocusOwnership(LibraryTab.entries.mapTo(mutableSetOf()) { kind.presentation(it).key })
    }
    val genreRowShown = state.tab == LibraryTab.Genres && state.genres.isNotEmpty()
    val contentUp = if (genreRowShown) genreRowRequester else focusOwnership.selectedTab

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

    Column(
        // No horizontal padding: the grid's contentPadding spans the panel (§8.3); padding here
        // would re-clip it.
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
    ) {
        grid.LibraryHeader(
            state = state,
            content = content,
            actions = actions,
            refreshRequester = refreshRequester,
        )

        grid.PaneTabRow(
            tabs = state.tabs,
            selected = state.tab,
            presentation = kind::presentation,
            testTag = "${kind.tagPrefix}_tabs",
            upRequester = refreshRequester,
            downRequester = if (genreRowShown) genreRowRequester else contentStartRequester,
            onSelectTab = actions.onSelectTab,
            onPressTab = actions.onPressTab,
        )

        if (genreRowShown) {
            grid.LibraryGenreRow(
                kind = kind,
                genres = state.genres,
                selected = state.genre,
                genreRowRequester = genreRowRequester,
                onSelectGenre = actions.onSelectGenre,
            )
        }

        PaneFocusHandoffCoordinator(
            resetKey = Unit,
            content = content,
            contentGeneration = state.paged.contentGeneration,
            scrollToTop = { gridState.scrollToItem(0) },
            firstItemRequester = focusOwnership.firstItem,
            cardlessHandoffRequester = focusOwnership.cardless,
            focusOwnership = focusOwnership,
            silentReconcileGeneration = state.silentReconcileGeneration,
            containsItem = LibraryContent::containsItem,
            screenReader = spokenAccessibilityEnabled,
        )

        when (content) {
            LibraryContent.Loading, LibraryContent.GenresLoading -> grid.PaneGridSkeleton(
                loadingLabel = content.loadingLabel(kind),
                cardAspect = IglooTheme.layout.posterAspect,
            )

            is LibraryContent.Error -> grid.PaneFirstPageError(
                message = content.message,
                retryLabel = "Retry loading ${kind.libraryPhrase}",
                onRetry = actions.onRetryFirstPage,
            )

            // Same shape as the empty box so the focus coordinator treats both as one anchor.
            is LibraryContent.Empty, LibraryContent.NoGenres -> grid.PaneEmpty(
                icon = kind.icon,
                message = if (content is LibraryContent.Empty) {
                    kind.emptyMessage(content.filter)
                } else {
                    NO_GENRES_MESSAGE
                },
            )

            is LibraryContent.Populated -> grid.PaneGrid(
                cards = kind.cards,
                onSelected = onItemSelected,
                paged = state.paged,
                gridState = gridState,
                lastFocusedId = lastFocusedId,
                onItemFocused = onItemFocused,
                retryLabel = "Retry loading more ${kind.plural}",
                testTag = "${kind.tagPrefix}_grid",
                cardAspect = IglooTheme.layout.posterAspect,
            )
        }
    }
}

@Composable
private fun PaneGridWiring.LibraryHeader(
    state: LibraryUiState,
    content: LibraryContent,
    actions: LibraryActions,
    refreshRequester: FocusRequester,
) {
    val kind = state.kind
    val ascending = state.sort == SortOrder.Ascending
    val sortRequester = remember { FocusRequester() }
    PaneHeader(
        title = kind.heading,
        countText = paneCountLine(state.paged.total.takeIf { state.filter != null }, kind::noun),
        countDescription = state.spokenCount(content),
        countTag = "${kind.tagPrefix}_count",
        notice = state.notice,
        contentInset = contentInset,
        focusOwnership = focusOwnership,
    ) {
        IglooButton(
            // Direction-only on purpose: the backend sorts by title and offers no field choice.
            text = if (ascending) SORT_ASCENDING_LABEL else SORT_DESCENDING_LABEL,
            labelVariants = listOf(SORT_ASCENDING_LABEL, SORT_DESCENDING_LABEL),
            onClick = actions.onToggleSort,
            variant = IglooButtonVariant.Ghost,
            // Never disabled: that would drop focus from the tree, as for Refresh.
            semanticLabel = "Sort order",
            stateDescription = if (ascending) "A to Z" else "Z to A",
            actionLabel = if (ascending) "Sort Z to A" else "Sort A to Z",
            modifier = Modifier
                .focusRequester(sortRequester)
                .onFocusChanged { focusOwnership.onChromeFocusChanged("${kind.tagPrefix}_sort", it.isFocused) }
                // Down goes to the *selected* tab: tabs select on focus, so a spatial search
                // would switch to whichever tab sits beneath.
                .focusProperties {
                    left = navigationRequester
                    down = focusOwnership.selectedTab
                },
        )
        PaneRefreshButton(
            refreshing = state.refreshing,
            semanticLabel = "Refresh ${kind.libraryPhrase}",
            onRefresh = actions.onRefresh,
            modifier = Modifier
                .focusRequester(refreshRequester)
                .onFocusChanged { focusOwnership.onChromeFocusChanged("${kind.tagPrefix}_refresh", it.isFocused) }
                .focusProperties {
                    left = sortRequester
                    down = focusOwnership.selectedTab
                },
        )
    }
}

internal val LibraryKind.cards: MediaCards<PosterItem>
    get() = when (this) {
        LibraryKind.Movies -> movieCards
        LibraryKind.Shows -> showCards
    }

private val movieCards = LibraryKind.Movies.posterCards()
private val showCards = LibraryKind.Shows.posterCards()

private fun LibraryKind.posterCards() = MediaCards(PosterItem::id, ::cardTag) { item, onClick, modifier, width ->
    PosterItemCard(item, onClick, modifier, width = width, fallbackIcon = icon)
}

private val LibraryKind.icon: ImageVector
    get() = when (this) {
        LibraryKind.Movies -> IglooIcons.Movies
        LibraryKind.Shows -> IglooIcons.TvShows
    }

/**
 * Only the spoken form names the active filter. A null total over a loaded grid is a switch
 * in flight, so the line names the list being fetched.
 */
private fun LibraryUiState.spokenCount(content: LibraryContent): String {
    val filter = filter
    val total = paged.total
    val loadedCount = content.loadedCount
    return when {
        // Not the anchor's own "Loading genres": the same phrase on two nodes is redundant (§12).
        filter == null -> if (content is LibraryContent.GenresLoading) "Loading the genre list" else "Genres unavailable"
        total == null && loadedCount != null -> "Loading ${filterNoun(kind, filter, PLURAL)}"
        total == null -> "Loading ${kind.libraryPhrase}"
        loadedCount == null -> paneCountLine(total, kind::noun)
        else -> showingCountLine(
            loadedCount = loadedCount,
            total = total,
            noun = filterNoun(kind, filter, total),
            pluralNoun = kind.plural,
            append = paged.append,
        )
    }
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
