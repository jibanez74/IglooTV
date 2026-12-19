package com.igloo.blindpenguincoder.feature.music

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooPosterCard
import com.igloo.blindpenguincoder.feature.shared.MediaCards

internal val musicianCards = MediaCards(
    id = MusicianCardUi::id,
    tag = { "musician_card_$it" },
) { item, onClick, modifier, width ->
    MusicianCard(item, onClick, modifier, width = width)
}

// §11.5
@Composable
fun MusicianCard(
    musician: MusicianCardUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = IglooTheme.layout.posterWidth,
) {
    IglooPosterCard(
        title = musician.name,
        subtitle = musician.countsLine,
        semanticLabel = musician.spoken,
        imageUrl = musician.thumbUrl,
        onClick = onClick,
        aspect = IglooTheme.layout.albumAspect,
        width = width,
        fallbackIcon = IglooIcons.Person,
        artworkRadius = IglooTheme.radius.pill,
        centerText = true,
        modifier = modifier,
    )
}
