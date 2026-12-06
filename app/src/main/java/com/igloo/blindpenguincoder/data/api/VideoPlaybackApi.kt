package com.igloo.blindpenguincoder.data.api

import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.data.model.UpdateWatchProgressRequest
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.statement.HttpResponse
import io.ktor.http.URLBuilder

class VideoPlaybackApi(
    private val client: HttpClient,
    private val serverUrl: ServerUrlProvider,
) {
    /** Media3 fetches it on its own HTTP stack (Range/206), not through Ktor. */
    fun streamUrl(media: PlaybackMediaRef): String = "${mediaBase(media)}/stream"

    /** Creates or refreshes the playback session; a cold manifest can take over a minute. */
    suspend fun hlsPlaylist(
        media: PlaybackMediaRef,
        profileId: String,
        query: List<Pair<String, String>>,
    ): HttpResponse =
        client.get(hlsPlaylistUrl(media, profileId, query)) { awaitMediaPreparation() }

    fun hlsPlaylistUrl(
        media: PlaybackMediaRef,
        profileId: String,
        query: List<Pair<String, String>>,
    ): String = URLBuilder("${mediaBase(media)}/hls/$profileId/playlist.m3u8").apply {
        query.forEach { (name, value) -> parameters.append(name, value) }
    }.buildString()

    suspend fun stopHlsSession(media: PlaybackMediaRef, sessionUuid: String): HttpResponse =
        client.post("${mediaBase(media)}/hls/session/stop") {
            parameter("playback_session", sessionUuid)
        }

    /**
     * [startSec] must be the session's actual start so its packets land on the rebased timeline;
     * zero omits it.
     */
    fun subtitleStreamUrl(media: PlaybackMediaRef, trackIndex: Int, startSec: Double): String {
        val base = "${mediaBase(media)}/subtitles/$trackIndex/stream.mkv"
        return if (startSec > 0.0) "$base?start=$startSec" else base
    }

    suspend fun updateWatchProgress(
        media: PlaybackMediaRef,
        body: UpdateWatchProgressRequest,
    ): HttpResponse =
        client.put("${mediaBase(media)}/watch-progress") {
            jsonBody(body)
        }

    private fun mediaBase(media: PlaybackMediaRef): String = serverUrl.api(
        when (media) {
            is PlaybackMediaRef.Movie -> "/movies/${media.id}"
            is PlaybackMediaRef.Episode -> "/shows/episodes/${media.id}"
        },
    )
}
