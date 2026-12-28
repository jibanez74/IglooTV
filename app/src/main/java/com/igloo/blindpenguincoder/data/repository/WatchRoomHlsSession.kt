package com.igloo.blindpenguincoder.data.repository

import com.igloo.blindpenguincoder.data.api.WatchRoomApi
import com.igloo.blindpenguincoder.data.model.WatchRoomStream
import com.igloo.blindpenguincoder.playback.hls.HlsManifestResult
import com.igloo.blindpenguincoder.playback.hls.HlsSessionApi
import com.igloo.blindpenguincoder.playback.hls.HlsSessionSpec
import com.igloo.blindpenguincoder.playback.hls.parseHlsManifestResponse
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.model.WATCH_ROOM_TRACKS_CHANGED_MESSAGE
import com.igloo.blindpenguincoder.playback.model.WATCH_ROOM_TRACKS_CHANGED_STATUS

/** The room fixed its profile, audio and start, so of an [HlsSessionSpec] only its window is sent. */
internal class WatchRoomHlsSession(
    private val roomId: Long,
    private val api: WatchRoomApi,
    /** A room has no subtitle route of its own. */
    private val movies: HlsSessionApi,
    private val currentStream: suspend () -> WatchRoomStream?,
) : HlsSessionApi {

    /** A keepalive is the same plain request. */
    override suspend fun fetchHlsManifest(spec: HlsSessionSpec, keepalive: Boolean): HlsManifestResult {
        val asked = spec.roomStream
        val result = hlsManifestResult(request = { api.hlsPlaylist(roomId, asked?.window) }) { status, header ->
            if (status == WATCH_ROOM_TRACKS_CHANGED_STATUS) {
                HlsManifestResult.Failed(WATCH_ROOM_TRACKS_CHANGED_MESSAGE)
            } else {
                // The media starts where the room's stream does, whatever start this player wants.
                parseHlsManifestResponse(status, spec.copy(startSec = asked?.startSec?.toInt() ?: 0), header)
            }
        }
        if (result != HlsManifestResult.Lost || asked == null || keepalive) return result
        val current = currentStream()
        return if (current == null || current.window == asked.window) result else HlsManifestResult.Moved(current)
    }

    /** The session is everyone's; one member leaving ends nothing. */
    override suspend fun stopHlsSession(media: PlaybackMediaRef, sessionUuid: String) = Unit

    override fun hlsPlaylistUrl(spec: HlsSessionSpec): String =
        api.hlsPlaylistUrl(roomId, spec.roomStream?.window)

    override fun subtitleStreamUrl(media: PlaybackMediaRef, trackIndex: Int, startSec: Double): String =
        movies.subtitleStreamUrl(media, trackIndex, startSec)
}
