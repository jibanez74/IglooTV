package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_CONTROL_FILL
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_HAIRLINE

/** Chrome, not a control: a non-focusable on [focusRing] would carry a ring it never shows. */
@Composable
fun Modifier.iglooSurface(
    radius: Dp,
    fill: Color,
    border: Color = IglooTheme.colors.border,
): Modifier {
    val shape = RoundedCornerShape(radius)
    return clip(shape)
        .background(fill, shape)
        .border(IglooTheme.focus.restWidth, border, shape)
}

/** Over media, the §3.2 chip ground; on a plain canvas, the muted fill and theme border. */
@Composable
internal fun Modifier.overMediaPill(overMedia: Boolean): Modifier {
    val colors = IglooTheme.colors
    return iglooSurface(
        radius = IglooTheme.radius.pill,
        fill = if (overMedia) OVER_MEDIA_CONTROL_FILL else colors.muted,
        border = if (overMedia) OVER_MEDIA_HAIRLINE else colors.border,
    )
}
