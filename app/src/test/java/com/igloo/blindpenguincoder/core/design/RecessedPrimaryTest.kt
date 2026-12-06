package com.igloo.blindpenguincoder.core.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Neither failure shows in a screenshot: drifting into the disabled look, and losing the label. */
class RecessedPrimaryTest {

    private fun contrast(a: Color, b: Color): Float {
        val lighter = maxOf(a.luminance(), b.luminance())
        val darker = minOf(a.luminance(), b.luminance())
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    @Test
    fun `the recessed fill is the documented sRGB mix of primary and the canvas`() {
        assertEquals(0xFF2A8AB8.toInt(), IglooDarkColors.recessedPrimary().toArgb())
        assertEquals(0xFF4B94BC.toInt(), IglooLightColors.recessedPrimary().toArgb())
    }

    @Test
    fun `the recessed fill is opaque`() {
        assertEquals(1f, IglooDarkColors.recessedPrimary().alpha, 0f)
        assertEquals(1f, IglooLightColors.recessedPrimary().alpha, 0f)
    }

    @Test
    fun `recession never reaches the disabled control`() {
        // `primary @ 0.40` is §3.1's disabled alpha; recessing that far would read as unpressable.
        listOf(IglooDarkColors, IglooLightColors).forEach { colors ->
            val disabled = colors.primary.copy(alpha = 0.4f).compositeOverOpaque(colors.background)
            assertNotEquals(disabled.toArgb(), colors.recessedPrimary().toArgb())
            assertTrue(
                "recessed must stay nearer primary than the disabled composite",
                contrast(colors.recessedPrimary(), colors.primary) <
                    contrast(disabled, colors.primary),
            )
        }
    }

    @Test
    fun `the recessed label clears the control-label contrast bar in both themes`() {
        // §12: 4.5:1 for a non-body pair. In light, recession lightens the fill under a white
        // label,
        // hence picking the label by contrast.
        listOf(IglooDarkColors, IglooLightColors).forEach { colors ->
            val ratio = contrast(colors.recessedPrimaryContent(), colors.recessedPrimary())
            assertTrue("label contrast was $ratio", ratio >= 4.5f)
        }
    }

    @Test
    fun `over a player's black ground recession darkens in both themes`() {
        listOf(IglooDarkColors, IglooLightColors).forEach { colors ->
            val recessed = colors.recessedPrimary(ground = Color.Black)
            assertTrue(recessed.luminance() < colors.primary.luminance())
            assertTrue(contrast(recessed, colors.primary) >= 1.5f)
            // The label there is a glyph: the 3:1 bar for a graphic, not a text label's 4.5.
            val glyph = colors.recessedPrimaryContent(ground = Color.Black)
            assertTrue(contrast(glyph, recessed) >= 3f)
        }
    }

    @Test
    fun `dark keeps its paired label and light switches to foreground`() {
        assertEquals(IglooDarkColors.primaryForeground, IglooDarkColors.recessedPrimaryContent())
        assertEquals(IglooLightColors.foreground, IglooLightColors.recessedPrimaryContent())
    }

    @Test
    fun `recession is visible against the resting fill`() {
        listOf(IglooDarkColors, IglooLightColors).forEach { colors ->
            assertTrue(contrast(colors.recessedPrimary(), colors.primary) >= 1.5f)
        }
    }

    private fun Color.compositeOverOpaque(background: Color) = Color(
        red = red * alpha + background.red * (1f - alpha),
        green = green * alpha + background.green * (1f - alpha),
        blue = blue * alpha + background.blue * (1f - alpha),
    )
}
