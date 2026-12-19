package com.igloo.blindpenguincoder.core.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.igloo.blindpenguincoder.core.design.IglooDarkColors
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.LocalIglooReducedMotion
import com.igloo.blindpenguincoder.spokenFeedbackEnabled
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Asserts pixels, not semantics: `assertIsFocused()` passes on a ring drawn invisibly over a fill
// of the same colour (`ring == primary` in the dark palette).
@RunWith(AndroidJUnit4::class)
class FocusTreatmentTest {

    @get:Rule
    val composeRule = createComposeRule(tvTestConfig)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val density = context.resources.displayMetrics.density

    // TalkBack's focus rectangle covers the ring. Checks spokenFeedbackEnabled, not isEnabled:
    // UiAutomation counts as an a11y service, so isEnabled skipped these in every full run.
    @Before
    fun skipWhileAnAccessibilityServiceIsDrawingItsOwnFocusIndicator() {
        assumeFalse(
            "a screen reader is active and draws its own focus indicator over the " +
                "treatment under test; disable TalkBack to run these",
            spokenFeedbackEnabled(),
        )
    }

    @Test
    fun focusVisiblyChangesAPrimaryButton() {
        val (unfocused, focused) = captureBothStates(IglooButtonVariant.Primary)
        assertDiffers("Primary", unfocused, focused)
    }

    @Test
    fun focusVisiblyChangesAGhostButton() {
        val (unfocused, focused) = captureBothStates(IglooButtonVariant.Ghost)
        assertDiffers("Ghost", unfocused, focused)
    }

    // `ring == primary` here, so the trace inward must go bright, dark, bright (ring, separation,
    // fill). "A dark pixel near the edge" would pass on the glow's falloff alone.
    @Test
    fun aFocusedPrimaryButtonIsOutlinedAgainstItsOwnFill() {
        val (_, focused) = captureBothStates(IglooButtonVariant.Primary)

        val glacier = IglooDarkColors.primary.toArgbLuminance()
        // Matches ring and fill alike; the test looks for the seam between the two.
        val isGlacier =
            { x: Int, y: Int -> contrastRatio(luminance(focused.getPixel(x, y)), glacier) < 1.1 }

        // Located from pixels: the scale and glow draw outside the node bounds.
        var top = -1
        var bottom = -1
        for (y in 0 until focused.height) {
            if ((0 until focused.width).any { isGlacier(it, y) }) {
                if (top < 0) top = y
                bottom = y
            }
        }
        assertTrue("no glacier pixels found anywhere in the capture", top >= 0)

        val row = (top + bottom) / 2
        val outerEdge = (0 until focused.width).first { isGlacier(it, row) }

        val band = (12 * density).toInt()
        val inward = (outerEdge until minOf(outerEdge + band, focused.width))
            .map { luminance(focused.getPixel(it, row)) }
        val dip = inward.indexOfFirst { contrastRatio(it, glacier) >= 3.0 }

        assertTrue(
            "the focused Primary button is not outlined: reading inward from its outer glacier " +
                "edge the trace never darkens by 3:1, so the ring and the interior read as one " +
                "solid block. Ring and fill are both `#38BDF8` in the dark palette — something " +
                "has to separate them. Contrast-vs-glacier inward: " +
                inward.joinToString(" ") { "%.2f".format(contrastRatio(it, glacier)) },
            dip >= 0,
        )
        assertTrue(
            "found a dark band but no glacier beyond it — that is the button's outer edge " +
                "against the canvas, not a ring separated from its fill",
            inward.drop(dip).any { contrastRatio(it, glacier) < 1.5 },
        )
    }

    @Test
    fun focusedOpaqueCircularContentShowsRingSeparatorAndAvatarInOrder() {
        val focused = captureRingProbe(focused = true, radius = { IglooTheme.radius.pill }) {
            Box(Modifier.size(PROBE_SIZE).background(OPAQUE_AVATAR, CircleShape))
        }
        val row = focused.height / 2
        val glacier = IglooDarkColors.ring.toArgbLuminance()
        val avatar = OPAQUE_AVATAR.toArgbLuminance()
        val inward = (0 until focused.width).map { luminance(focused.getPixel(it, row)) }

        val ring = inward.indexOfFirst { contrastRatio(it, glacier) < 1.2 }
        assertTrue("the opaque avatar covered every solid ring pixel", ring >= 0)

        val separator = inward.indexOfFirstAfter(ring) {
            contrastRatio(it, glacier) >= 3.0 && contrastRatio(it, avatar) >= 3.0
        }
        assertTrue(
            "the focused ring runs directly into opaque avatar content; no real separator was " +
                "visible. Luminance inward: ${inward.traceFrom(ring)}",
            separator > ring,
        )

        val content = inward.indexOfFirstAfter(separator) { contrastRatio(it, avatar) < 1.2 }
        assertTrue(
            "ring and separator were visible, but opaque avatar content did not follow them. " +
                "Luminance inward: ${inward.traceFrom(ring)}",
            content > separator,
        )
    }

    // §6.1: focusRing owns the clip at rest too. With it, the pixel just inside the top-left
    // bounds lies outside the corner arc and reads as canvas.
    @Test
    fun restingContentIsClippedToTheCornerRadius() {
        val resting = captureRingProbe(focused = false, radius = { PROBE_RADIUS }) {
            // Unclipped on purpose: the modifier must mask it.
            Box(Modifier.size(PROBE_SIZE).background(OPAQUE_AVATAR))
        }

        val inset = (PROBE_PADDING_DP * density).toInt() + 2
        val corner = luminance(resting.getPixel(inset, inset))
        assertTrue(
            "the resting control drew its content into the corner, so it is square at rest and " +
                "rounds only on focus. Corner luminance ${"%.3f".format(corner)} vs content " +
                "${"%.3f".format(OPAQUE_AVATAR.toArgbLuminance())}",
            contrastRatio(corner, OPAQUE_AVATAR.toArgbLuminance()) >= 3.0,
        )
    }

    // Below twice the unscaled gap the inset rect inverts, and clipping to it erases the content
    // silently. The 3dp ring covers the whole control here, so only the ring can be asserted.
    @Test
    fun aFocusedControlTooSmallForTheGapStillDrawsItsTreatment() {
        val focused = captureRingProbe(
            focused = true,
            radius = { 2.dp },
            size = TINY_PROBE_SIZE,
        ) {
            Box(Modifier.size(TINY_PROBE_SIZE).background(OPAQUE_AVATAR))
        }

        val glacier = IglooDarkColors.ring.toArgbLuminance()
        val ringPixels = (0 until focused.width).sumOf { x ->
            (0 until focused.height).count { y ->
                contrastRatio(luminance(focused.getPixel(x, y)), glacier) < 1.2
            }
        }
        assertTrue(
            "a ${TINY_PROBE_SIZE.value.toInt()}dp focused control drew no ring at all",
            ringPixels > 0,
        )
    }

    @Test
    fun theRestingBorderTurnsDestructiveOnError() {
        // The rule allows a single setContent, so the second capture flips state instead.
        val hasError = mutableStateOf(false)
        composeRule.setContent {
            RingProbe(focused = false, radius = PROBE_RADIUS, hasError = hasError.value) {
                Box(Modifier.size(PROBE_SIZE))
            }
        }
        composeRule.waitForIdle()
        val plain = composeRule.onRoot().captureToImage().asAndroidBitmap()

        composeRule.runOnUiThread { hasError.value = true }
        composeRule.waitForIdle()
        val errored = composeRule.onRoot().captureToImage().asAndroidBitmap()

        assertDestructiveHairline("hasError", plain, errored)
    }

    // §9.1
    @Test
    fun anOutlineDestructiveButtonRestsOnTheDestructiveHairline() {
        val variant = mutableStateOf(IglooButtonVariant.Ghost)
        composeRule.setContent { Probe(variant.value, remember { FocusRequester() }) }
        composeRule.waitForIdle()
        val ghost = composeRule.onRoot().captureToImage().asAndroidBitmap()

        composeRule.runOnUiThread { variant.value = IglooButtonVariant.OutlineDestructive }
        composeRule.waitForIdle()
        val outline = composeRule.onRoot().captureToImage().asAndroidBitmap()

        // The red label would match too; the hairline is the button's own left edge.
        val edge = assertDestructiveHairline("OutlineDestructive", ghost, outline)
        val buttonLeft = with(composeRule.density) { PROBE_PADDING_DP.dp.roundToPx() }
        assertTrue(
            "the first difference is at x=$edge, not on the button's edge at x=$buttonLeft",
            edge in buttonLeft - 1..buttonLeft + HAIRLINE_SCAN_PX,
        )
    }

    // Redness, not luminance: `destructive` and `border` differ mostly in hue. The reddest of the
    // first few differing pixels is read, since the first can be a faint antialiased edge.
    private fun assertDestructiveHairline(case: String, plain: Bitmap, destructive: Bitmap): Int {
        val row = plain.height / 2
        val edge = (0 until plain.width).firstOrNull { x ->
            plain.getPixel(x, row) != destructive.getPixel(x, row)
        }
        assertTrue("$case: the resting border looks identical with and without it", edge != null)

        val redness = (edge!! until minOf(edge + HAIRLINE_SCAN_PX, plain.width)).maxOf { x ->
            val pixel = destructive.getPixel(x, row)
            ((pixel shr 16) and 0xFF) - (pixel and 0xFF)
        }
        assertTrue(
            "$case: the border differs from the plain one but is not the destructive red " +
                "(red - blue = $redness); `border` is a blue slate and `destructive` is not",
            redness > 0,
        )
        return edge
    }

    @Test
    fun optingOutOfTheFocusScaleKeepsTheControlTheSameSize() {
        val scaleOnFocus = mutableStateOf(true)
        composeRule.setContent {
            RingProbe(
                focused = true,
                radius = PROBE_RADIUS,
                fill = OPAQUE_AVATAR,
                scaleOnFocus = scaleOnFocus.value,
                content = {},
            )
        }
        composeRule.waitForIdle()
        val scaled = opaqueContentWidth()

        composeRule.runOnUiThread { scaleOnFocus.value = false }
        composeRule.waitForIdle()
        val unscaled = opaqueContentWidth()

        assertTrue(
            "scaleOnFocus = true did not widen the control on focus ($scaled px against " +
                "$unscaled px), so this test cannot tell the two apart and proves nothing " +
                "about the opt-out",
            scaled > unscaled,
        )
        assertTrue(
            "scaleOnFocus = false still scaled the control on focus: $unscaled px against a " +
                "resting ${(PROBE_SIZE.value * density).toInt()} px",
            unscaled <= (PROBE_SIZE.value * density).toInt() + 2,
        )
    }

    // Proved against the bordered probe first, or the bare assertion would be vacuous.
    @Test
    fun optingOutOfTheRestingBorderLeavesTheRestingControlBare() {
        val restBorder = mutableStateOf(true)
        composeRule.setContent {
            RingProbe(
                focused = false,
                radius = PROBE_RADIUS,
                restBorder = restBorder.value,
                content = {},
            )
        }
        composeRule.waitForIdle()
        val bordered = composeRule.onRoot().captureToImage().asAndroidBitmap()
        assertTrue(
            "the resting border did not reach a pixel on the bordered probe, so this test " +
                "cannot tell the opt-out apart from it",
            paintsOverTheCanvas(bordered),
        )

        composeRule.runOnUiThread { restBorder.value = false }
        composeRule.waitForIdle()
        val bare = composeRule.onRoot().captureToImage().asAndroidBitmap()
        assertTrue(
            "restBorder = false still painted over the canvas at rest",
            !paintsOverTheCanvas(bare),
        )
    }

    private fun paintsOverTheCanvas(capture: Bitmap): Boolean {
        val canvas = IglooDarkColors.background.toArgbLuminance()
        for (y in 0 until capture.height) {
            for (x in 0 until capture.width) {
                if (contrastRatio(luminance(capture.getPixel(x, y)), canvas) > 1.1) return true
            }
        }
        return false
    }

    // `radius.pill` is 999dp clamped to half the short side; only a non-square control tells a
    // clamped radius from an unclamped one.
    @Test
    fun aPillRadiusOnANonSquareControlClampsToTheShortSide() {
        val resting = captureRingProbe(
            focused = false,
            radius = { IglooTheme.radius.pill },
            size = PROBE_SIZE,
            width = PROBE_SIZE * 2,
        ) {
            Box(Modifier.size(width = PROBE_SIZE * 2, height = PROBE_SIZE).background(OPAQUE_AVATAR))
        }

        val pad = (PROBE_PADDING_DP * density).toInt()
        val corner = luminance(resting.getPixel(pad + 2, pad + 2))
        assertTrue(
            "a pill-radius control that is twice as wide as it is tall drew content into its " +
                "corner, so the radius did not resolve to the half-height it stands for",
            contrastRatio(corner, OPAQUE_AVATAR.toArgbLuminance()) >= 3.0,
        )
    }

    @Test
    fun theTreatmentIsVisibleInTheLightPaletteToo() {
        val (unfocused, focused) = captureBothStates(IglooButtonVariant.Primary, darkTheme = false)
        assertDiffers("Primary (light)", unfocused, focused)
    }

    // Not a bare `!=`: a glow alone measures ~1.5:1 against the canvas, invisible at ten feet.
    private fun assertDiffers(case: String, unfocused: Bitmap, focused: Bitmap) {
        var changed = 0
        var peak = 1.0
        for (y in 0 until minOf(unfocused.height, focused.height)) {
            for (x in 0 until minOf(unfocused.width, focused.width)) {
                val a = luminance(unfocused.getPixel(x, y))
                val b = luminance(focused.getPixel(x, y))
                val ratio = contrastRatio(a, b)
                if (ratio >= 1.5) changed++
                if (ratio > peak) peak = ratio
            }
        }
        val total = unfocused.width * unfocused.height
        assertTrue(
            "$case: focus changed no pixel by a visible amount (peak ${"%.2f".format(peak)}:1)",
            peak >= 3.0,
        )
        assertTrue(
            "$case: focus changed only $changed of $total pixels; the treatment is too faint " +
                "to find at TV viewing distance",
            changed >= total / 100,
        )
    }

    /** [radius] is a lambda because the radii are theme tokens, readable only in composition. */
    private fun captureRingProbe(
        focused: Boolean,
        radius: @Composable () -> Dp,
        hasError: Boolean = false,
        size: Dp = PROBE_SIZE,
        width: Dp = size,
        content: @Composable () -> Unit,
    ): Bitmap {
        composeRule.setContent {
            RingProbe(
                focused = focused,
                radius = radius(),
                hasError = hasError,
                size = size,
                width = width,
                content = content,
            )
        }
        composeRule.waitForIdle()
        return composeRule.onRoot().captureToImage().asAndroidBitmap()
    }

    @Composable
    private fun RingProbe(
        focused: Boolean,
        radius: Dp,
        hasError: Boolean = false,
        fill: Color = Color.Transparent,
        scaleOnFocus: Boolean = true,
        restBorder: Boolean = true,
        size: Dp = PROBE_SIZE,
        width: Dp = size,
        content: @Composable () -> Unit,
    ) {
        IglooTheme {
            CompositionLocalProvider(LocalIglooReducedMotion provides true) {
                Box(
                    Modifier
                        .background(IglooTheme.colors.background)
                        .padding(PROBE_PADDING_DP.dp),
                ) {
                    Box(
                        Modifier
                            .size(width = width, height = size)
                            .focusRing(
                                focused = focused,
                                radius = radius,
                                fill = fill,
                                hasError = hasError,
                                scaleOnFocus = scaleOnFocus,
                                restBorder = restBorder,
                            ),
                    ) {
                        content()
                    }
                }
            }
        }
    }

    private fun opaqueContentWidth(): Int {
        val capture = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val content = OPAQUE_AVATAR.toArgbLuminance()
        val row = capture.height / 2
        val hits = (0 until capture.width).filter {
            contrastRatio(luminance(capture.getPixel(it, row)), content) < 1.2
        }
        return if (hits.isEmpty()) 0 else hits.last() - hits.first() + 1
    }

    private fun captureBothStates(
        variant: IglooButtonVariant,
        darkTheme: Boolean = true,
    ): Pair<Bitmap, Bitmap> {
        val focusRequester = FocusRequester()
        composeRule.setContent { Probe(variant, focusRequester, darkTheme) }

        composeRule.waitForIdle()
        val unfocused = composeRule.onRoot().captureToImage().asAndroidBitmap()

        composeRule.runOnUiThread { focusRequester.requestFocus() }
        composeRule.waitForIdle()
        val focused = composeRule.onRoot().captureToImage().asAndroidBitmap()

        return unfocused to focused
    }

    @Composable
    private fun Probe(
        variant: IglooButtonVariant,
        focusRequester: FocusRequester,
        darkTheme: Boolean = true,
    ) {
        IglooTheme(darkTheme = darkTheme) {
            // Reduced motion pinned so captures land at an endpoint; provided inside the theme,
            // whose own system-scale value would otherwise win.
            CompositionLocalProvider(LocalIglooReducedMotion provides true) {
                Box(
                    Modifier
                        .background(IglooTheme.colors.background)
                        .padding(PROBE_PADDING_DP.dp),
                ) {
                    IglooButton(
                        text = "Connect",
                        onClick = {},
                        variant = variant,
                        modifier = Modifier
                            .width(240.dp)
                            .focusRequester(focusRequester),
                    )
                }
            }
        }
    }

    private fun androidx.compose.ui.graphics.Color.toArgbLuminance(): Double =
        channelLuminance(red.toDouble(), green.toDouble(), blue.toDouble())

    private fun luminance(pixel: Int): Double = channelLuminance(
        ((pixel shr 16) and 0xFF) / 255.0,
        ((pixel shr 8) and 0xFF) / 255.0,
        (pixel and 0xFF) / 255.0,
    )

    private fun channelLuminance(r: Double, g: Double, b: Double): Double =
        0.2126 * linear(r) + 0.7152 * linear(g) + 0.0722 * linear(b)

    private fun linear(c: Double): Double =
        if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)

    private fun contrastRatio(a: Double, b: Double): Double {
        val hi = maxOf(a, b)
        val lo = minOf(a, b)
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun List<Double>.indexOfFirstAfter(index: Int, predicate: (Double) -> Boolean): Int {
        val offset = drop(index + 1).indexOfFirst(predicate)
        return if (offset < 0) -1 else index + 1 + offset
    }

    private fun List<Double>.traceFrom(index: Int): String =
        drop(index.coerceAtLeast(0)).take((12 * density).toInt())
            .joinToString(" ") { "%.3f".format(it) }

    private companion object {
        val OPAQUE_AVATAR = Color.White
        val PROBE_SIZE = 96.dp
        val PROBE_RADIUS = 24.dp

        /** Room for the scale and the glow to land clear of the probe. */
        const val PROBE_PADDING_DP = 24

        const val HAIRLINE_SCAN_PX = 3

        /** Narrower than twice the unscaled `ringWidth + restWidth` gap. */
        val TINY_PROBE_SIZE = 6.dp
    }
}
