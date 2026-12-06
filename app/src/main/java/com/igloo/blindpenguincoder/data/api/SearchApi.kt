package com.igloo.blindpenguincoder.data.api

import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse

enum class SearchRoute(val segment: String) {
    Movies("movies"),
    Shows("shows"),
    Albums("albums"),
    Musicians("musicians"),
    Tracks("tracks"),
}

class SearchApi(
    private val client: HttpClient,
    private val serverUrl: ServerUrlProvider,
) {
    /** A blank [query] answers with empty sections, not an error. */
    suspend fun searchAll(query: String): HttpResponse =
        client.get(serverUrl.api("/search")) {
            parameter("q", query)
        }

    suspend fun search(route: SearchRoute, query: String, page: Long, perPage: Long): HttpResponse =
        client.pagedList(
            serverUrl.api("/search/${route.segment}"),
            page,
            perPage,
            query = query,
        )
}
