package com.igloo.blindpenguincoder.core.design

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import kotlin.math.PI
import kotlin.math.sin

/** Durations are time, not size — they never scale with [UiScale]. */
object IglooMotion {
    const val MICRO_MS = 150
    const val STANDARD_MS = 200
    const val PAGE_MS = 300

    const val STAGGER_MS = 60

    /** §7.2. */
    const val AMBIENT_MS = 24_000

    /** §11.1.-1. A hold, not an animation: reduced motion does not shorten it. */
    const val SPLASH_HOLD_MS = 900
}

object IglooEasing {
    val standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val exit = CubicBezierEasing(0.4f, 0f, 1f, 1f)
}

val LocalIglooReducedMotion = staticCompositionLocalOf { false }

/** The only animation spec feature code uses: snaps (dropping the delay) under reduced motion. */
@Composable
fun <T> iglooTween(
    durationMillis: Int,
    delayMillis: Int = 0,
    easing: Easing = IglooEasing.standard,
): FiniteAnimationSpec<T> =
    if (LocalIglooReducedMotion.current) {
        snap()
    } else {
        tween(durationMillis = durationMillis, delayMillis = delayMillis, easing = easing)
    }

/** §7.2. No exit animation, so the restored focus ring is never drawn under a fading overlay. */
@Composable
fun rememberOverlayReveal(label: String): State<Float> {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    return animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = iglooTween(IglooMotion.STANDARD_MS),
        label = label,
    )
}

/**
 * §7.2: the only way feature code may loop. Branches under reduced motion because an ignored
 * transition still requests a frame callback sixty times a second.
 */
@Composable
fun rememberAmbientProgress(): State<Float> =
    if (LocalIglooReducedMotion.current) {
        remember { mutableFloatStateOf(0f) }
    } else {
        rememberInfiniteTransition(label = "iglooAmbient").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = IglooMotion.AMBIENT_MS, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "iglooAmbientProgress",
        )
    }

/** Periodic by construction, so [RepeatMode.Restart] never jumps at the wrap. */
internal fun ambientOffset(progress: Float, phase: Float, amplitude: Float): Float =
    amplitude * sin((progress + phase) * 2f * PI.toFloat())

@Composable
internal fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    val resolver = remember(context) { context.contentResolver }
    var reduced by remember(resolver) { mutableStateOf(animatorScaleDisabled(resolver)) }

    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduced = animatorScaleDisabled(resolver)
            }
        }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        onDispose { resolver.unregisterContentObserver(observer) }
    }

    return reduced
}

private fun animatorScaleDisabled(resolver: android.content.ContentResolver): Boolean =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
