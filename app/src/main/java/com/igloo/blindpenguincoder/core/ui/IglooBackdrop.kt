package com.igloo.blindpenguincoder.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.ambientOffset

private data class BackdropAlphas(val primaryCore: Float, val auroraCore: Float)

/** §3.1. The same alpha lifts the dark canvas but drops the light one (light `primary` is navy). */
@Composable
private fun backdropAlphas(): BackdropAlphas =
    if (IglooTheme.colors.background.luminance() < 0.5f) {
        BackdropAlphas(primaryCore = 0.26f, auroraCore = 0.18f)
    } else {
        BackdropAlphas(primaryCore = 0.16f, auroraCore = 0.10f)
    }

/**
 * Outer stops fade the color's own alpha: `Color.Transparent` is transparent *black* and leaves a
 * grey halo. §7.2: pass `rememberAmbientProgress()`, or a constant `0f` state for a still one.
 */
@Composable
fun Modifier.iglooAuroraBackdrop(progress: State<Float>): Modifier {
    val colors = IglooTheme.colors
    val alphas = backdropAlphas()
    return drawWithCache {
        val glacier = Brush.radialGradient(
            colorStops = arrayOf(
                0f to colors.primary.copy(alpha = alphas.primaryCore),
                0.55f to colors.primary.copy(alpha = alphas.primaryCore * 0.38f),
                1f to colors.primary.copy(alpha = 0f),
            ),
            center = Offset(size.width * 0.22f, size.height * 0.18f),
            radius = size.maxDimension * 0.95f,
        )
        val aurora = Brush.radialGradient(
            colorStops = arrayOf(
                0f to colors.aurora.copy(alpha = alphas.auroraCore),
                0.6f to colors.aurora.copy(alpha = alphas.auroraCore * 0.35f),
                1f to colors.aurora.copy(alpha = 0f),
            ),
            center = Offset(size.width * 0.86f, size.height * 0.88f),
            radius = size.maxDimension * 0.60f,
        )
        val driftX = size.width * 0.028f
        val driftY = size.height * 0.034f

        // Oversized by the drift on every side: `translate` moves the rect, so one drawn at `size`
        // left an 18dp seam of bare background across the top on a Shield.
        val bleed = Offset(-driftX, -driftY)
        val bleedSize = Size(size.width + driftX * 2f, size.height + driftY * 2f)

        onDrawBehind {
            val t = progress.value
            drawRect(colors.background)
            translate(
                ambientOffset(t, 0f, driftX),
                ambientOffset(t, 0.25f, driftY),
            ) {
                drawRect(glacier, topLeft = bleed, size = bleedSize)
            }
            translate(
                ambientOffset(t, 0.5f, -driftX * 0.7f),
                ambientOffset(t, 0.75f, driftY * 0.8f),
            ) {
                drawRect(aurora, topLeft = bleed, size = bleedSize)
            }
        }
    }
}
