package com.igloo.blindpenguincoder.feature.library

import com.igloo.blindpenguincoder.data.model.SortOrder
import com.igloo.blindpenguincoder.feature.shared.PagedState
import com.igloo.blindpenguincoder.feature.shared.PosterItem

sealed interface LibraryFilter {
    data object All : LibraryFilter
    data object Liked : LibraryFilter
    data class Genre(val id: Long, val tag: String) : LibraryFilter
}

/** §11.4: Liked stands in for the web client's Playlists until playlists have a screen. */
enum class LibraryTab { All, Genres, Liked }

/**
 * Null is the Genres tab with nothing to choose from: no endpoint, so nothing is fetched. Read
 * over both the requested pair and the committed pair, which must not be confused.
 */
internal fun filterFor(tab: LibraryTab, genre: LibraryFilter.Genre?): LibraryFilter? = when (tab) {
    LibraryTab.All -> LibraryFilter.All
    LibraryTab.Liked -> LibraryFilter.Liked
    LibraryTab.Genres -> genre
}

data class LibraryUiState(
    val kind: LibraryKind,
    val tabs: List<LibraryTab>,
    /** Snaps back to the committed tab if the switch's first page fails. */
    val tab: LibraryTab = LibraryTab.All,
    val genre: LibraryFilter.Genre? = null,
    /** Title direction: the only sort the backend offers. */
    val sort: SortOrder = SortOrder.Ascending,
    val genres: List<LibraryGenre> = emptyList(),
    /** An empty [genres] alone cannot tell "not asked yet" from "there are none". */
    val genresLoaded: Boolean = false,
    /** `total` is library-wide stats for All, the pages' own total otherwise. */
    val paged: PagedState<PosterItem> = PagedState(),
    val refreshing: Boolean = false,
    val notice: String? = null,
    val silentReconcileGeneration: Int = 0,
) {
    val filter: LibraryFilter?
        get() = filterFor(tab, genre)
}
