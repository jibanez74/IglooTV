package com.igloo.blindpenguincoder.core.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import com.igloo.blindpenguincoder.core.design.IglooTheme

/**
 * §9.3. In-tree, not a `Dialog` window: that would drop the §12.1 font-scale clamp and put Back
 * out of reach of tests. Host it last in the screen; the caller restores focus in [onDismiss].
 */
@Composable
fun IglooConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmVariant: IglooButtonVariant = IglooButtonVariant.Primary,
    pending: Boolean = false,
    pendingText: String = confirmText,
) {
    val dismissFocus = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }

    // The host must gate its own Back handlers while this is composed (§9.3). Live even while
    // pending: the work belongs to a ViewModel, and a dead remote is the worse trade.
    BackHandler(onBack = onDismiss)

    IglooDialogCard(title = title) {
    // Not mutedForeground: at 5.08:1 on card it misses the §12 body target.
        IglooText(
            text = body,
            style = IglooTheme.typography.bodyMedium,
            color = IglooTheme.colors.cardForeground,
        )

        if (pending) {
            IglooPendingRow(text = pendingText)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
            ) {
                // Dismiss first: the destructive action is never the default. Every exit is
                // pinned to Cancel so focus can't fall through to what sits behind the scrim.
                IglooButton(
                    text = dismissText,
                    onClick = onDismiss,
                    variant = IglooButtonVariant.Ghost,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(dismissFocus)
                        .focusProperties {
                            left = FocusRequester.Cancel
                            up = FocusRequester.Cancel
                            down = FocusRequester.Cancel
                            right = confirmFocus
                        },
                )
                IglooButton(
                    text = confirmText,
                    onClick = onConfirm,
                    variant = confirmVariant,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(confirmFocus)
                        .focusProperties {
                            right = FocusRequester.Cancel
                            up = FocusRequester.Cancel
                            down = FocusRequester.Cancel
                            left = dismissFocus
                        },
                )
            }
            LaunchedEffect(Unit) { dismissFocus.requestFocus() }
        }
    }
}

/**
 * Not disabled buttons: `clickable(enabled = false)` removes the focus target and punches a hole in
 * the in-tree modal's focus trap.
 */
@Composable
internal fun IglooPendingRow(text: String) {
    var focused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    IglooText(
        text = text,
        style = IglooTheme.typography.bodyMedium,
        color = IglooTheme.colors.cardForeground,
        modifier = Modifier
            .fillMaxWidth()
            .focusRing(focused = focused, radius = IglooTheme.radius.lg, scaleOnFocus = false)
            .focusRequester(focusRequester)
            .pinnedToScreen()
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .padding(IglooTheme.spacing.md)
            .clearAndSetSemantics {
                contentDescription = text
                liveRegion = LiveRegionMode.Polite
            },
    )

    LaunchedEffect(Unit) { focusRequester.requestFocus() }
}
