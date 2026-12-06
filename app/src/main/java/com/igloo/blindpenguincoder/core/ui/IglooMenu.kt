package com.igloo.blindpenguincoder.core.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.rememberOverlayReveal
import com.igloo.blindpenguincoder.core.design.scaled
import kotlin.math.roundToInt

data class IglooMenuItem(
    val label: String,
    val onSelect: () -> Unit,
    val destructive: Boolean = false,
    val separatorBefore: Boolean = false,
)

/**
 * In-tree like [IglooConfirmDialog] (§9.3) and unscrimmed: a menu is local chrome (§9.1). The
 * caller restores focus in [onDismiss] and must gate its own Back handlers while this is composed.
 */
@Composable
fun IglooMenu(
    title: String,
    items: List<IglooMenuItem>,
    anchorBounds: Rect,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    require(items.isNotEmpty()) { "A menu with no items has nothing to focus." }
    val colors = IglooTheme.colors

    BackHandler(onBack = onDismiss)

    val reveal by rememberOverlayReveal("menuReveal")

    val requesters = remember(items.size) { List(items.size) { FocusRequester() } }
    LaunchedEffect(Unit) { requesters.first().requestFocus() }

    val gap = IglooTheme.spacing.xs
    val safeHorizontal = IglooTheme.layout.safeAreaHorizontal
    val safeVertical = IglooTheme.layout.safeAreaVertical

    Layout(
        content = {
            Column(
                modifier = Modifier
                    .width(MENU_WIDTH.scaled())
                    .graphicsLayer { alpha = reveal }
                    .iglooSurface(radius = IglooTheme.radius.lg, fill = colors.card)
                    // Padding on every side so a row's focus glow isn't clipped by the surface.
                    .padding(IglooTheme.spacing.xs)
                    .semantics {
                        paneTitle = title
                        isTraversalGroup = true
                    }
                    .testTag("more_menu"),
            ) {
                items.forEachIndexed { index, item ->
                    if (item.separatorBefore) {
                        MenuSeparator()
                    }
                    MenuRow(
                        item = item,
                        modifier = Modifier
                            .focusRequester(requesters[index])
                            .pinnedSideways(
                                up = requesters.getOrNull(index - 1),
                                down = requesters.getOrNull(index + 1),
                            )
                            .testTag("more_menu_item_$index"),
                    )
                }
            }
        },
        modifier = modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val card = measurables.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
        val gapPx = gap.roundToPx()
        val safeHorizontalPx = safeHorizontal.roundToPx()
        val safeVerticalPx = safeVertical.roundToPx()
        val maxX = (constraints.maxWidth - safeHorizontalPx - card.width)
            .coerceAtLeast(safeHorizontalPx)
        val x = (anchorBounds.right.roundToInt() - card.width)
            .coerceIn(safeHorizontalPx, maxX)
        val below = anchorBounds.bottom.roundToInt() + gapPx
        val y = if (below + card.height > constraints.maxHeight - safeVerticalPx) {
            (anchorBounds.top.roundToInt() - gapPx - card.height).coerceAtLeast(safeVerticalPx)
        } else {
            below
        }
        layout(constraints.maxWidth, constraints.maxHeight) { card.place(x, y) }
    }
}

@Composable
private fun MenuRow(
    item: IglooMenuItem,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    var focused by remember { mutableStateOf(false) }
    val fill = when {
        focused && item.destructive -> colors.destructive
                // The rail's transparent fill would be invisible on card.
        focused -> colors.muted
        else -> Color.Transparent
    }
    val textColor = when {
        focused && item.destructive -> colors.destructiveForeground
        item.destructive -> colors.destructive
        else -> colors.cardForeground
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = IglooTheme.sizes.navItemHeight)
            .focusRing(
                focused = focused,
                radius = IglooTheme.radius.lg,
                fill = fill,
            )
            .then(modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = null,
                indication = null,
                onClick = item.onSelect,
            )
            .clearAndSetSemantics {
                contentDescription = item.label
                role = Role.Button
                onClick(label = item.label) {
                    item.onSelect()
                    true
                }
            }
            .padding(horizontal = IglooTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IglooText(
            text = item.label,
            style = IglooTheme.typography.bodyMedium,
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun MenuSeparator() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = IglooTheme.spacing.xs)
            .height(1.dp)
            .background(IglooTheme.colors.border),
    )
}

/** Wide enough for the longest item at the clamped font scale. */
private val MENU_WIDTH = 280.dp
