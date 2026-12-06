package com.igloo.blindpenguincoder.core.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooMotion
import com.igloo.blindpenguincoder.core.design.iglooTween
import com.igloo.blindpenguincoder.core.design.scaled

private val RISE = 12.dp

/**
 * §7.2: draw phase only, since `offset` would drag the focus rect. Give the element already holding
 * focus index 0, so its ring is never invisible during the stagger.
 */
@Composable
fun Modifier.iglooEnterStagger(entered: Boolean, index: Int): Modifier {
    val progress by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = iglooTween(
            durationMillis = IglooMotion.PAGE_MS,
            delayMillis = index * IglooMotion.STAGGER_MS,
        ),
        label = "iglooEnter$index",
    )
    val rise = with(LocalDensity.current) { RISE.scaled().toPx() }
    return graphicsLayer {
        alpha = progress
        translationY = (1f - progress) * rise
    }
}
