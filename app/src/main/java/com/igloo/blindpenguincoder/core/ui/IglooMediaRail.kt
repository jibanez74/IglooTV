package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.requestFocus
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed interface IglooRailState<out T> {
    data object Loading : IglooRailState<Nothing>
    data class Loaded<T>(val items: List<T>) : IglooRailState<T>
    data class Error(val message: String) : IglooRailState<Nothing>
}

/**
 * Keeps loaded content over a failed re-read while [keep] holds: a moment of bad wifi as the TV
 * wakes must not replace working content with an error card.
 */
fun <T> IglooRailState<T>.orKeepContent(
    current: IglooRailState<T>,
    keep: Boolean = true,
): IglooRailState<T> =
    if (keep && this is IglooRailState.Error && current is IglooRailState.Loaded) current else this

/**
 * §8.3, §11.3. Every state keeps exactly one focus anchor alive: the pane's focus model (initial
 * focus, Back, d-pad right from the spine) assumes it always has somewhere to land.
 */
@Composable
fun <T> IglooMediaRail(
    title: String,
    state: IglooRailState<T>,
    itemKey: (T) -> Long,
    entryRequester: FocusRequester?,
    leftFocusRequester: FocusRequester,
    lastFocusedKey: Long?,
    onItemFocused: (Long) -> Unit,
    modifier: Modifier = Modifier,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    /** §8.3: the `LazyRow` takes the gutter as `contentPadding`, so cards run off the edge. */
    contentInset: PaddingValues = PaddingValues(0.dp),
    loadingLabel: String = "Loading",
    emptyIcon: ImageVector = IglooIcons.Movies,
    emptyText: String = "Nothing to show",
    onRetry: () -> Unit = {},
    returnRequester: FocusRequester? = null,
    screenReader: Boolean = rememberSpokenAccessibilityEnabled(),
    /** §6.3: while the rail has no focus, TalkBack finds only the card the d-pad would enter on. */
    entryOnly: Boolean = false,
    cardAspect: Float = IglooTheme.layout.posterAspect,
    // §8.2: the skeleton takes the same geometry as the card it replaces.
    cardWidth: Dp = IglooTheme.layout.posterWidth,
    itemContent: @Composable (item: T, itemModifier: Modifier, cardAspect: Float) -> Unit,
) {
    val localAnchor = remember { FocusRequester() }
    val items = (state as? IglooRailState.Loaded)?.items
    val itemRequesters = remember(items) {
        items.orEmpty().associate { itemKey(it) to FocusRequester() }
    }
    val entryKey = when {
        items.isNullOrEmpty() -> null
        lastFocusedKey != null && itemRequesters.containsKey(lastFocusedKey) -> lastFocusedKey
        else -> itemKey(items.first())
    }

    val entry = entryKey?.let(itemRequesters::getValue) ?: localAnchor
    // A focused skeleton disposing must hand focus to the new state's anchor.
    val onRailFocus = rememberRefocusAfterSwap(state, screenReader) { entry.requestFocus() }
    var hasFocus by remember { mutableStateOf(false) }
    // onVisibilityChanged stays silent about cards composed below the fold.
    var cardsOnScreen by remember { mutableStateOf(false) }

    // §11.3.2: TalkBack for TV only speaks changes to the focused node, so the title rides every
    // card while none is focused, then stays on the entry card alone.
    var focusedKey by remember { mutableStateOf<Long?>(null) }
    var enteredOnKey by remember { mutableStateOf<Long?>(null) }
    // TalkBack moves its cursor off a card tens of ms after focus leaves; a description change
    // before then is read as a new card and can swallow the next announcement.
    var leftCard by remember { mutableStateOf<Pair<Long, Boolean>?>(null) }
    val prefixedAsComposed = remember { mutableMapOf<Long, Boolean>() }
    LaunchedEffect(leftCard) {
        if (leftCard != null) {
            delay(ANNOUNCED_LINE_WAIT_MS)
            leftCard = null
        }
    }

    val anchorModifier = Modifier
        .focusRequester(localAnchor)
        .withRequester(entryRequester)
        .withRequester(returnRequester)
        .focusProperties {
            left = leftFocusRequester
            right = FocusRequester.Cancel
            upFocusRequester?.let { up = it }
            downFocusRequester?.let { down = it }
        }
    // Not on Retry: its card clips the bounds.
    val lastAnchorModifier = Modifier.endsRowForAccessibility().then(anchorModifier)

    val direction = LocalLayoutDirection.current
    val insetStart = contentInset.calculateStartPadding(direction)
    val insetEnd = contentInset.calculateEndPadding(direction)
    val insetModifier = Modifier.insetHorizontally(contentInset)

    Column(
        modifier = modifier.onFocusChanged {
            onRailFocus(it.hasFocus)
            hasFocus = it.hasFocus
            if (!it.hasFocus) {
                focusedKey = null
                enteredOnKey = null
            }
        },
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        SectionHeading(
            title,
            if (screenReader) insetModifier.railEntry(hidden = hasFocus || cardsOnScreen, entry) else insetModifier,
        )

        Box(
            if (screenReader) {
                Modifier.onVisibilityChanged(minFractionVisible = CARDS_ON_SCREEN_FRACTION) { cardsOnScreen = it }
            } else {
                Modifier
            },
        ) {
            when (state) {
                is IglooRailState.Loading -> RailSkeleton(
                    anchorModifier = lastAnchorModifier,
                    loadingLabel = loadingLabel,
                    cardAspect = cardAspect,
                    cardWidth = cardWidth,
                    modifier = Modifier.padding(start = insetStart),
                )

                // Polite: rails fail independently; two Assertive regions cut each other off (§12).
                is IglooRailState.Error -> IglooInlineError(
                    message = state.message,
                    actionText = "Retry",
                    actionSemanticLabel = "Retry loading $title",
                    onAction = onRetry,
                    actionModifier = anchorModifier,
                    liveRegionMode = LiveRegionMode.Polite,
                    modifier = insetModifier
                        .padding(vertical = IglooTheme.spacing.md)
                        .widthIn(max = railErrorWidth()),
                )

                is IglooRailState.Loaded -> if (state.items.isEmpty()) {
                    CompositionLocalProvider(
                        LocalMediaSectionTitle provides title,
                    ) {
                        IglooFocusableEmpty(
                            anchorModifier = lastAnchorModifier,
                            icon = emptyIcon,
                            message = emptyText,
                            contentPadding = IglooTheme.spacing.xl,
                            modifier = insetModifier,
                        )
                    }
                } else {
                    // Created scrolled to the entry card: a requester only lands on a composed node.
                    val listState = rememberLazyListState(
                        initialFirstVisibleItemIndex = state.items
                            .indexOfFirst { itemKey(it) == entryKey }
                            .coerceAtLeast(0),
                    )
                    LazyRow(
                        state = listState,
                        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
                        // Vertical padding keeps the focus scale and glow unclipped; the gutter rides
                        // inside the scroll so cards run off the physical edge (§8.3).
                        contentPadding = PaddingValues(
                            start = insetStart,
                            end = insetEnd,
                            top = IglooTheme.spacing.md,
                            bottom = IglooTheme.spacing.md,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .leadingEdgeFade(insetStart)
                            .testTag("rail_scroll_$title"),
                    ) {
                        itemsIndexed(state.items, key = { _, item -> itemKey(item) }) { index, item ->
                            val key = itemKey(item)
                            val prefixed = leftCard?.takeIf { it.first == key }?.second
                                ?: (focusedKey == null || key == enteredOnKey)
                            prefixedAsComposed[key] = prefixed
                            val spokenTitle = title.takeIf { prefixed }
                            CompositionLocalProvider(LocalMediaSectionTitle provides spokenTitle) {
                                itemContent(
                                    item,
                                    (if (index == state.items.lastIndex) Modifier.endsRowForAccessibility() else Modifier)
                                        .hiddenFromAccessibilityIf(screenReader && entryOnly && !hasFocus && key != entryKey)
                                        .focusRequester(itemRequesters.getValue(key))
                                        .withRequester(entryRequester.takeIf { key == entryKey })
                                        .withRequester(returnRequester.takeIf { key == entryKey })
                                        .focusProperties {
                                            if (index == 0) left = leftFocusRequester
                                            if (index == state.items.lastIndex) right = FocusRequester.Cancel
                                            upFocusRequester?.let { up = it }
                                            downFocusRequester?.let { down = it }
                                        }
                                        .onFocusChanged {
                                            if (it.isFocused) {
                                                enteredOnKey = if (focusedKey == null) key else null
                                                focusedKey = key
                                                onItemFocused(key)
                                            } else {
                                                prefixedAsComposed[key]?.let { leftCard = key to it }
                                            }
                                        },
                                    cardAspect,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The cards speak the title, so TalkBack skips the heading: its cursor would part from input focus
 * there. With the cards below the fold the heading is its one way in, and hands the focus on.
 */
@Composable
private fun Modifier.railEntry(hidden: Boolean, entry: FocusRequester): Modifier {
    val scope = rememberCoroutineScope()
    val reveal = remember { BringIntoViewRequester() }
    return bringIntoViewRequester(reveal).semantics {
        if (hidden) {
            hideFromAccessibility()
        } else {
            focused = false
            requestFocus {
                scope.launch {
                    reveal.bringIntoView()
                    // TalkBack ignores a focus change right after its own move.
                    awaitAccessibilitySnapshot(ANNOUNCED_FOCUS_WAIT_MS)
                    entry.requestFocusSafely()
                }
                true
            }
        }
    }
}

/** Only the first cell is focusable; [cardAspect] must match the real card (§10). Static (§7.2). */
// The anchor's modifier, not this composable's, which is what lint's naming rule is about.
@Suppress("ModifierParameter")
@Composable
private fun RailSkeleton(
    anchorModifier: Modifier,
    loadingLabel: String,
    cardAspect: Float,
    cardWidth: Dp,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(vertical = IglooTheme.spacing.md),
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
    ) {
        IglooSkeletonAnchorCell(
            anchorModifier = anchorModifier,
            loadingLabel = loadingLabel,
            cardAspect = cardAspect,
            cardWidth = cardWidth,
        )
        repeat(SKELETON_CELLS - 1) {
            IglooSkeletonTextureCell(cardAspect = cardAspect, cardWidth = cardWidth)
        }
    }
}

@Composable
private fun railErrorWidth(): Dp =
    IglooTheme.layout.posterWidth * 3 + IglooTheme.spacing.md * 2

private const val SKELETON_CELLS = 6

/** Past the row's own top padding, so some of a card shows. */
private const val CARDS_ON_SCREEN_FRACTION = 0.07f
