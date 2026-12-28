package com.igloo.blindpenguincoder.feature.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.core.ui.IglooFocusableEmpty
import com.igloo.blindpenguincoder.core.ui.IglooInlineError
import com.igloo.blindpenguincoder.core.ui.IglooNotice
import com.igloo.blindpenguincoder.core.ui.IglooTab
import com.igloo.blindpenguincoder.core.ui.IglooTabRow
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.PoliteAnnouncement
import com.igloo.blindpenguincoder.core.ui.endsRowForAccessibility
import com.igloo.blindpenguincoder.core.ui.formatCount
import com.igloo.blindpenguincoder.core.ui.hiddenFromAccessibilityIf
import com.igloo.blindpenguincoder.core.ui.insetHorizontally
import com.igloo.blindpenguincoder.core.ui.withRequester

data class TabPresentation(
    val label: String,
    val semanticLabel: String,
    /** Doubles as the focus-ownership key ([PaneFocusOwnership]) and the test tag. */
    val key: String,
)

/**
 * §8.3: the gutter belongs inside the scroll surface; its own vertical room keeps the focus scale
 * and glow unclipped at the first row, and the last row clear of overscan.
 */
@Composable
fun PaddingValues.asScrollPadding(): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(direction),
        end = calculateEndPadding(direction),
        top = IglooTheme.spacing.md,
        bottom = IglooTheme.layout.safeAreaVertical,
    )
}

const val REFRESH_LABEL = "Refresh"
const val REFRESHING_LABEL = "Refreshing…"

const val GRID_PREFETCH_ROWS = 2

const val SKELETON_ROWS = 3

/**
 * §12: the count line is a polite live region, so it speaks counts only, never titles, and a
 * change waits for the focused card to be heard first ([PaneFocusOwnership.awaitItemRest]).
 */
@Composable
internal fun PaneHeader(
    title: String,
    countText: String,
    countDescription: String,
    countTag: String,
    notice: String?,
    contentInset: PaddingValues,
    focusOwnership: PaneFocusOwnership,
    noticeTag: String? = null,
    actions: @Composable RowScope.() -> Unit,
) {
    var spokenCount by remember { mutableStateOf(countDescription) }
    LaunchedEffect(countDescription) {
        if (countDescription != spokenCount) focusOwnership.awaitItemRest()
        spokenCount = countDescription
    }
    PaneTitleHeader(
        title = title,
        notice = notice,
        noticeTag = noticeTag,
        contentInset = contentInset,
        count = {
            // The spoken line has its own fixed 1dp node: TalkBack re-reads a live region on any
            // text or layout change, so one shared node re-announced counts on tab switches
            // (Shield).
            Box(modifier = Modifier.alignByBaseline().weight(1f)) {
                IglooText(
                    text = countText,
                    style = IglooTheme.typography.bodyMedium,
                    color = IglooTheme.colors.mutedForeground,
                    modifier = Modifier.semantics { hideFromAccessibility() },
                )
                PoliteAnnouncement(spokenCount, Modifier.testTag(countTag))
            }
        },
        actions = actions,
    )
}

/** The header on its own, for a pane with nothing to count (§11.7). */
@Composable
internal fun PaneTitleHeader(
    title: String,
    notice: String?,
    noticeTag: String?,
    contentInset: PaddingValues,
    count: @Composable RowScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(contentInset)
            .padding(top = IglooTheme.layout.safeAreaVertical),
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.lg),
        // Top, not centred: a centred column shifts when the caption wraps or the notice arrives,
        // and TalkBack re-reads the moved count node.
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.xs),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md)) {
                IglooText(
                    text = title,
                    style = IglooTheme.typography.titleLarge,
                    color = IglooTheme.colors.foreground,
                    modifier = Modifier
                        .alignByBaseline()
                        .semantics { heading() },
                )
                count()
            }
            if (notice != null) {
                IglooNotice(
                    text = notice,
                    modifier = if (noticeTag != null) Modifier.testTag(noticeTag) else Modifier,
                )
            }
        }
        actions()
    }
}

/**
 * Never disabled: IglooButton is focusable only through its clickable branch, so disabling it
 * would drop the focused node; the view model guards the repeat press. §7.2: no spinner.
 */
@Composable
internal fun PaneRefreshButton(
    refreshing: Boolean,
    semanticLabel: String,
    onRefresh: () -> Unit,
    modifier: Modifier,
    label: String = REFRESH_LABEL,
    restingState: String? = null,
) {
    IglooButton(
        text = if (refreshing) REFRESHING_LABEL else label,
        labelVariants = listOf(label, REFRESHING_LABEL),
        onClick = onRefresh,
        variant = IglooButtonVariant.Ghost,
        semanticLabel = semanticLabel,
        stateDescription = if (refreshing) "Refreshing" else restingState,
        modifier = modifier,
    )
}

/** The header and the rows below are the strip's siblings, so both vertical edges are wired. */
@Composable
internal fun <T> PaneGridWiring.PaneTabRow(
    tabs: List<T>,
    selected: T,
    presentation: (T) -> TabPresentation,
    testTag: String,
    upRequester: FocusRequester,
    downRequester: FocusRequester,
    onSelectTab: (T) -> Unit,
    onPressTab: (T) -> Unit,
) {
    var hasFocus by remember { mutableStateOf(false) }
    IglooTabRow(
        modifier = Modifier
            .insetHorizontally(contentInset)
            .onFocusChanged { hasFocus = it.hasFocus }
            .testTag(testTag),
    ) {
        tabs.forEachIndexed { index, tab ->
            val spec = presentation(tab)
            IglooTab(
                text = spec.label,
                selected = tab == selected,
                onSelect = { onSelectTab(tab) },
                onPress = { onPressTab(tab) },
                semanticLabel = spec.semanticLabel,
                actionLabel = "Show ${spec.semanticLabel.lowercase()}",
                modifier = (if (index == tabs.lastIndex) Modifier.endsRowForAccessibility() else Modifier)
                    // §6.3: a tab selects on focus, so TalkBack's geometry must not enter on another.
                    .hiddenFromAccessibilityIf(screenReader && !hasFocus && tab != selected)
                    .withRequester(focusOwnership.selectedTab.takeIf { tab == selected })
                    .onFocusChanged { focusOwnership.onChromeFocusChanged(spec.key, it.isFocused) }
                    .focusProperties {
                        up = upRequester
                        down = downRequester
                        if (index == 0) left = navigationRequester
                        if (index == tabs.lastIndex) right = FocusRequester.Cancel
                    }
                    .testTag(spec.key),
            )
        }
    }
}

/**
 * Carries every requester: an overlay can outlive its card, and a detached return requester
 * silently no-ops, so the overlay's disposal would drop focus into the navigation rail.
 */
internal fun Modifier.cardlessAnchor(grid: PaneGridWiring): Modifier = this
    .withRequester(grid.contentStartRequester)
    .withRequester(grid.returnRequester)
    .withRequester(grid.focusOwnership.cardless)
    .focusProperties {
        left = grid.navigationRequester
        up = grid.upRequester
        right = FocusRequester.Cancel
    }
    .onFocusChanged { grid.focusOwnership.onCardlessFocusChanged(it.isFocused) }

@Composable
internal fun PaneGridWiring.PaneFirstPageError(
    message: String,
    retryLabel: String,
    onRetry: () -> Unit,
) {
    IglooInlineError(
        message = message,
        actionText = "Retry",
        actionSemanticLabel = retryLabel,
        onAction = onRetry,
        actionModifier = Modifier.cardlessAnchor(this),
        modifier = Modifier.padding(contentInset),
    )
}

@Composable
internal fun PaneGridWiring.PaneEmpty(
    icon: ImageVector,
    message: String,
) {
    IglooFocusableEmpty(
        anchorModifier = Modifier.cardlessAnchor(this),
        icon = icon,
        message = message,
        contentPadding = IglooTheme.spacing.lg,
        modifier = Modifier
            .fillMaxWidth()
            .padding(contentInset),
        contentAlignment = Alignment.Center,
    )
}

internal fun paneCountLine(total: Long?, noun: (Long) -> String): String =
    if (total == null) "—" else "${formatCount(total)} ${noun(total)}"

/**
 * How far the list got is said only once paging stops: a live region speaks every change, so a
 * page landing midway must leave this line alone. Every line differs from [paneCountLine], which
 * the header may already hold when the first page lands.
 */
internal fun showingCountLine(
    loadedCount: Int,
    total: Long,
    noun: String,
    pluralNoun: String,
    append: AppendState,
): String = when (append) {
    AppendState.Loading -> "Loading more $pluralNoun"
    AppendState.Idle -> "Showing ${formatCount(total)} $noun"
    AppendState.End, is AppendState.Error -> "Showing $loadedCount of ${formatCount(total)} $noun"
}
