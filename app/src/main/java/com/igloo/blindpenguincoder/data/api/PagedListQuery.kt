package com.igloo.blindpenguincoder.data.api

import com.igloo.blindpenguincoder.data.model.SortOrder
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse

/** The backend clamps a larger `per_page` to this rather than rejecting it (its default is 24). */
const val MAX_LIBRARY_PER_PAGE = 48L

internal suspend fun HttpClient.pagedList(
    url: String,
    page: Long,
    perPage: Long,
    sort: SortOrder? = null,
    query: String? = null,
): HttpResponse =
    get(url) {
        if (query != null) parameter("q", query)
        parameter("page", page)
        parameter("per_page", perPage)
        if (sort != null) parameter("sort", sort.wireName)
    }
