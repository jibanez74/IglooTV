package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_CONTROL_FILL
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_DESTRUCTIVE
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_DESTRUCTIVE_FILL
import com.igloo.blindpenguincoder.core.design.focusFill
import com.igloo.blindpenguincoder.core.design.recessedPrimary
import com.igloo.blindpenguincoder.core.design.recessedPrimaryContent

enum class IglooButtonVariant { Primary, Ghost, Destructive, OutlineDestructive }

/**
 * [overMedia] keeps the §3.2 ground through focus: the theme-tracking focus fill is what §3.2
 * forbids over media. A null [onClick] stays focusable but inert; [enabled] = false is "disabled".
 */
@Composable
fun IglooButton(
    text: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    variant: IglooButtonVariant = IglooButtonVariant.Primary,
    enabled: Boolean = true,
    semanticLabel: String = text,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    overMedia: Boolean = false,
    stateDescription: String? = null,
    actionLabel: String? = null,
    recessed: Boolean = false,
    labelVariants: List<String> = emptyList(),
) {
    val colors = IglooTheme.colors
    var focused by remember { mutableStateOf(false) }
    val trackFocus = rememberFocusAcrossLiveSwap(live = onClick != null)
    val background = when (variant) {
        IglooButtonVariant.Primary -> when {
            !enabled -> colors.primary.copy(alpha = 0.4f)
            recessed -> colors.recessedPrimary()
            else -> colors.primary
        }
        IglooButtonVariant.Ghost, IglooButtonVariant.OutlineDestructive -> when {
            // The destructive label needs the heavier ground where a hero fades into light.
            overMedia && variant == IglooButtonVariant.OutlineDestructive ->
                OVER_MEDIA_DESTRUCTIVE_FILL
            overMedia -> OVER_MEDIA_CONTROL_FILL
            focused -> colors.focusFill()
            else -> Color.Transparent
        }
        IglooButtonVariant.Destructive ->
            if (enabled) colors.destructive else colors.destructive.copy(alpha = 0.4f)
    }
    val foreground = when (variant) {
        IglooButtonVariant.Primary -> when {
            overMedia -> Color.White
            enabled && recessed -> colors.recessedPrimaryContent()
            else -> colors.primaryForeground
        }
        IglooButtonVariant.Ghost -> if (overMedia) Color.White else colors.foreground
        IglooButtonVariant.Destructive ->
            if (overMedia) Color.White else colors.destructiveForeground
        IglooButtonVariant.OutlineDestructive ->
            if (overMedia) OVER_MEDIA_DESTRUCTIVE else colors.destructive
    }

    Box(
        modifier = modifier
            .heightIn(min = IglooTheme.sizes.controlHeight)
            .focusRing(
                focused = focused,
                radius = IglooTheme.radius.lg,
                fill = background,
                // The outline the variant is named for wears the label's colour.
                restColor = foreground.takeIf { variant == IglooButtonVariant.OutlineDestructive },
            )
            .focusRequester(trackFocus.requester)
            .onFocusChanged {
                focused = it.isFocused
                trackFocus.onFocusChanged(it.isFocused)
            }
            .then(
                when {
                    !enabled -> Modifier
                    onClick != null -> Modifier.clickable(
                        interactionSource = null,
                        indication = null,
                        onClick = onClick,
                    )
                    else -> Modifier.focusable()
                },
            )
            .clearAndSetSemantics {
                contentDescription = semanticLabel
                if (onClick != null || !enabled) role = Role.Button
                if (!enabled) {
                    disabled()
                }
                if (stateDescription != null) this.stateDescription = stateDescription
                if (enabled && onClick != null) {
                    onClick(label = actionLabel ?: semanticLabel) {
                        onClick()
                        true
                    }
                }
            }
            .padding(horizontal = IglooTheme.spacing.lg),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
        ) {
            if (icon != null) {
                IglooGlyph(icon = icon, tint = iconTint ?: foreground)
            }
            Box(contentAlignment = Alignment.Center) {
                labelVariants.filter { it != text }.forEach { reserved ->
                    IglooText(
                        text = reserved,
                        style = IglooTheme.typography.bodyLarge,
                        color = Color.Transparent,
                        maxLines = 1,
                    )
                }
                IglooText(
                    text = text,
                    style = IglooTheme.typography.bodyLarge,
                    color = foreground,
                    maxLines = 1,
                )
            }
        }
    }
}

/** The glyph alone says nothing to TalkBack, so [semanticLabel] is mandatory. */
@Composable
fun IglooIconButton(
    icon: ImageVector,
    semanticLabel: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    overMedia: Boolean = false,
    iconTint: Color? = null,
    stateDescription: String? = null,
    actionLabel: String? = null,
) {
    val colors = IglooTheme.colors
    var focused by remember { mutableStateOf(false) }
    val trackFocus = rememberFocusAcrossLiveSwap(live = onClick != null)
    val background = when {
        overMedia -> OVER_MEDIA_CONTROL_FILL
        focused -> colors.focusFill()
        else -> Color.Transparent
    }
    val foreground = if (overMedia) Color.White else colors.foreground

    Box(
        modifier = modifier
            .heightIn(min = IglooTheme.sizes.controlHeight)
            .widthIn(min = IglooTheme.sizes.controlHeight)
            .focusRing(
                focused = focused,
                radius = IglooTheme.radius.lg,
                fill = background,
            )
            .focusRequester(trackFocus.requester)
            .onFocusChanged {
                focused = it.isFocused
                trackFocus.onFocusChanged(it.isFocused)
            }
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = null,
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier.focusable()
                },
            )
            .clearAndSetSemantics {
                contentDescription = semanticLabel
                if (stateDescription != null) this.stateDescription = stateDescription
                if (onClick != null) {
                    role = Role.Button
                    onClick(label = actionLabel ?: semanticLabel) {
                        onClick()
                        true
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        IglooGlyph(icon = icon, tint = iconTint ?: foreground)
    }
}

internal class LiveSwapFocus(
    val requester: FocusRequester,
    val onFocusChanged: (Boolean) -> Unit,
)

/**
 * Inert `focusable()` and live `clickable` are different focus nodes; swapping drops focus from a
 * control that holds it (a watch room's Watch did), so it is refocused after the swap.
 */
@Composable
internal fun rememberFocusAcrossLiveSwap(live: Boolean): LiveSwapFocus {
    val requester = remember { FocusRequester() }
    // Under TalkBack the request waits for the snapshot, or TV TalkBack can drop it (§9 swap rule).
    val track = rememberRefocusAfterSwap(live) { requester.requestFocusSafely() }
    return remember(requester, track) { LiveSwapFocus(requester, track) }
}
