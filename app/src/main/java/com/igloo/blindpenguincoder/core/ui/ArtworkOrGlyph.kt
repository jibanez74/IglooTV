package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.igloo.blindpenguincoder.core.design.IglooTheme

/** Over-media text colours apply only while art is under them (§3.2), not while it loads. */
@Stable
internal class ArtworkState(val imageUrl: String?) {
    var loaded by mutableStateOf(false)
    var failed by mutableStateOf(false)
    val showsArtwork: Boolean get() = imageUrl != null && !failed

    fun onPainterState(painter: AsyncImagePainter.State) {
        when (painter) {
            is AsyncImagePainter.State.Success -> loaded = true
            is AsyncImagePainter.State.Error -> failed = true
            else -> Unit
        }
    }
}

@Composable
internal fun rememberArtworkState(imageUrl: String?): ArtworkState =
    remember(imageUrl) { ArtworkState(imageUrl) }

/** Decorative: the text beside it says everything. */
@Composable
internal fun ArtworkOrGlyph(
    imageUrl: String?,
    fallbackIcon: ImageVector,
    fallbackTint: Color = IglooTheme.colors.mutedForeground,
    state: ArtworkState = rememberArtworkState(imageUrl),
) {
    if (state.showsArtwork) {
        ArtworkImage(state, Modifier.fillMaxSize())
    } else {
        IglooGlyph(icon = fallbackIcon, tint = fallbackTint, size = IglooTheme.icons.lg)
    }
}

@Composable
internal fun ArtworkImage(state: ArtworkState, modifier: Modifier = Modifier) {
    AsyncImage(
        model = state.imageUrl,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        onState = state::onPainterState,
        modifier = modifier,
    )
}
