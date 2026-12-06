package com.igloo.blindpenguincoder.data.api

import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

internal fun ServerUrlProvider.api(path: String): String = "${require().apiBaseUrl}$path"

internal fun ServerUrlProvider.webSocket(path: String): String = "ws" + api(path).removePrefix("http")

internal inline fun <reified T> HttpRequestBuilder.jsonBody(body: T) {
    contentType(ContentType.Application.Json)
    setBody(body)
}

/**
 * The server answers only once media is ready (a cold HLS manifest takes ~75 s at worst), and
 * hanging up cancels its work, so these outlast the client default.
 */
internal fun HttpRequestBuilder.awaitMediaPreparation() = timeout {
    requestTimeoutMillis = MEDIA_PREPARATION_TIMEOUT_MS
    socketTimeoutMillis = MEDIA_PREPARATION_TIMEOUT_MS
}

private const val MEDIA_PREPARATION_TIMEOUT_MS = 90_000L
