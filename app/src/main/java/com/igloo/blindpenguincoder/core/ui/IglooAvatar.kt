package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import com.igloo.blindpenguincoder.core.design.IglooTheme

/**
 * §11.1.1. The absolute-URL check is a backstop against an unresolved path reaching Coil, and a
 * picture that fails to load gives way to the initial. No content description: the containing
 * labelled node announces identity.
 */
@Composable
fun IglooAvatar(
    name: String,
    avatarUrl: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = IglooTheme.typography.titleLarge,
) {
    val colors = IglooTheme.colors
    val frame = modifier
        .size(size)
        .clip(CircleShape)
    val url = avatarUrl?.takeIf {
        it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
    }
    var failed by remember(url) { mutableStateOf(false) }
    if (url != null && !failed) {
        AsyncImage(
            model = url,
            contentDescription = null,
            modifier = frame.background(colors.muted),
            onError = { failed = true },
        )
    } else {
        Box(
            modifier = frame.background(colors.primary),
            contentAlignment = Alignment.Center,
        ) {
            IglooText(
                text = name.take(1).uppercase(),
                style = textStyle,
                color = colors.primaryForeground,
            )
        }
    }
}
