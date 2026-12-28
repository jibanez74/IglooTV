package com.igloo.blindpenguincoder.data.api

import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.images.serverImageUrl
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.statement.HttpResponse

class MusicApi(
    private val client: HttpClient,
    private val serverUrl: ServerUrlProvider,
) {
    suspend fun latestAlbums(): HttpResponse =
        client.get(serverUrl.api("/music/albums/latest"))

    suspend fun albums(page: Long, perPage: Long): HttpResponse =
        client.pagedList(serverUrl.api("/music/albums"), page, perPage)

    suspend fun albumDetails(id: Long): HttpResponse =
        client.get(serverUrl.api("/music/albums/details/$id"))

    suspend fun musicians(page: Long, perPage: Long): HttpResponse =
        client.pagedList(serverUrl.api("/music/musicians"), page, perPage)

    suspend fun musicianDetails(id: Long): HttpResponse =
        client.get(serverUrl.api("/music/musicians/$id"))

    /** Pages by cursor, unlike albums and musicians; the server clamps `limit` to 100. */
    suspend fun tracks(limit: Long, cursor: TracksCursor): HttpResponse =
        client.get(serverUrl.api("/music/tracks")) {
            parameter("limit", limit)
            parameter("after", cursor.after)
            parameter("offset", cursor.offset)
        }

    /** The server honours only the first [SHUFFLE_MAX_EXCLUDE] ids of [exclude]. */
    suspend fun shuffleTracks(limit: Long, exclude: List<Long>): HttpResponse =
        client.get(serverUrl.api("/music/tracks/shuffle")) {
            parameter("limit", limit)
            if (exclude.isNotEmpty()) parameter("exclude", exclude.joinToString(","))
        }

    suspend fun likedTrackIds(): HttpResponse =
        client.get(serverUrl.api("/music/tracks/liked-ids"))

    suspend fun toggleTrackLike(id: Long): HttpResponse =
        client.post(serverUrl.api("/music/tracks/$id/like"))

    suspend fun musicStats(): HttpResponse =
        client.get(serverUrl.api("/music/stats"))

    /** Media3 fetches it on its own HTTP stack (Range/206), not through Ktor. */
    fun trackStreamUrl(id: Long): String =
        serverUrl.api("/music/tracks/$id/stream")

    fun artworkUrl(stored: String?): String? =
        serverUrl.current.value?.let { serverImageUrl(it.origin, stored) }

    companion object {
        /** Shuffle clamps `limit` to 200 and ignores `exclude` ids past this count. */
        const val SHUFFLE_MAX_EXCLUDE = 200
    }
}
