package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selectableGroup
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.igloo.blindpenguincoder.core.design.IglooTheme

/**
 * §9.1. Not `androidx.tv.material3.TabRow`, so tabs wear the §6.1 focus treatment; not
 * [Modifier.iglooSurface], whose `clip` would cut the focused tab's glow.
 */
@Composable
fun IglooTabRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = IglooTheme.colors
    val shape = RoundedCornerShape(IglooTheme.radius.lg)
    Row(
        modifier = modifier
            .background(colors.muted.copy(alpha = 0.50f), shape)
            .border(IglooTheme.focus.restWidth, colors.border.copy(alpha = 0.50f), shape)
            .padding(IglooTheme.spacing.xs)
            .semantics { selectableGroup() },
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * Selects on focus (the Android TV convention). No focus scale: a lifted tab would overlap the
 * row's border. `selected` is set only when true, or TalkBack says "not selected" on every tab.
 */
@Composable
fun IglooTab(
    text: String,
    selected: Boolean,
    onSelect: () -> Unit,
    onPress: () -> Unit,
    semanticLabel: String,
    actionLabel: String,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    SelectablePill(
        text = text,
        selected = selected,
        onPress = onPress,
        // Concentric with the row: its `lg` corner minus the `xs` inset.
        radius = IglooTheme.radius.sm,
        minHeight = IglooTheme.sizes.controlHeight - IglooTheme.spacing.xs * 2,
        restForeground = colors.mutedForeground,
        modifier = modifier,
        scaleOnFocus = false,
        onFocusChanged = { focused -> if (focused && !selected) onSelect() },
    ) {
        contentDescription = semanticLabel
        role = Role.Tab
        if (selected) this.selected = true
        onClick(label = actionLabel) {
            onPress()
            true
        }
    }
}
