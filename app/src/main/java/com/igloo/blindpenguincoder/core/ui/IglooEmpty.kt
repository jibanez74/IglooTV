package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import com.igloo.blindpenguincoder.core.design.IglooTheme

/** §10. Visual only: [IglooFocusableEmpty] owns the semantics. */
@Composable
internal fun IglooEmpty(
    icon: ImageVector,
    message: String,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
    ) {
        IglooGlyph(
            icon = icon,
            tint = colors.mutedForeground.copy(alpha = 0.6f),
            size = IglooTheme.icons.lg,
        )
        IglooText(
            text = message,
            style = IglooTheme.typography.bodyMedium,
            color = colors.mutedForeground,
        )
    }
}

/**
 * Focusable so the pane keeps an anchor. No live region: on a focus target it re-reads on every
 * focus change, and TalkBack already speaks a description change under its cursor (§6.3).
 */
// The anchor's modifier, not this composable's; lint's naming rule is about the latter.
@Suppress("ModifierParameter")
@Composable
internal fun IglooFocusableEmpty(
    anchorModifier: Modifier,
    icon: ImageVector,
    message: String,
    contentPadding: Dp,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
) {
    var focused by remember { mutableStateOf(false) }
    val spokenDescription = mediaSectionDescription(message)
    Box(
        modifier = modifier
            // Opaque, or the ring-coloured glow shows through as a second frame inside the ring.
            .focusRing(focused = focused, radius = IglooTheme.radius.lg, fill = IglooTheme.colors.background)
            .then(anchorModifier)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clearAndSetSemantics { contentDescription = spokenDescription }
            .padding(contentPadding),
        contentAlignment = contentAlignment,
    ) {
        IglooEmpty(icon = icon, message = message)
    }
}
