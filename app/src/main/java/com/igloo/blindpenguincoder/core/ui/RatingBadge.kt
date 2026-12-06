package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.scaled
import java.util.Locale
import kotlin.math.round

/** §3.2. */
enum class RatingTier { Strong, Fair, Weak }

data class RatingBadgeSpec(val label: String, val tier: RatingTier)

fun RatingBadgeSpec.spoken(): String = "Rated $label out of 10"

/** Null and zero both mean unrated. */
fun ratingBadgeSpecOrNull(rating: Double?): RatingBadgeSpec? =
    rating?.takeIf { it > 0 }?.let(::ratingBadgeSpec)

/** The tier is read off the rounded value, or 6.951 would paint the middle tier under "7.0". */
fun ratingBadgeSpec(rating: Double): RatingBadgeSpec {
    val rounded = round(rating * 10) / 10
    return RatingBadgeSpec(
        label = String.format(Locale.US, "%.1f", rounded),
        tier = when {
            rounded >= 7.0 -> RatingTier.Strong
            rounded >= 5.0 -> RatingTier.Fair
            else -> RatingTier.Weak
        },
    )
}

/** §3.2. */
@Composable
fun RatingBadge(
    spec: RatingBadgeSpec,
    modifier: Modifier = Modifier,
    radius: Dp = IglooTheme.radius.sm,
    verticalPadding: Dp = 2.dp.scaled(),
) {
    val colors = IglooTheme.colors
    val (background, foreground) = when (spec.tier) {
        RatingTier.Strong -> colors.aurora to colors.auroraForeground
        RatingTier.Fair -> colors.aurora.copy(alpha = 0.80f) to colors.auroraForeground
        // The web's muted tier tracks the theme, which over media is not allowed (§3.2).
        RatingTier.Weak -> Color.Black.copy(alpha = 0.60f) to Color.White
    }
    Row(
        modifier = modifier
            .background(background, RoundedCornerShape(radius))
            .padding(horizontal = IglooTheme.spacing.xs, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp.scaled()),
    ) {
        IglooGlyph(icon = IglooIcons.Star, tint = foreground, size = 10.dp.scaled())
        IglooText(
            text = spec.label,
            style = IglooTheme.typography.label,
            color = foreground,
            maxLines = 1,
        )
    }
}
