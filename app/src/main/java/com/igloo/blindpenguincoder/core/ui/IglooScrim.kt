package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import com.igloo.blindpenguincoder.core.design.IglooTheme

/**
 * Only one renders at a time: two composite to 0.84, which §3.1 does not authorize. Paint only, so
 * it never intercepts the d-pad or reaches TalkBack.
 */
@Composable
fun IglooScrim(
    modifier: Modifier = Modifier,
    alpha: Float = SCRIM_ALPHA,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable () -> Unit = {},
) {
    IglooScrim(alpha = { alpha }, modifier = modifier, contentAlignment = contentAlignment, content = content)
}

@Composable
internal fun IglooScrim(
    alpha: () -> Float,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable () -> Unit = {},
) {
    val scrim = IglooTheme.colors.background
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                val opacity = alpha()
                if (opacity > 0f) drawRect(scrim.copy(alpha = opacity))
            },
        contentAlignment = contentAlignment,
    ) {
        content()
    }
}

/** §3.1. */
const val SCRIM_ALPHA = 0.60f
