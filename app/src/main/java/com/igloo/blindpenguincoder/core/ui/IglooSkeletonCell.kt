package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.scaled

/** Sized like the card it stands in for; [Dp.Unspecified] [cardWidth] fills a grid cell. */
@Composable
internal fun IglooSkeletonCell(
    focused: Boolean,
    cardAspect: Float,
    cardWidth: Dp,
    modifier: Modifier = Modifier,
    artworkRadius: Dp = IglooTheme.radius.lg,
) {
    Column(
        modifier = modifier.cardWidth(cardWidth),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(cardAspect)
                .focusRing(
                    focused = focused,
                    radius = artworkRadius,
                    fill = IglooTheme.colors.muted,
                ),
        )
        SkeletonStub(height = 14.dp, modifier = Modifier.fillMaxWidth(0.9f))
        SkeletonStub(height = 10.dp, modifier = Modifier.fillMaxWidth(0.5f))
    }
}

@Composable
internal fun SkeletonStub(
    height: Dp,
    modifier: Modifier = Modifier,
    fill: Color = IglooTheme.colors.muted,
) {
    Box(
        modifier = modifier
            .height(height.scaled())
            .background(fill, RoundedCornerShape(IglooTheme.radius.sm)),
    )
}

/** No live region, for the reason [IglooFocusableEmpty] gives. */
// The anchor's modifier, not this composable's; lint's naming rule is about the latter.
@Suppress("ModifierParameter")
@Composable
internal fun IglooSkeletonAnchorCell(
    anchorModifier: Modifier,
    loadingLabel: String,
    cardAspect: Float,
    cardWidth: Dp,
    artworkRadius: Dp = IglooTheme.radius.lg,
) {
    SkeletonAnchor(anchorModifier, loadingLabel) { focused, modifier ->
        IglooSkeletonCell(
            focused = focused,
            cardAspect = cardAspect,
            cardWidth = cardWidth,
            artworkRadius = artworkRadius,
            modifier = modifier,
        )
    }
}

// The anchor's modifier, not this composable's; lint's naming rule is about the latter.
@Suppress("ModifierParameter")
@Composable
internal fun SkeletonAnchor(
    anchorModifier: Modifier,
    loadingLabel: String,
    cell: @Composable (focused: Boolean, modifier: Modifier) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    cell(
        focused,
        anchorModifier
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .semantics { contentDescription = loadingLabel },
    )
}

@Composable
internal fun IglooSkeletonTextureCell(
    cardAspect: Float,
    cardWidth: Dp,
    modifier: Modifier = Modifier,
    artworkRadius: Dp = IglooTheme.radius.lg,
) {
    IglooSkeletonCell(
        focused = false,
        cardAspect = cardAspect,
        cardWidth = cardWidth,
        artworkRadius = artworkRadius,
        modifier = modifier.semantics { hideFromAccessibility() },
    )
}
