package com.igloo.blindpenguincoder.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** [total] is the category's full match count, which is what a "See all" is worth. */
@Serializable
data class SearchSection<T>(
    val results: List<T>,
    val total: Long,
)

@Serializable
data class SearchAllData(
    val movies: SearchSection<MovieLibraryItem>,
    val shows: SearchSection<ShowLibraryItem>,
    val albums: SearchSection<SimpleAlbum>,
    val musicians: SearchSection<SimpleMusician>,
    val tracks: SearchSection<TrackListItem>,
)

@Serializable
data class SearchPageData<T>(
    val results: List<T>,
    val total: Long,
    @SerialName("total_pages") val totalPages: Long,
)
