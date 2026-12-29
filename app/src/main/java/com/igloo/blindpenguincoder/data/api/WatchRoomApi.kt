package com.igloo.blindpenguincoder.data.api

import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.data.model.CreateWatchRoomRequest
import com.igloo.blindpenguincoder.data.model.UpdateWatchRoomMembersRequest
import com.igloo.blindpenguincoder.data.model.UpdateWatchRoomSettingsRequest
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.statement.HttpResponse

class WatchRoomApi(
    private val client: HttpClient,
    private val serverUrl: ServerUrlProvider,
) {
    suspend fun watchRooms(): HttpResponse =
        client.get(serverUrl.api("/watch-rooms"))

    /** 403 both for a room that does not exist and for one the caller is not in. */
    suspend fun watchRoom(id: Long): HttpResponse =
        client.get(serverUrl.api("/watch-rooms/$id"))

    suspend fun create(body: CreateWatchRoomRequest): HttpResponse =
        client.post(serverUrl.api("/watch-rooms")) {
            jsonBody(body)
            awaitMediaPreparation()
        }

    /** Confirms membership before each socket connection; it adds no one. */
    suspend fun join(id: Long): HttpResponse =
        client.post(serverUrl.api("/watch-rooms/$id/join"))

    /** Anyone removed loses the room at once, on every device. */
    suspend fun updateMembers(id: Long, body: UpdateWatchRoomMembersRequest): HttpResponse =
        client.put(serverUrl.api("/watch-rooms/$id/members")) { jsonBody(body) }

    /** The owner's alone. A server older than the route answers 404, as it does for no such room. */
    suspend fun updateSettings(id: Long, body: UpdateWatchRoomSettingsRequest): HttpResponse =
        client.put(serverUrl.api("/watch-rooms/$id/settings")) { jsonBody(body) }

    /** The owner gets 409 and closes the room instead. */
    suspend fun leave(id: Long): HttpResponse =
        client.post(serverUrl.api("/watch-rooms/$id/leave"))

    suspend fun delete(id: Long): HttpResponse =
        client.delete(serverUrl.api("/watch-rooms/$id"))

    /**
     * The server never sends a Close frame, even after `room_deleted`, so its hanging up surfaces
     * as an `EOFException`, like a refused upgrade or unanswered pings.
     */
    suspend fun socket(id: Long, session: suspend DefaultClientWebSocketSession.() -> Unit) =
        client.webSocket(serverUrl.webSocket("/watch-rooms/$id/ws"), block = session)

    fun streamUrl(id: Long): String = serverUrl.api("/watch-rooms/$id/stream")

    /** Any member's request keeps the room's session alive. A [window] that is over answers 404. */
    suspend fun hlsPlaylist(id: Long, window: Long?): HttpResponse =
        client.get(hlsPlaylistUrl(id, window)) { awaitMediaPreparation() }

    /** Without a [window], the room's stream from 0 to the end. */
    fun hlsPlaylistUrl(id: Long, window: Long?): String =
        serverUrl.api("/watch-rooms/$id/hls/playlist.m3u8") + window?.let { "?window=$it" }.orEmpty()

    suspend fun inviteUsers(): HttpResponse =
        client.get(serverUrl.api("/users"))
}
