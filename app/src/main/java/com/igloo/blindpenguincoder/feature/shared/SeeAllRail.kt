package com.igloo.blindpenguincoder.feature.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooPosterCard
import com.igloo.blindpenguincoder.core.ui.IglooRailState

internal sealed interface RailEntry<out T> {
    val key: Long

    data class Item<T>(val item: T, override val key: Long) : RailEntry<T>

    data object SeeAll : RailEntry<Nothing> {
        /** No item's id, so a rail's focus memory can hold the card like any other. */
        override val key = -1L
    }
}

internal fun <T> railEntries(
    items: List<T>,
    itemKey: (T) -> Long,
    seeAll: Boolean,
): List<RailEntry<T>> = buildList {
    items.forEach { add(RailEntry.Item(it, itemKey(it))) }
    if (seeAll) add(RailEntry.SeeAll)
}

internal fun <T> IglooRailState<T>.withSeeAll(itemKey: (T) -> Long, seeAll: Boolean): IglooRailState<RailEntry<T>> =
    when (this) {
        is IglooRailState.Loaded -> IglooRailState.Loaded(railEntries(items, itemKey, seeAll && items.isNotEmpty()))
        is IglooRailState.Loading -> this
        is IglooRailState.Error -> this
    }

@Composable
internal fun SeeAllCard(
    subtitle: String,
    label: String,
    icon: ImageVector,
    aspect: Float,
    onClick: () -> Unit,
    modifier: Modifier,
    artworkRadius: Dp = IglooTheme.radius.lg,
    centerText: Boolean = false,
) {
    IglooPosterCard(
        title = "See all",
        subtitle = subtitle,
        imageUrl = null,
        onClick = onClick,
        actionLabel = label,
        semanticLabel = label,
        aspect = aspect,
        fallbackIcon = icon,
        artworkRadius = artworkRadius,
        centerText = centerText,
        modifier = modifier,
    )
}
