package com.igloo.blindpenguincoder.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import com.igloo.blindpenguincoder.core.design.IglooTheme

/**
 * §9.1. Not an [IglooButton] variant: a selected fill on an *unfocused* node is outside the button
 * contract. Selected is a `primary` fill that holds through focus; focus is the §6.1 ring.
 */
@Composable
fun IglooFilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    semanticLabel: String,
    actionLabel: String,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    SelectablePill(
        text = text,
        selected = selected,
        onPress = onClick,
        radius = IglooTheme.radius.lg,
        minHeight = IglooTheme.sizes.controlHeight,
        restForeground = colors.foreground,
        modifier = modifier,
    ) {
        selectableFilter(semanticLabel, selected, actionLabel, onClick)
    }
}

internal fun SemanticsPropertyReceiver.selectableFilter(
    label: String,
    selected: Boolean,
    actionLabel: String,
    onClick: () -> Unit,
) {
    contentDescription = label
    role = Role.Button
    if (selected) stateDescription = SELECTED_STATE_DESCRIPTION
    onClick(label = actionLabel) {
        onClick()
        true
    }
}

private const val SELECTED_STATE_DESCRIPTION = "Selected"
