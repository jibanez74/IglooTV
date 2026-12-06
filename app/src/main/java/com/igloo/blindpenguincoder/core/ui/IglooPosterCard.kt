package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_TRACK

/** [description] joins the card's one TalkBack announcement, so a bar is never silent (§12). */
data class PosterCardProgress(
    val fraction: Float,
    val description: String,
)

/**
 * §8.2. A null [onClick] still renders a focusable card (every card is a landing site) but drops
 * the button role and action: announcing an action that does nothing is worse than none (§12).
 */
@Composable
fun IglooPosterCard(
    title: String,
    subtitle: String?,
    imageUrl: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    detail: String? = null,
    actionLabel: String? = null,
    semanticLabel: String? = null,
    progress: PosterCardProgress? = null,
    aspect: Float = IglooTheme.layout.posterAspect,
    width: Dp = IglooTheme.layout.posterWidth,
    fallbackIcon: ImageVector = IglooIcons.Movies,
    artworkRadius: Dp = IglooTheme.radius.lg,
    centerText: Boolean = false,
) {
    val colors = IglooTheme.colors
    var focused by remember { mutableStateOf(false) }
    val spokenDescription = mediaSectionDescription(
        semanticLabel ?: listOfNotNull(title, subtitle, detail, progress?.description)
            .joinToString(", "),
    )

    Column(
        horizontalAlignment = if (centerText) Alignment.CenterHorizontally else Alignment.Start,
        modifier = modifier
            .cardWidth(width)
            .mediaCardInteraction(
                onFocusChanged = { focused = it },
                onClick = onClick,
                description = spokenDescription,
                actionLabel = actionLabel ?: "Open $title",
            ),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
                // focusRing owns the clip, so nothing here may clip over the muted fill.
                .focusRing(
                    focused = focused,
                    radius = artworkRadius,
                    fill = colors.muted,
                ),
            contentAlignment = Alignment.Center,
        ) {
            ArtworkOrGlyph(imageUrl, fallbackIcon)
            if (progress != null) {
                ProgressTrack(
                    fraction = progress.fraction,
                    ground = OVER_MEDIA_TRACK,
                    fill = colors.primary,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        val textAlign = if (centerText) TextAlign.Center else TextAlign.Start
        IglooText(
            text = title,
            style = IglooTheme.typography.bodyMedium.copy(textAlign = textAlign),
            color = colors.foreground,
            maxLines = 2,
        )
        for (line in listOfNotNull(subtitle, detail)) {
            IglooText(
                text = line,
                style = IglooTheme.typography.label.copy(textAlign = textAlign),
                color = colors.mutedForeground,
                maxLines = 1,
            )
        }
    }
}

/** Focus observed outside the clickable (§6.3); the focus ring is the indication. */
internal fun Modifier.mediaCardInteraction(
    onFocusChanged: (Boolean) -> Unit,
    onClick: (() -> Unit)?,
    description: String,
    actionLabel: String,
    /**
     * Fires after the system long-press timeout and swallows the release's click. TalkBack gets
     * it as a [customActions] entry instead: TV has no long-click idiom.
     */
    onLongClick: (() -> Unit)? = null,
    customActions: List<CustomAccessibilityAction> = emptyList(),
): Modifier = this
    .onFocusChanged { onFocusChanged(it.isFocused) }
    .then(
        when {
            onClick == null -> Modifier.focusable()
            onLongClick == null ->
                Modifier.clickable(interactionSource = null, indication = null, onClick = onClick)
            else -> Modifier.combinedClickable(
                interactionSource = null,
                indication = null,
                onLongClick = onLongClick,
                onClick = onClick,
            )
        },
    )
    .clearAndSetSemantics {
        contentDescription = description
        if (onClick != null) {
            role = Role.Button
            onClick(label = actionLabel) {
                onClick()
                true
            }
        }
        if (customActions.isNotEmpty()) this.customActions = customActions
    }

/** Unconditional `width()` would override a grid cell's later `fillMaxWidth()` (ragged gutters). */
internal fun Modifier.cardWidth(width: Dp): Modifier =
    then(if (width == Dp.Unspecified) Modifier.fillMaxWidth() else Modifier.width(width))
