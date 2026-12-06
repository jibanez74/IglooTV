package com.igloo.blindpenguincoder.feature.search

import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.feature.shared.PagedState
import com.igloo.blindpenguincoder.feature.shared.PaneContent

internal sealed interface SearchContent : PaneContent {
    override val isPopulated: Boolean get() = this is Populated
    override val isSkeleton: Boolean get() = this is Loading
    override val isCardless: Boolean get() = this is Error || this is Empty
    override val isEmpty: Boolean get() = this is Empty

    data object Prompt : SearchContent
    data object Loading : SearchContent
    data class Error(val message: String) : SearchContent
    data object Empty : SearchContent
    data object Populated : SearchContent
}

internal fun SearchUiState.toSearchContent(): SearchContent {
    if (searched.isBlank()) return SearchContent.Prompt
    return when (val shown = selected.content) {
        IglooRailState.Loading -> SearchContent.Loading
        is IglooRailState.Error -> SearchContent.Error(shown.message)
        // The All view lands with every category present; it is empty when none has a row.
        is IglooRailState.Loaded -> if (shown.items.none(::drawable)) SearchContent.Empty else SearchContent.Populated
    }
}

/**
 * An index mid-rebuild can answer a count with no rows; with nothing to put a card on, it's left
 * out.
 */
private fun drawable(item: Any?): Boolean = item !is SearchSectionUi || item.shownCount > 0

internal fun PagedState<SearchSectionUi>.shownSections(): List<SearchSectionUi> =
    (content as? IglooRailState.Loaded)?.items.orEmpty().filter(::drawable)
