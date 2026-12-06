package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.igloo.blindpenguincoder.core.design.IglooTheme

/**
 * Above the fields it refers to, so an open keyboard can't cover it. The live region is on the
 * text: a merged container would swallow the action's node. Polite where several can show at once.
 */
@Composable
fun IglooInlineError(
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    actionSemanticLabel: String = actionText.orEmpty(),
    onAction: (() -> Unit)? = null,
    actionModifier: Modifier = Modifier,
    liveRegionMode: LiveRegionMode = LiveRegionMode.Assertive,
) {
    val colors = IglooTheme.colors

    Column(
        modifier = modifier
            .fillMaxWidth()
            .iglooSurface(
                radius = IglooTheme.radius.lg,
                fill = colors.destructive.copy(alpha = 0.10f),
                border = colors.destructive.copy(alpha = 0.25f),
            )
            .padding(IglooTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        IglooText(
            text = message,
            style = IglooTheme.typography.bodyMedium,
            color = colors.destructive,
            modifier = Modifier.semantics {
                liveRegion = liveRegionMode
                error(message)
            },
        )
        if (actionText != null && onAction != null) {
            IglooButton(
                text = actionText,
                onClick = onAction,
                variant = IglooButtonVariant.Ghost,
                // Caller's modifier first: a width it sets has to bound the fill.
                modifier = actionModifier.fillMaxWidth(),
                semanticLabel = actionSemanticLabel,
            )
        }
    }
}

/**
 * Assertive: the user is waiting on this page (§10). Pinned because the host is still composed
 * underneath, and an escaped spatial search would strand focus where nobody can see.
 */
@Composable
internal fun IglooPinnedError(
    message: String,
    actionText: String,
    actionSemanticLabel: String,
    actionRequester: FocusRequester,
    onAction: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(IglooTheme.layout.safeAreaHorizontal),
        contentAlignment = Alignment.Center,
    ) {
        IglooInlineError(
            message = message,
            actionText = actionText,
            actionSemanticLabel = actionSemanticLabel,
            onAction = onAction,
            actionModifier = Modifier
                .focusRequester(actionRequester)
                .pinnedToScreen(),
            modifier = Modifier.width(IglooTheme.layout.dialogWidth),
        )
    }
}
