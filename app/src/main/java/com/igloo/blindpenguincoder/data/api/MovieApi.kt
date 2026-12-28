package com.igloo.blindpenguincoder.data.api

import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.data.model.SetWatchedRequest
import com.igloo.blindpenguincoder.data.model.SortOrder
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.statement.HttpResponse

class MovieApi(
    private val client: HttpClient,
    private val serverUrl: ServerUrlProvider,
) {
    suspend fun latestMovies(): HttpResponse =
        client.get(serverUrl.api("/movies/latest"))

    suspend fun moviesLibrary(page: Long, perPage: Long, sort: SortOrder): HttpResponse =
        client.pagedList(serverUrl.api("/movies/library"), page, perPage, sort)

    suspend fun movieGenres(): HttpResponse =
        client.get(serverUrl.api("/movies/genres"))

    suspend fun genreMovies(
        genreId: Long,
        page: Long,
        perPage: Long,
        sort: SortOrder,
    ): HttpResponse =
        client.pagedList(
            serverUrl.api("/movies/genres/$genreId/movies"),
            page,
            perPage,
            sort,
        )

    suspend fun likedMovies(page: Long, perPage: Long, sort: SortOrder): HttpResponse =
        client.pagedList(serverUrl.api("/movies/liked"), page, perPage, sort)

    suspend fun movieStats(): HttpResponse =
        client.get(serverUrl.api("/movies/stats"))

    suspend fun continueWatching(): HttpResponse =
        client.get(serverUrl.api("/continue-watching"))

    suspend fun movieDetails(id: Long): HttpResponse =
        client.get(serverUrl.api("/movies/details/$id"))

    suspend fun moviesInTheaters(): HttpResponse =
        client.get(serverUrl.api("/tmdb/movies/in-theaters"))

    suspend fun tmdbMovie(tmdbId: Long): HttpResponse =
        client.get(serverUrl.api("/tmdb/movies/$tmdbId"))

    suspend fun movieTechnicalDetails(id: Long): HttpResponse =
        client.get(serverUrl.api("/movies/$id/technical-details"))

    suspend fun moviePreroll(id: Long): HttpResponse =
        client.get(serverUrl.api("/movies/$id/preroll"))

    suspend fun movieWatchProgress(id: Long): HttpResponse =
        client.get(serverUrl.api("/movies/$id/watch-progress"))

    suspend fun setMovieWatched(id: Long, body: SetWatchedRequest): HttpResponse =
        client.put(serverUrl.api("/movies/$id/watch-progress/watched")) {
            jsonBody(body)
        }

    suspend fun movieLikeStatus(id: Long): HttpResponse =
        client.get(serverUrl.api("/movies/$id/like-status"))

    suspend fun toggleMovieLike(id: Long): HttpResponse =
        client.post(serverUrl.api("/movies/$id/like"))
}
