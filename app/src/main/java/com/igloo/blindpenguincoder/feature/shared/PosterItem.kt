package com.igloo.blindpenguincoder.feature.shared

import com.igloo.blindpenguincoder.data.model.SqlNullInt64
import com.igloo.blindpenguincoder.data.model.SqlNullString
import com.igloo.blindpenguincoder.images.TmdbImageSize
import com.igloo.blindpenguincoder.images.tmdbImageUrl

data class PosterItem(
    val id: Long,
    val title: String,
    val year: Long?,
    val posterUrl: String?,
)

fun posterItem(
    id: Long,
    title: String,
    posterPath: SqlNullString,
    year: SqlNullInt64,
    apiBaseUrl: String,
): PosterItem = PosterItem(
    id = id,
    title = title,
    year = year.orNull(),
    // w500: crisp at TV densities, and the same cache entry the detail screen wants.
    posterUrl = tmdbImageUrl(
        apiBaseUrl = apiBaseUrl,
        size = TmdbImageSize.W500,
        path = posterPath.orNull(),
    ),
)
