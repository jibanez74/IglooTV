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
import com.igloo.blindpenguincoder.core.ui.formatCount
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
 * §12: the count line is a polite live region that re-announces on every appended page, so it
 * speaks counts only, never titles.
 */
@Composable
internal fun PaneHeader(
    title: String,
    countText: String,
    countDescription: String,
    countTag: String,
    notice: String?,
    contentInset: PaddingValues,
    noticeTag: String? = null,
    actions: @Composable RowScope.() -> Unit,
) {
    val colors = IglooTheme.colors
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
                    color = colors.foreground,
                    modifier = Modifier
                        .alignByBaseline()
                        .semantics { heading() },
                )
                // The spoken line has its own fixed 1dp node: TalkBack re-reads a live region on
                // any
                // text or layout change, so one shared node re-announced counts on tab switches
                // (Shield).
                Box(modifier = Modifier.alignByBaseline().weight(1f)) {
                    IglooText(
                        text = countText,
                        style = IglooTheme.typography.bodyMedium,
                        color = colors.mutedForeground,
                        modifier = Modifier.semantics { hideFromAccessibility() },
                    )
                    PoliteAnnouncement(countDescription, Modifier.testTag(countTag))
                }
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
internal fun <T> PaneTabRow(
    tabs: List<T>,
    selected: T,
    presentation: (T) -> TabPresentation,
    testTag: String,
    contentInset: PaddingValues,
    tabRowRequester: FocusRequester,
    navigationRequester: FocusRequester,
    upRequester: FocusRequester,
    downRequester: FocusRequester,
    onSelectTab: (T) -> Unit,
    onPressTab: (T) -> Unit,
    onFocusChanged: (String, Boolean) -> Unit,
) {
    IglooTabRow(
        modifier = Modifier
            .insetHorizontally(contentInset)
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
                modifier = Modifier
                    .withRequester(tabRowRequester.takeIf { tab == selected })
                    .onFocusChanged { onFocusChanged(spec.key, it.isFocused) }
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
internal fun Modifier.paneCardlessAnchor(
    contentStartRequester: FocusRequester,
    returnRequester: FocusRequester,
    cardlessHandoffRequester: FocusRequester,
    navigationRequester: FocusRequester,
    upRequester: FocusRequester,
    focusOwnership: PaneFocusOwnership,
): Modifier = this
    .withRequester(contentStartRequester)
    .withRequester(returnRequester)
    .withRequester(cardlessHandoffRequester)
    .focusProperties {
        left = navigationRequester
        up = upRequester
        right = FocusRequester.Cancel
    }
    .onFocusChanged { focusOwnership.onCardlessFocusChanged(it.isFocused) }

// The anchor's modifier, not this composable's; lint's naming rule is about the latter.
@Suppress("ModifierParameter")
@Composable
internal fun PaneFirstPageError(
    message: String,
    retryLabel: String,
    onRetry: () -> Unit,
    anchorModifier: Modifier,
    contentInset: PaddingValues,
) {
    IglooInlineError(
        message = message,
        actionText = "Retry",
        actionSemanticLabel = retryLabel,
        onAction = onRetry,
        actionModifier = anchorModifier,
        modifier = Modifier.padding(contentInset),
    )
}

// The anchor's modifier, not this composable's; lint's naming rule is about the latter.
@Suppress("ModifierParameter")
@Composable
internal fun PaneEmpty(
    icon: ImageVector,
    message: String,
    anchorModifier: Modifier,
    contentInset: PaddingValues,
) {
    IglooFocusableEmpty(
        anchorModifier = anchorModifier,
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

internal fun showingCountLine(
    loadedCount: Int,
    total: Long,
    noun: String,
    pluralNoun: String,
    append: AppendState,
): String = buildString {
    append("Showing $loadedCount of ${formatCount(total)} $noun")
    if (append == AppendState.Loading) append(". Loading more $pluralNoun.")
}
