package com.igloo.blindpenguincoder.core.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins §3's stated ratios; the figures are the web client's own (`contrast.test.ts`). */
class IglooColorsContrastTest {

    private val themes = listOf("dark" to IglooDarkColors, "light" to IglooLightColors)

    @Test
    fun `a border is a quiet line against the canvas and against a card`() {
        // Below 1.2:1 the hairline is gone; above 1.55:1 it is a hard outline that outranks what
        // it surrounds. Both ends are pinned so an edit can neither erase it nor bring that back.
        themes.forEach { (name, colors) ->
            listOf("background" to colors.background, "card" to colors.card).forEach { (on, ground) ->
                val ratio = contrastRatio(colors.border, ground)
                assertTrue("$name border on $on was $ratio", ratio in 1.2f..1.55f)
            }
        }
    }

    @Test
    fun `an OutlineDestructive label reads on the canvas and on its focus fill`() {
        themes.forEach { (name, colors) ->
            listOf(colors.background, colors.focusFill()).forEach { ground ->
                val ratio = contrastRatio(colors.destructive, ground)
                assertTrue("$name destructive label was $ratio", ratio >= 4.5f)
            }
        }
    }

    @Test
    fun `the over-media destructive label reads on its ground wherever a hero puts it`() {
        // A hero puts it over art under the scrim's far stop at the lightest and black art at the
        // darkest; the bare canvases are pinned as a margin.
        val underControl = themes.map { (_, colors) -> colors.background } +
            Color.Black.copy(alpha = 0.55f).compositeOver(Color.White) +
            Color.Black
        underControl.forEach { behind ->
            val ground = OVER_MEDIA_DESTRUCTIVE_FILL.compositeOver(behind)
            val ratio = contrastRatio(OVER_MEDIA_DESTRUCTIVE, ground)
            assertTrue("over-media destructive label was $ratio over $behind", ratio >= 4.5f)
        }
    }

    @Test
    fun `a details hero's lower lines read over white art down to the end of its text`() {
        // Where the side scrim is weakest under the text. From the genres line down; the lines
        // above it stand on the scrim alone.
        val art = Color.Black.copy(alpha = 0.55f).compositeOver(Color.White)
        listOf(0.6f, 0.7f, 0.8f, 0.9f).forEach { depth ->
            val fade = (depth - DETAILS_FADE_START) / (1f - DETAILS_FADE_START)
            val ground = IglooDarkColors.background.copy(alpha = fade).compositeOver(art)
            listOf(Color.White, OVER_MEDIA_SECONDARY, OVER_MEDIA_TERTIARY).forEach { text ->
                val ratio = contrastRatio(text.compositeOver(ground), ground)
                assertTrue("$text at $depth was $ratio", ratio >= 4.5f)
            }
        }
    }

    @Test
    fun `a picture tile's words read on its band over a white picture`() {
        val band = OVER_MEDIA_TILE_BAND.compositeOver(Color.White)
        assertTrue(contrastRatio(Color.White, band) >= 7f)
        assertTrue(contrastRatio(OVER_MEDIA_SECONDARY.compositeOver(band), band) >= 4.5f)
    }

    @Test
    fun `the missing-media glyph reads on its tile`() {
        assertTrue(contrastRatio(MEDIA_FALLBACK_GLYPH, MEDIA_FALLBACK_TILE) >= 4.5f)
    }
}
