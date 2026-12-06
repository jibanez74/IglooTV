package com.igloo.blindpenguincoder.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooTheme

/**
 * §8.3: a paint, not a clip or padding, which would turn the inset back into a gutter. Zero at the
 * first item's resting edge so a focused card's 1.05x overhang is untouched.
 */
@Composable
internal fun Modifier.leadingEdgeFade(insetStart: Dp): Modifier {
    if (insetStart <= 0.dp) return this
    val canvas = IglooTheme.colors.background
    val direction = LocalLayoutDirection.current
    return drawWithCache {
        val width = insetStart.toPx()
        val isRtl = direction == LayoutDirection.Rtl
        val left = if (isRtl) size.width - width else 0f
        val brush = Brush.horizontalGradient(
            0f to canvas,
            FADE_OPAQUE_FRACTION to canvas,
            1f to canvas.copy(alpha = 0f),
            startX = if (isRtl) size.width else 0f,
            endX = if (isRtl) left else width,
        )
        val fadeSize = Size(width, size.height)
        onDrawWithContent {
            drawContent()
            drawRect(brush, topLeft = Offset(left, 0f), size = fadeSize)
        }
    }
}

/** At half, a card ending under the icon strip still read as a stripe on a Shield. */
private const val FADE_OPAQUE_FRACTION = 0.65f
