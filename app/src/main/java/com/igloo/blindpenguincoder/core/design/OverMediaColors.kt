package com.igloo.blindpenguincoder.core.design

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// §3.2 over-media literals: deliberately not theme tokens, licensed only by media behind them.

internal val OVER_MEDIA_CONTROL_FILL = Color.Black.copy(alpha = 0.45f)

internal val OVER_MEDIA_HAIRLINE = Color.White.copy(alpha = 0.25f)

internal val OVER_MEDIA_SECONDARY = Color.White.copy(alpha = 0.85f)

internal val OVER_MEDIA_TERTIARY = Color.White.copy(alpha = 0.75f)

internal val OVER_MEDIA_TRACK = Color.Black.copy(alpha = 0.40f)

/** §9.1. Lighter than dark `destructive`, which misses 4.5:1 on its fill over a light canvas. */
internal val OVER_MEDIA_DESTRUCTIVE = Color(0xFFFCA5A5)

/** Heavier than the control fill: at 0.45 the label is under 2:1 over a bare light canvas. */
internal val OVER_MEDIA_DESTRUCTIVE_FILL = Color.Black.copy(alpha = 0.70f)

/** §11.4: white holds 8.5:1 over a white picture. */
internal val OVER_MEDIA_TILE_BAND = Color.Black.copy(alpha = 0.70f)

/** Fixed navy: a `muted` box is near-white in light and turns over-media text into a grey smear. */
internal val MEDIA_FALLBACK_TILE = Color(0xFF0F1A2E)

internal val MEDIA_FALLBACK_GLYPH = Color(0xFF8094AE)

internal val OVER_MEDIA_SIDE_SCRIM: Brush = Brush.horizontalGradient(
    0f to Color.Black.copy(alpha = 0.80f),
    0.65f to Color.Black.copy(alpha = 0.55f),
    1f to Color.Black.copy(alpha = 0f),
)

/** §11.4.1: where a details hero starts to fade into its ground, as a fraction of its height. */
internal const val DETAILS_FADE_START = 0.45f
