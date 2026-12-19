package com.igloo.blindpenguincoder.feature.music

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooPosterCard
import com.igloo.blindpenguincoder.feature.shared.MediaCards

internal val albumCards = MediaCards(
    id = AlbumCardUi::id,
    tag = { "album_card_$it" },
) { item, onClick, modifier, width ->
    AlbumCard(item, onClick, modifier, width = width)
}

// [width] is [Dp.Unspecified] in a grid cell, which is already sized.
@Composable
fun AlbumCard(
    album: AlbumCardUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    aspect: Float = IglooTheme.layout.albumAspect,
    width: Dp = IglooTheme.layout.posterWidth,
) {
    IglooPosterCard(
        title = album.title,
        subtitle = album.subtitle,
        imageUrl = album.coverUrl,
        onClick = onClick,
        aspect = aspect,
        width = width,
        fallbackIcon = IglooIcons.Music,
        modifier = modifier,
    )
}
