package com.igloo.blindpenguincoder.core.design

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance

@Immutable
data class IglooColors(
    val background: Color,
    val foreground: Color,
    val card: Color,
    val cardForeground: Color,
    val primary: Color,
    val primaryForeground: Color,
    val muted: Color,
    val mutedForeground: Color,
    val border: Color,
    val ring: Color,
    val aurora: Color,
    val auroraForeground: Color,
    val sidebar: Color,
    val sidebarPrimary: Color,
    val destructive: Color,
    val destructiveForeground: Color,
)

val IglooDarkColors = IglooColors(
    background = Color(0xFF0A1322),
    foreground = Color(0xFFF8FAFC),
    card = Color(0xFF15233A),
    cardForeground = Color(0xFFF8FAFC),
    primary = Color(0xFF38BDF8),
    primaryForeground = Color(0xFF08131F),
    muted = Color(0xFF0F1A2E),
    mutedForeground = Color(0xFF8094AE),
    border = Color(0xFF24354E),
    ring = Color(0xFF38BDF8),
    aurora = Color(0xFFF59E0B),
    auroraForeground = Color(0xFF08131F),
    sidebar = Color(0xFF0F1A2E),
    sidebarPrimary = Color(0xFF38BDF8),
    destructive = Color(0xFFF87171),
    destructiveForeground = Color(0xFF08131F),
)

val IglooLightColors = IglooColors(
    background = Color(0xFFF2F7FC),
    foreground = Color(0xFF0A1322),
    card = Color(0xFFFFFFFF),
    cardForeground = Color(0xFF0A1322),
    primary = Color(0xFF0369A1),
    primaryForeground = Color(0xFFFFFFFF),
    muted = Color(0xFFE3EDF7),
    mutedForeground = Color(0xFF475569),
    border = Color(0xFFCBD9E8),
    ring = Color(0xFF0EA5E9),
    aurora = Color(0xFFF59E0B),
    auroraForeground = Color(0xFF08131F),
    sidebar = Color(0xFFE8F1FA),
    sidebarPrimary = Color(0xFF0369A1),
    destructive = Color(0xFFB91C1C),
    destructiveForeground = Color(0xFFFFFFFF),
)

/** Not an alpha: `primary @ 0.40` is §3.1's disabled control, which recession must avoid. */
private const val RECESSED_PRIMARY_MIX = 0.30f

/**
 * Mixed in sRGB, not via `lerp` (Oklab): the contrast figures are sRGB. [ground] is black under a
 * player's transport, where receding toward the light canvas would brighten the control.
 */
fun IglooColors.recessedPrimary(ground: Color = background): Color = Color(
    red = primary.red + (ground.red - primary.red) * RECESSED_PRIMARY_MIX,
    green = primary.green + (ground.green - primary.green) * RECESSED_PRIMARY_MIX,
    blue = primary.blue + (ground.blue - primary.blue) * RECESSED_PRIMARY_MIX,
)

/** Picked by measured contrast to hold §12's 4.5:1 in both themes. */
fun IglooColors.recessedPrimaryContent(ground: Color = background): Color {
    val fill = recessedPrimary(ground)
    return if (contrastRatio(primaryForeground, fill) >= contrastRatio(foreground, fill)) {
        primaryForeground
    } else {
        foreground
    }
}

internal fun contrastRatio(a: Color, b: Color): Float {
    val first = a.luminance()
    val second = b.luminance()
    val lighter = maxOf(first, second)
    val darker = minOf(first, second)
    return (lighter + 0.05f) / (darker + 0.05f)
}

/** §6.1: `card @ 0.72`. */
private const val FOCUS_FILL_ALPHA = 0.72f

/**
 * Composited rather than translucent: the glow's shadow draws under the layer and shows through a
 * translucent fill as bands (§6.1). The §3.2 over-media ground stays translucent.
 */
fun IglooColors.focusFill(ground: Color = background): Color =
    card.copy(alpha = FOCUS_FILL_ALPHA).compositeOver(ground)
