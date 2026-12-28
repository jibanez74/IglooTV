package com.igloo.blindpenguincoder.feature.shared

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.test.FakeImageLoaderEngine
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** §11.4.1: over media a hero is the dark one in both themes, all but the gap under its text. */
@OptIn(DelicateCoilApi::class)
@RunWith(AndroidJUnit4::class)
class DetailsHeroPaletteTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var darkTheme by mutableStateOf(true)

    @Before
    fun serveWhiteArt() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = FakeImageLoaderEngine.Builder().default(ColorImage(AndroidColor.WHITE)).build()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).components { add(engine) }.build())
    }

    @After
    fun resetImageLoader() {
        SingletonImageLoader.reset()
    }

    @Test
    fun aBackdropHeroReadsAlikeInBothThemes() = assertAlikeInBothThemes { VideoHero(backdropUrl = ART) }

    @Test
    fun aBlurredPosterHeroReadsAlikeInBothThemes() = assertAlikeInBothThemes { VideoHero(posterUrl = ART) }

    @Test
    fun aMissingPictureHeroReadsAlikeInBothThemes() = assertAlikeInBothThemes(whiteArt = false) { VideoHero() }

    @Test
    fun aDecodedMusicHeroReadsAlikeInBothThemes() = assertAlikeInBothThemes {
        DetailsHero(imageUrl = ART, backdropTag = "details_backdrop") { overMedia -> HeroText(overMedia) }
    }

    private fun assertAlikeInBothThemes(whiteArt: Boolean = true, hero: @Composable () -> Unit) {
        var textGap = 0
        composeRule.setContent {
            IglooTheme(darkTheme = darkTheme) {
                textGap = with(LocalDensity.current) { IglooTheme.spacing.lg.roundToPx() }
                Box(Modifier.background(IglooTheme.colors.background)) { hero() }
            }
        }
        if (whiteArt) {
            // The side scrim ends before the right edge, so the art shows bare there.
            composeRule.waitUntil(timeoutMillis = 5_000) {
                capture().run { AndroidColor.luminance(getPixel(width - 1, 0)) } > 0.8f
            }
        }
        val dark = capture()
        darkTheme = false
        val light = capture()

        val differing = (0 until dark.height - textGap).sumOf { y ->
            (0 until dark.width).count { x -> dark.getPixel(x, y) != light.getPixel(x, y) }
        }
        assertEquals("pixels that differ above the gap", 0, differing)
        assertTrue(
            "the hero still ends in the page's light canvas",
            AndroidColor.luminance(light.getPixel(0, light.height - 1)) > 0.8f,
        )
    }

    private fun capture(): Bitmap {
        composeRule.waitForIdle()
        return composeRule.onNodeWithTag("details_hero").captureToImage().asAndroidBitmap()
            .copy(Bitmap.Config.ARGB_8888, false)
    }

    @Composable
    private fun VideoHero(backdropUrl: String? = null, posterUrl: String? = null) {
        VideoDetailsHero(
            backdropUrl = backdropUrl,
            posterUrl = posterUrl,
            fallbackIcon = IglooIcons.Movies,
            playbackNotice = "Playback stopped",
            progressSyncError = "Couldn't save your place",
            onRetryProgressSync = {},
            retry = SectionFocus(entry = remember { FocusRequester() }, up = null, down = null),
            onProgressRetryFocusChanged = {},
        ) { overMedia -> HeroLines(overMedia) }
    }

    @Composable
    private fun BoxScope.HeroText(overMedia: Boolean) {
        Column(Modifier.heroHeaderModifier(this)) { HeroLines(overMedia) }
    }

    @Composable
    private fun HeroLines(overMedia: Boolean) {
        HeroTitle("Heat", overMedia)
        HeroMetadataRow(null, listOf("R"), "2h 50m", overMedia)
        HeroGenresLine("Crime · Drama", overMedia)
        ResumeProgress(ProgressUi(0.25f, "2h 20m left", "Resume"), overMedia)
    }

    private companion object {
        const val ART = "https://igloo.test/white.jpg"
    }
}
