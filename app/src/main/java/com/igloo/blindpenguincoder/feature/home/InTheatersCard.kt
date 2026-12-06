package com.igloo.blindpenguincoder.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.MEDIA_FALLBACK_GLYPH
import com.igloo.blindpenguincoder.core.design.MEDIA_FALLBACK_TILE
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_SECONDARY
import com.igloo.blindpenguincoder.core.design.overMedia
import com.igloo.blindpenguincoder.core.ui.ArtworkOrGlyph
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.RatingBadge
import com.igloo.blindpenguincoder.core.ui.cardWidth
import com.igloo.blindpenguincoder.core.ui.focusRing
import com.igloo.blindpenguincoder.core.ui.mediaCardInteraction
import com.igloo.blindpenguincoder.core.ui.mediaSectionDescription
import com.igloo.blindpenguincoder.core.ui.ratingBadgeSpec
import com.igloo.blindpenguincoder.core.ui.spoken

/**
 * §11.3.2. Nothing on the card shifts with the theme (§3.2), so with no poster the scrim and
 * white text over the fixed missing-media tile read the same in light too.
 */
@Composable
fun InTheatersCard(
    movie: HomeTheaterMovie,
    aspect: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val ratingBadge = movie.rating?.let { ratingBadgeSpec(it) }
    val spokenDescription = mediaSectionDescription(
        listOfNotNull(movie.title, movie.year, ratingBadge?.spoken()).joinToString(", "),
    )

    Box(
        modifier = modifier
            .cardWidth(IglooTheme.layout.posterWidth)
            .aspectRatio(aspect)
            .mediaCardInteraction(
                onFocusChanged = { focused = it },
                onClick = onClick,
                description = spokenDescription,
                actionLabel = "Open ${movie.title}",
            )
            // focusRing owns the clip, so nothing here may clip over the tile.
            .focusRing(
                focused = focused,
                radius = IglooTheme.radius.lg,
                fill = MEDIA_FALLBACK_TILE,
            ),
        contentAlignment = Alignment.Center,
    ) {
        ArtworkOrGlyph(
            imageUrl = movie.posterUrl,
            fallbackIcon = IglooIcons.Movies,
            fallbackTint = MEDIA_FALLBACK_GLYPH,
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.38f)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.5f to Color.Black.copy(alpha = 0.50f),
                        1f to Color.Black.copy(alpha = 0.90f),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(IglooTheme.spacing.sm),
        ) {
            IglooText(
                text = movie.title,
                style = IglooTheme.typography.bodyMedium.overMedia(true),
                color = Color.White,
                maxLines = 2,
            )
            if (movie.year != null) {
                IglooText(
                    text = movie.year,
                    style = IglooTheme.typography.label.overMedia(true),
                    color = OVER_MEDIA_SECONDARY,
                    maxLines = 1,
                )
            }
        }

        if (ratingBadge != null) {
            RatingBadge(
                spec = ratingBadge,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(IglooTheme.spacing.sm),
            )
        }
    }
}
