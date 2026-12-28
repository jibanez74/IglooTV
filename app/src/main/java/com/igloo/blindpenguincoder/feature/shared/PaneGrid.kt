package com.igloo.blindpenguincoder.feature.shared

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.Dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.AnnouncedLazyMove
import com.igloo.blindpenguincoder.core.ui.IglooInlineError
import com.igloo.blindpenguincoder.core.ui.IglooSkeletonAnchorCell
import com.igloo.blindpenguincoder.core.ui.IglooSkeletonTextureCell
import com.igloo.blindpenguincoder.core.ui.hiddenFromAccessibilityIf
import com.igloo.blindpenguincoder.core.ui.requestFocusSafely
import com.igloo.blindpenguincoder.core.ui.withRequester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** A rail and its full grid use the same identity, test tag and click target. */
internal class MediaCards<T>(
    val id: (T) -> Long,
    private val tag: (Long) -> String,
    private val draw: @Composable (T, () -> Unit, Modifier, Dp) -> Unit,
) {
    @Composable
    fun Card(
        item: T,
        onSelected: (Long) -> Unit,
        modifier: Modifier,
        width: Dp = IglooTheme.layout.posterWidth,
    ) {
        val key = id(item)
        draw(item, { onSelected(key) }, modifier.testTag(tag(key)), width)
    }
}

internal class PaneGridWiring(
    val contentInset: PaddingValues,
    val contentStartRequester: FocusRequester,
    val navigationRequester: FocusRequester,
    val returnRequester: FocusRequester,
    val upRequester: FocusRequester,
    val focusOwnership: PaneFocusOwnership,
    val screenReader: Boolean,
    val refreshing: Boolean = false,
    val onLoadMore: () -> Unit = {},
    val onRetryAppend: () -> Unit = {},
)

@Composable
internal fun PaneGridWiring.Prefetch(
    paged: PagedState<*>,
    threshold: Int,
    lastVisibleIndex: () -> Int?,
) {
    // derivedStateOf: layoutInfo changes every scroll frame. Count real items, not totalItemsCount,
    // which includes the tail and would fire the threshold against the error card.
    val shouldPrefetch by remember(lastVisibleIndex, threshold) {
        derivedStateOf {
            val last = lastVisibleIndex() ?: return@derivedStateOf false
            last >= threshold
        }
    }
    // A successful append rearms this effect even if every returned id overlapped the loaded
    // list. Refresh completion does the same after prefetch has deliberately paused.
    LaunchedEffect(
        shouldPrefetch,
        paged.append,
        paged.appendGeneration,
        paged.contentGeneration,
        refreshing,
    ) {
        if (shouldPrefetch && paged.append == AppendState.Idle && !refreshing) onLoadMore()
    }
}

/**
 * Ends a screen reader's scroll at the last loaded line (§8.3). TalkBack for TV scrolls a page when
 * it finds no stop ahead, and a page of placeholders holds none: its next move left the pane, and
 * the pane had no card to take focus back.
 *
 * [remaining] is how far that line still reaches below the viewport, null while it is not laid out.
 */
internal fun Modifier.screenReaderScrollEnd(
    append: AppendState,
    scrollable: ScrollableState,
    scope: CoroutineScope,
    firstVisibleItemIndex: () -> Int,
    firstVisibleItemScrollOffset: () -> Int,
    remaining: () -> Float?,
): Modifier = if (!append.showsPlaceholders) this else semantics {
    // The lazy layout's own pseudo-offset, so only where the range ends differs from its default.
    val position = { firstVisibleItemIndex() * 500f + firstVisibleItemScrollOffset() }
    verticalScrollAxisRange = ScrollAxisRange(
        value = position,
        maxValue = { position() + if (remaining() == 0f) 0f else 100f },
    )
    scrollBy { _, y ->
        scope.launch { scrollable.animateScrollBy(minOf(y, remaining() ?: y)) }
        true
    }
}

/**
 * Placeholders alone on screen give the rail no way back into the list. A reload can leave them
 * there by dropping the lines shown; [scrollToEntry] then brings back the line the rail leads to.
 */
@Composable
internal fun KeepALoadedLineOnScreen(
    items: List<*>,
    append: AppendState,
    scrollable: ScrollableState,
    loadedLineOnScreen: () -> Boolean,
    scrollToEntry: suspend () -> Unit,
) {
    val currentScrollToEntry by rememberUpdatedState(scrollToEntry)
    // A tall error may fill the list alone: its Retry takes focus, so it must stay.
    val placeholders = append.showsPlaceholders
    LaunchedEffect(items, placeholders) {
        if (!placeholders) return@LaunchedEffect
        // Until these items are laid out, the layout still describes the ones they replaced.
        withFrameNanos { }
        snapshotFlow { scrollable.isScrollInProgress || loadedLineOnScreen() }
            .collect { if (!it) currentScrollToEntry() }
    }
}

/**
 * The card or track that carries the pane's entry requesters, or null while they belong to a page
 * error's Retry. A requester only lands on a composed node, so the entry must be on screen. Before
 * the first layout nothing is known to be, so the memory stands.
 */
internal fun pickEntryId(onScreen: List<Long>, retryOnScreen: Boolean, rememberedId: Long?, firstId: Long): Long? =
    when {
        rememberedId in onScreen -> rememberedId
        onScreen.isNotEmpty() -> onScreen.first()
        retryOnScreen -> null
        else -> rememberedId ?: firstId
    }

internal const val TAIL_ERROR_KEY = "tail_error"

@Composable
internal fun PaneGridWiring.AppendError(
    error: AppendState.Error,
    retryLabel: String,
    isEntry: Boolean,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit = onRetryAppend,
) {
    IglooInlineError(
        message = error.message,
        actionText = "Retry",
        actionSemanticLabel = retryLabel,
        onAction = onRetry,
        actionModifier = modifier
            .withRequester(contentStartRequester.takeIf { isEntry })
            .withRequester(returnRequester.takeIf { isEntry })
            .focusProperties {
                left = navigationRequester
                right = FocusRequester.Cancel
            },
        // Polite: the content above still works (§12).
        liveRegionMode = LiveRegionMode.Polite,
    )
}

/** §11.4, §11.5: pages itself once focus is within [GRID_PREFETCH_ROWS] rows of the end. */
@Composable
internal fun <T> PaneGridWiring.PaneGrid(
    cards: MediaCards<T>,
    onSelected: (Long) -> Unit,
    paged: PagedState<T>,
    gridState: LazyGridState,
    lastFocusedId: Long?,
    onItemFocused: (Long) -> Unit,
    retryLabel: String,
    testTag: String,
    cardAspect: Float,
    artworkRadius: Dp = IglooTheme.radius.lg,
) {
    val items = paged.loadedItems().orEmpty()
    val columns = IglooTheme.layout.gridColumns
    val appendRetryReturnId = remember(items, lastFocusedId) {
        items.rememberedId(lastFocusedId, cards.id)
    }
    val appendRetryReturnRequester = remember { FocusRequester() }
    var appendRetryFocused by remember { mutableStateOf(false) }
    var appendRetryHandoffPending by remember { mutableStateOf(false) }
    val append = paged.append

    Prefetch(paged, items.size - columns * GRID_PREFETCH_ROWS) {
        gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
    }

    // Before Retry disposes, return focus to the card the user came from; stable keys keep that
    // card focused whether the append succeeds or fails again.
    LaunchedEffect(append, appendRetryHandoffPending, appendRetryReturnId) {
        if (
            append == AppendState.Loading &&
            appendRetryHandoffPending &&
            appendRetryReturnId != null
        ) {
            appendRetryReturnRequester.requestFocusSafely()
            appendRetryHandoffPending = false
        }
    }

    PaneCardGrid(
        items = items,
        cards = cards,
        onSelected = onSelected,
        columns = columns,
        gridState = gridState,
        lastFocusedId = lastFocusedId,
        onItemFocused = onItemFocused,
        testTag = testTag,
        append = append,
        rememberedItemRequester = appendRetryReturnRequester,
        tail = { retryIsEntry ->
            when (append) {
                // Skeletons on Idle too, so firing a prefetch never reflows under a focused cell;
                // never focusable, since a node that vanishes when its page lands drops focus (§10).
                AppendState.Idle, AppendState.Loading -> items(
                    count = columns * GRID_PREFETCH_ROWS,
                    key = { "tail_skeleton_$it" },
                ) { index ->
                    IglooSkeletonTextureCell(
                        cardAspect = cardAspect,
                        cardWidth = Dp.Unspecified,
                        artworkRadius = artworkRadius,
                        modifier = Modifier.testTag("tail_skeleton_$index"),
                    )
                }

                // Full width so d-pad down from any column reaches the Retry.
                is AppendState.Error -> item(
                    key = TAIL_ERROR_KEY,
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    AppendError(
                        error = append,
                        retryLabel = retryLabel,
                        isEntry = retryIsEntry(),
                        modifier = Modifier.onFocusChanged { appendRetryFocused = it.isFocused },
                    ) {
                        appendRetryHandoffPending = appendRetryFocused
                        onRetryAppend()
                    }
                }

                AppendState.End -> Unit
            }
        },
    )
}

/**
 * An accessibility snapshot only holds on-screen nodes, and after a scroll the grid still lists
 * the line above, wholly outside the viewport.
 */
private fun LazyGridLayoutInfo.onScreenItems(): List<LazyGridItemInfo> =
    visibleItemsInfo.filter {
        it.offset.y + it.size.height > viewportStartOffset && it.offset.y < viewportEndOffset
    }

private fun <T> LazyGridLayoutInfo.onScreenIds(items: List<T>, itemId: (T) -> Long): List<Long> =
    onScreenItems().mapNotNull { info ->
        items.getOrNull(info.index)?.let(itemId)?.takeIf { cardKey(it) == info.key }
    }

/** How far the row of [index] reaches below the viewport, or null while it is not laid out. */
private fun LazyGridLayoutInfo.rowBelowViewport(index: Int): Float? {
    val row = visibleItemsInfo.firstOrNull { it.index == index }?.row ?: return null
    val bottom = visibleItemsInfo.filter { it.row == row }.maxOf { it.offset.y + it.size.height }
    return (bottom - viewportEndOffset).coerceAtLeast(0).toFloat()
}

private fun cardKey(id: Long): String = "item_$id"

private fun <T> List<T>.rememberedId(lastFocusedId: Long?, itemId: (T) -> Long): Long? =
    lastFocusedId?.takeIf { id -> any { itemId(it) == id } }

/**
 * Under a screen reader, Up and Down into a row not on screen yet go through [AnnouncedLazyMove]
 * so TalkBack follows them.
 */
@Composable
internal fun <T> PaneGridWiring.PaneCardGrid(
    items: List<T>,
    cards: MediaCards<T>,
    onSelected: (Long) -> Unit,
    columns: Int,
    gridState: LazyGridState,
    lastFocusedId: Long?,
    onItemFocused: (Long) -> Unit,
    testTag: String,
    append: AppendState = AppendState.End,
    rememberedItemRequester: FocusRequester? = null,
    tail: LazyGridScope.(retryIsEntry: () -> Boolean) -> Unit = {},
) {
    val itemId = cards.id
    val rememberedId = remember(items, lastFocusedId) { items.rememberedId(lastFocusedId, cards.id) }
    val entryId by remember(gridState, items, rememberedId) {
        derivedStateOf(structuralEqualityPolicy()) {
            val info = gridState.layoutInfo
            pickEntryId(
                onScreen = info.onScreenIds(items, itemId),
                retryOnScreen = info.visibleItemsInfo.any { it.key == TAIL_ERROR_KEY },
                rememberedId = rememberedId,
                firstId = itemId(items.first()),
            )
        }
    }
    val itemRequesters = remember(items) { items.associate { itemId(it) to FocusRequester() } }

    val currentItems by rememberUpdatedState(items)
    val currentRequesters by rememberUpdatedState(itemRequesters)
    val currentItemId by rememberUpdatedState(itemId)
    val currentColumns by rememberUpdatedState(columns)
    val screenReaderOn by rememberUpdatedState(screenReader)
    val scope = rememberCoroutineScope()
    val rowMove = remember(gridState, focusOwnership) {
        val focusedIndex = {
            val focusedId = focusOwnership.focusedItemId
            if (focusedId == null) -1 else currentItems.indexOfFirst { currentItemId(it) == focusedId }
        }
        AnnouncedLazyMove(
            scope = scope,
            scrollable = gridState,
            screenReader = { screenReaderOn },
            focusedIndex = focusedIndex,
            lastIndex = { currentItems.lastIndex },
            isPlaced = { index -> gridState.layoutInfo.onScreenItems().any { it.index == index } },
            // Half of the target row, while at least a quarter of the origin row stays.
            revealDistance = { forward ->
                val info = gridState.layoutInfo
                val visible = info.visibleItemsInfo
                val originIndex = focusedIndex()
                val origin = visible.firstOrNull { it.index == originIndex }
                val row = visible.filter { it.row == origin?.row }.ifEmpty { visible }
                val height = row.maxOfOrNull { it.size.height } ?: 0
                val pitch = height + info.mainAxisItemSpacing
                val distance = when {
                    origin == null -> pitch / 2
                    forward -> {
                        val targetTop = origin.offset.y + pitch
                        val keepOrigin = origin.offset.y + origin.size.height - height / 4
                        (targetTop + height / 2 - info.viewportEndOffset)
                            .coerceIn(0, (keepOrigin - info.viewportStartOffset).coerceAtLeast(0))
                    }
                    else -> {
                        val targetBottom = origin.offset.y - info.mainAxisItemSpacing
                        val keepOrigin = origin.offset.y + height / 4
                        (info.viewportStartOffset - (targetBottom - height / 2))
                            .coerceIn(0, (info.viewportEndOffset - keepOrigin).coerceAtLeast(0))
                    }
                }
                if (forward) distance.toFloat() else -distance.toFloat()
            },
            // The whole row, against the edge the d-pad was heading for.
            settleDistance = { forward ->
                val info = gridState.layoutInfo
                val visible = info.visibleItemsInfo
                val index = focusedIndex()
                val focused = visible.firstOrNull { it.index == index }
                val row = visible.filter { it.row == focused?.row }
                when {
                    focused == null -> 0f
                    forward -> info.rowBelowViewport(index) ?: 0f
                    else -> (row.minOf { it.offset.y } - info.viewportStartOffset)
                        .coerceAtMost(0).toFloat()
                }
            },
            requesterFor = { index ->
                currentItems.getOrNull(index)?.let { currentRequesters[currentItemId(it)] }
            },
            stillOnCourse = { origin, target ->
                val now = focusedIndex()
                now == origin || (now >= 0 && now / currentColumns == target / currentColumns)
            },
        )
    }

    var hasFocus by remember { mutableStateOf(false) }
    KeepALoadedLineOnScreen(
        items = items,
        append = append,
        scrollable = gridState,
        loadedLineOnScreen = { gridState.layoutInfo.onScreenIds(items, itemId).isNotEmpty() },
        scrollToEntry = { gridState.scrollToItem(items.indexOfFirst { itemId(it) == rememberedId }.coerceAtLeast(0)) },
    )

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.lg),
        contentPadding = contentInset.asScrollPadding(),
        // A lazy grid sizes to its content up to the incoming constraint, so the surface — not
        // the cards — is what has to span the panel for the end inset to be scrolled through.
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { hasFocus = it.hasFocus }
            .onPreviewKeyEvent {
                rowMove.onPreviewKey(it, Key.DirectionDown, Key.DirectionUp, columns)
            }
            .screenReaderScrollEnd(
                append = append,
                scrollable = gridState,
                scope = scope,
                firstVisibleItemIndex = { gridState.firstVisibleItemIndex },
                firstVisibleItemScrollOffset = { gridState.firstVisibleItemScrollOffset },
                remaining = { gridState.layoutInfo.rowBelowViewport(currentItems.lastIndex) },
            )
            .testTag(testTag),
    ) {
        // Unpinned, spatial search leaves the pane for the navigation rail's lower section.
        val lastRow = items.lastIndex / columns

        // Disjoint string keys can't collide with placeholders, and stay stable across appends,
        // which keeps focus on the focused card when a page lands underneath it.
        itemsIndexed(items, key = { _, item -> cardKey(itemId(item)) }) { index, item ->
            val id = itemId(item)
            cards.Card(
                item = item,
                onSelected = onSelected,
                width = Dp.Unspecified,
                modifier = Modifier
                    // §6.3: TalkBack for TV moves by geometry, so only the entry card is there to
                    // find from outside.
                    .hiddenFromAccessibilityIf(screenReader && !hasFocus && id != entryId)
                    .focusRequester(itemRequesters.getValue(id))
                    .withRequester(focusOwnership.firstItem.takeIf { index == 0 })
                    .withRequester(contentStartRequester.takeIf { id == entryId })
                    .withRequester(returnRequester.takeIf { id == entryId })
                    .withRequester(rememberedItemRequester.takeIf { id == rememberedId })
                    .focusProperties {
                        if (index % columns == 0) left = navigationRequester
                        // The rows above are the scroll surface's siblings: wired, not spatial.
                        if (index < columns) up = upRequester
                        if (append !is AppendState.Error && index / columns == lastRow) {
                            down = FocusRequester.Cancel
                        }
                        // A partial last row's final card is pinned too (the rest is skeletons):
                        // unpinned, the search lands back on the rows above.
                        if (index % columns == columns - 1 || index == items.lastIndex) {
                            right = FocusRequester.Cancel
                        }
                    }
                    .onFocusChanged {
                        focusOwnership.onItemFocusChanged(id, it.isFocused)
                        if (it.isFocused) onItemFocused(id)
                    },
            )
        }

        tail { entryId == null }
    }
}

@Composable
internal fun PaneGridWiring.PaneGridSkeleton(
    loadingLabel: String,
    cardAspect: Float,
    artworkRadius: Dp = IglooTheme.radius.lg,
) {
    PaneSkeletonGrid(
        columns = IglooTheme.layout.gridColumns,
        contentInset = contentInset,
        anchorCell = {
            IglooSkeletonAnchorCell(
                anchorModifier = Modifier.cardlessAnchor(this),
                loadingLabel = loadingLabel,
                cardAspect = cardAspect,
                cardWidth = Dp.Unspecified,
                artworkRadius = artworkRadius,
            )
        },
        textureCell = {
            IglooSkeletonTextureCell(
                cardAspect = cardAspect,
                cardWidth = Dp.Unspecified,
                artworkRadius = artworkRadius,
            )
        },
    )
}

@Composable
internal fun PaneSkeletonGrid(
    columns: Int,
    contentInset: PaddingValues,
    anchorCell: @Composable () -> Unit,
    textureCell: @Composable () -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.lg),
        contentPadding = contentInset.asScrollPadding(),
        userScrollEnabled = false,
        modifier = Modifier.fillMaxWidth(),
    ) {
        item(key = "skeleton_anchor") { anchorCell() }
        items(count = columns * SKELETON_ROWS - 1, key = { "skeleton_$it" }) { textureCell() }
    }
}
