package com.igloo.blindpenguincoder.core.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import com.igloo.blindpenguincoder.core.design.IglooMotion
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.iglooTween

/**
 * §6.1. It owns the fill because it owns the clip: a shadow inside a clip is discarded, and a
 * border outside one is painted over by the fill. So callers pass their fill in and do not clip.
 */
@Composable
fun Modifier.focusRing(
    focused: Boolean,
    radius: Dp,
    fill: Color = Color.Transparent,
    hasError: Boolean = false,
    scaleOnFocus: Boolean = true,
    // False drops only the resting border, for a surface whose ground arrives with focus (§11.3.1).
    restBorder: Boolean = true,
    // Over media an OutlineDestructive hairline must not track the theme (§3.2).
    restColor: Color? = null,
): Modifier {
    val colors = IglooTheme.colors
    val focus = IglooTheme.focus

    // §7: colour lands 50ms ahead of the lift; scale and glow share one driver to stay locked.
    val transform = animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = iglooTween(IglooMotion.STANDARD_MS),
        label = "focusTransform",
    )
    val tint = animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = iglooTween(IglooMotion.MICRO_MS),
        label = "focusTint",
    )

    val peakScale = if (scaleOnFocus) focus.scale else 1f
    val restStroke = restColor ?: if (hasError) colors.destructive else colors.border
    // The layer's shape is the shadow's outline; without it the glow squares off the corners.
    val shape = remember(radius) { RoundedCornerShape(radius) }
    // Hoisted: a composable modifier factory hands drawWithCache a fresh lambda every
    // recomposition, which drops the cache.
    val contentClip = remember { Path() }

    return this
        .graphicsLayer {
            // Read inside the block so an animating focus invalidates draw only, not composition.
            val t = transform.value
            scaleX = 1f + (peakScale - 1f) * t
            scaleY = scaleX
            // Full alpha on purpose: the platform multiplies by the theme's shadow alphas, so an
            // alpha of ours lands the glow at 1.06:1. Ambient must be set: black cancels the blue.
            shadowElevation = focus.glowElevation.toPx() * t
            ambientShadowColor = colors.ring
            spotShadowColor = colors.ring
            this.shape = shape
            // Unclipped so the scale and glow can extend past the bounds.
        }
        .drawWithCache {
            val ringWidth = focus.ringWidth.toPx()
            val restWidth = focus.restWidth.toPx()
            // Clamped so radius.pill (999dp) resolves to a circle; larger is not a valid outline.
            val outerRadius = minOf(radius.toPx(), size.minDimension / 2f)
            val gap = ringWidth + restWidth
            // A control narrower than twice the gap would invert the inset rect, and clipping to
            // the empty path would erase it; it keeps the ring and drops the separator instead.
            val peakInset = if (size.minDimension > gap * 2f) gap else 0f

            onDrawWithContent content@{
                val t = tint.value
                val contentInset = peakInset * t
                drawInsetRoundRect(fill, outerRadius, contentInset)

                // Clipped at rest too: callers don't clip, so rounded controls would square off.
                val contentRadius = (outerRadius - contentInset).coerceAtLeast(0f)
                contentClip.reset()
                contentClip.addRoundRect(
                    RoundRect(
                        left = contentInset,
                        top = contentInset,
                        right = size.width - contentInset,
                        bottom = size.height - contentInset,
                        cornerRadius = CornerRadius(contentRadius, contentRadius),
                    ),
                )
                clipPath(contentClip) { this@content.drawContent() }

                // Strokes last so opaque edge-to-edge content cannot cover the ring.
                if (t > 0f) {
                    drawInsetRoundRect(
                        color = colors.ring,
                        outerRadius = outerRadius,
                        inset = ringWidth / 2f,
                        stroke = Stroke(ringWidth),
                        alpha = t,
                    )
                }
                if (restBorder && t < 1f) {
                    drawInsetRoundRect(
                        color = restStroke,
                        outerRadius = outerRadius,
                        inset = restWidth / 2f,
                        stroke = Stroke(restWidth),
                        alpha = 1f - t,
                    )
                }
            }
        }
}

private fun DrawScope.drawInsetRoundRect(
    color: Color,
    outerRadius: Float,
    inset: Float,
    stroke: Stroke? = null,
    alpha: Float = 1f,
) {
    if (color == Color.Transparent || alpha <= 0f) return
    val radius = (outerRadius - inset).coerceAtLeast(0f)
    drawRoundRect(
        color = color,
        topLeft = Offset(inset, inset),
        size = Size(size.width - inset * 2f, size.height - inset * 2f),
        cornerRadius = CornerRadius(radius, radius),
        alpha = alpha,
        style = stroke ?: Fill,
    )
}
