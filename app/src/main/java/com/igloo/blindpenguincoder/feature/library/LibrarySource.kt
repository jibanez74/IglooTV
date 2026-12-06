package com.igloo.blindpenguincoder.feature.library

import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.data.model.SortOrder
import com.igloo.blindpenguincoder.data.model.SqlNullInt64
import com.igloo.blindpenguincoder.data.model.SqlNullString
import com.igloo.blindpenguincoder.feature.shared.PosterItem
import com.igloo.blindpenguincoder.feature.shared.posterItem
import com.igloo.blindpenguincoder.images.TmdbImageSize
import com.igloo.blindpenguincoder.images.tmdbImageUrl

data class LibraryRow(
    val id: Long,
    val title: String,
    val posterPath: SqlNullString,
    val year: SqlNullInt64,
)

fun LibraryRow.toPosterItem(apiBaseUrl: String): PosterItem = posterItem(id, title, posterPath, year, apiBaseUrl)

data class LibraryPage(
    val rows: List<LibraryRow>,
    val total: Long,
    val totalPages: Long,
)

data class LibraryGenre(
    val id: Long,
    val tag: String,
    val count: Long,
    /** Null where the server found none (§11.4). */
    val backdropUrl: String? = null,
)

class LibrarySource(
    val kind: LibraryKind,
    val all: suspend (page: Long, perPage: Long, sort: SortOrder) -> ApiResult<LibraryPage>,
    val genre: suspend (
        genreId: Long,
        page: Long,
        perPage: Long,
        sort: SortOrder,
    ) -> ApiResult<LibraryPage>,
    /** Null for a library the backend keeps no likes for; the Liked tab is then never offered. */
    val liked: (suspend (page: Long, perPage: Long, sort: SortOrder) -> ApiResult<LibraryPage>)?,
    val total: suspend () -> ApiResult<Long>,
    val genres: suspend (apiBaseUrl: String) -> ApiResult<List<LibraryGenre>>,
) {
    val tabs: List<LibraryTab> =
        listOfNotNull(LibraryTab.All, LibraryTab.Genres, LibraryTab.Liked.takeIf { liked != null })
}

/** `w500`: the tile is a fraction of a backdrop's width; `w1280` would decode sixteen backdrops. */
internal fun genreBackdropUrl(apiBaseUrl: String, backdropPath: SqlNullString): String? =
    tmdbImageUrl(apiBaseUrl, TmdbImageSize.W500, backdropPath.orNull())
