package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.focusFill

/** §9.1. Internal on purpose: a third caller gets a third named wrapper, not these parameters. */
@Composable
internal fun SelectablePill(
    text: String,
    selected: Boolean,
    onPress: () -> Unit,
    radius: Dp,
    minHeight: Dp,
    restForeground: Color,
    modifier: Modifier = Modifier,
    scaleOnFocus: Boolean = true,
    onFocusChanged: (Boolean) -> Unit = {},
    semantics: SemanticsPropertyReceiver.() -> Unit,
) {
    val colors = IglooTheme.colors
    var focused by remember { mutableStateOf(false) }
    val background = when {
        selected -> colors.primary
        focused -> colors.focusFill()
        else -> Color.Transparent
    }
    val foreground = when {
        selected -> colors.primaryForeground
        focused -> colors.foreground
        else -> restForeground
    }

    Box(
        modifier = modifier
            .heightIn(min = minHeight)
            .focusRing(
                focused = focused,
                radius = radius,
                fill = background,
                scaleOnFocus = scaleOnFocus,
            )
            .onFocusChanged {
                focused = it.isFocused
                onFocusChanged(it.isFocused)
            }
            .clickable(
                interactionSource = null,
                indication = null,
                onClick = onPress,
            )
            .clearAndSetSemantics(semantics)
            .padding(horizontal = IglooTheme.spacing.md),
        contentAlignment = Alignment.Center,
    ) {
        IglooText(
            text = text,
            style = IglooTheme.typography.bodyMedium,
            color = foreground,
            maxLines = 1,
        )
    }
}
