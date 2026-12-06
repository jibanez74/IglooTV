package com.igloo.blindpenguincoder.feature.library

import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.feature.shared.PaneContent
import com.igloo.blindpenguincoder.feature.shared.PosterItem

internal sealed interface LibraryContent : PaneContent {
    override val isPopulated: Boolean get() = this is Populated

    override val isSkeleton: Boolean get() = this is Loading || this is GenresLoading

    override val isCardless: Boolean get() = this is Error || this is Empty || this is NoGenres

    override val isEmpty: Boolean get() = this is Empty

    data object Loading : LibraryContent

    data object GenresLoading : LibraryContent

    data object NoGenres : LibraryContent

    data class Error(val message: String) : LibraryContent

    data class Empty(val filter: LibraryFilter) : LibraryContent

    data class Populated(val items: List<PosterItem>) : LibraryContent
}

internal fun LibraryUiState.toLibraryContent(): LibraryContent {
    // An empty genre list alone cannot tell a request in flight from a library with no genres.
    val filter = filter
        ?: return if (genresLoaded) LibraryContent.NoGenres else LibraryContent.GenresLoading
    return when (val grid = paged.content) {
        IglooRailState.Loading -> LibraryContent.Loading
        is IglooRailState.Error -> LibraryContent.Error(grid.message)
        is IglooRailState.Loaded -> if (grid.items.isEmpty()) {
            LibraryContent.Empty(filter)
        } else {
            LibraryContent.Populated(grid.items)
        }
    }
}

internal fun LibraryContent.containsItem(id: Long): Boolean =
    this is LibraryContent.Populated && items.any { it.id == id }

internal fun LibraryContent.loadingLabel(kind: LibraryKind): String =
    if (this is LibraryContent.GenresLoading) "Loading genres" else kind.loadingLabel

internal val LibraryContent.loadedCount: Int?
    get() = when (this) {
        is LibraryContent.Populated -> items.size
        is LibraryContent.Empty -> 0
        else -> null
    }
