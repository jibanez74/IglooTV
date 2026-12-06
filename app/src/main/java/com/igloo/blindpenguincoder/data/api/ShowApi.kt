package com.igloo.blindpenguincoder.data.api

import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.data.model.SetWatchedRequest
import com.igloo.blindpenguincoder.data.model.SortOrder
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.statement.HttpResponse

class ShowApi(
    private val client: HttpClient,
    private val serverUrl: ServerUrlProvider,
) {
    suspend fun showsLibrary(page: Long, perPage: Long, sort: SortOrder): HttpResponse =
        client.pagedList(serverUrl.api("/shows/library"), page, perPage, sort)

    suspend fun showGenres(): HttpResponse =
        client.get(serverUrl.api("/shows/genres"))

    suspend fun genreShows(
        genreId: Long,
        page: Long,
        perPage: Long,
        sort: SortOrder,
    ): HttpResponse =
        client.pagedList(
            serverUrl.api("/shows/genres/$genreId/shows"),
            page,
            perPage,
            sort,
        )

    suspend fun latestShows(): HttpResponse =
        client.get(serverUrl.api("/shows/latest"))

    suspend fun showDetails(id: Long): HttpResponse =
        client.get(serverUrl.api("/shows/details/$id"))

    suspend fun seasonEpisodes(showId: Long, seasonNumber: Long): HttpResponse =
        client.get(serverUrl.api("/shows/$showId/seasons/$seasonNumber/episodes"))

    suspend fun showStats(): HttpResponse =
        client.get(serverUrl.api("/shows/stats"))

    suspend fun episodePlayback(id: Long): HttpResponse =
        client.get(serverUrl.api("/shows/episodes/$id"))

    suspend fun episodeTechnicalDetails(id: Long): HttpResponse =
        client.get(serverUrl.api("/shows/episodes/$id/technical-details"))

    suspend fun episodeWatchProgress(id: Long): HttpResponse =
        client.get(serverUrl.api("/shows/episodes/$id/watch-progress"))

    suspend fun setEpisodeWatched(id: Long, body: SetWatchedRequest): HttpResponse =
        client.put(serverUrl.api("/shows/episodes/$id/watch-progress/watched")) {
            jsonBody(body)
        }
}
