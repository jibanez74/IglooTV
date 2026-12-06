package com.igloo.blindpenguincoder.feature.shared

import com.igloo.blindpenguincoder.core.ui.IglooRailState

internal sealed interface PaneListContent : PaneContent {
    override val isPopulated: Boolean get() = this is Populated
    override val isSkeleton: Boolean get() = this is Loading
    override val isCardless: Boolean get() = this is Error || this is Empty
    override val isEmpty: Boolean get() = this is Empty

    data object Loading : PaneListContent
    data class Error(val message: String) : PaneListContent
    data object Empty : PaneListContent
    data object Populated : PaneListContent
}

internal fun IglooRailState<*>.toPaneListContent(): PaneListContent = when (this) {
    IglooRailState.Loading -> PaneListContent.Loading
    is IglooRailState.Error -> PaneListContent.Error(message)
    is IglooRailState.Loaded ->
        if (items.isEmpty()) PaneListContent.Empty else PaneListContent.Populated
}
