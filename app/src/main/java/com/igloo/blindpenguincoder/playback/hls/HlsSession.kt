package com.igloo.blindpenguincoder.playback.hls

import com.igloo.blindpenguincoder.data.model.WatchRoomStream
import com.igloo.blindpenguincoder.playback.model.HlsAudioProfile
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.model.PLAYBACK_FILE_CHANGED_MESSAGE
import com.igloo.blindpenguincoder.playback.model.PLAYBACK_UNAUTHORIZED_MESSAGE
import com.igloo.blindpenguincoder.playback.model.playbackServerRefusedMessage

/**
 * Any field change is a new server session (and FFmpeg run), except the two outside its key:
 * `reload`, a cache-buster, and `playOffsetSec`.
 */
data class HlsSessionSpec(
    val media: PlaybackMediaRef,
    val profileId: String,
    val audioTypeIndex: Int?,
    val startSec: Int,
    val sessionUuid: String,
    val reload: Int = 0,
    val audioProfile: HlsAudioProfile? = null,
    /**
     * Codecs besides H.264 this device decodes from fMP4 (only `hevc` exists); null = H.264 only.
     */
    val videoCodecs: String? = null,
    /** See [hlsPlayOffsetSec]. */
    val playOffsetSec: Int? = null,
    /** The window of a watch room's shared session; null from a server that has none. */
    val roomStream: WatchRoomStream? = null,
)

/** [actualStartSec]: copy-video sessions cut at the keyframe at or before the requested start. */
data class HlsSessionStart(
    val effectiveProfileId: String,
    val actualStartSec: Double,
    val playlistUrl: String,
    val roomStream: WatchRoomStream?,
)

sealed interface HlsManifestResult {
    data class Ready(val effectiveProfileId: String, val actualStartSec: Double) : HlsManifestResult

    data class Busy(val retryAfterSec: Int?) : HlsManifestResult

    /** For a keepalive ping the 404 is the eviction itself, not a stale-start recreation. */
    data object Lost : HlsManifestResult

    /** The watch room plays another window than the one asked for. */
    data class Moved(val stream: WatchRoomStream) : HlsManifestResult

    /** [rejectedRequest]: the server refused what was asked (400/422), not how or when. */
    data class Failed(
        val message: String,
        val unauthorized: Boolean = false,
        val rejectedRequest: Boolean = false,
    ) : HlsManifestResult
}

/**
 * The server 400s a lone `audio_codec`/`audio_channels` half and an empty `video_codecs`. It copies
 * the query onto segment URLs itself; `keepalive` is a request flag, so the playlist URL never has
 * it.
 */
fun hlsQueryParams(spec: HlsSessionSpec, keepalive: Boolean = false): List<Pair<String, String>> =
    buildList {
        add("playback_session" to spec.sessionUuid)
        add("start" to spec.startSec.toString())
        spec.audioTypeIndex?.let { add("audio_track" to it.toString()) }
        spec.audioProfile?.let {
            add("audio_codec" to it.audioCodec)
            add("audio_channels" to it.audioChannels.toString())
        }
        spec.videoCodecs?.takeIf { it.isNotBlank() }?.let { add("video_codecs" to it) }
        spec.playOffsetSec?.let { add("play_offset" to it.toString()) }
        if (spec.reload > 0) add("reload" to spec.reload.toString())
        if (keepalive) add("keepalive" to "1")
    }

/** Without the `X-Igloo-*` headers the requested values are the best available answer. */
fun parseHlsManifestResponse(
    status: Int,
    spec: HlsSessionSpec,
    header: (String) -> String?,
): HlsManifestResult = when (status) {
    200 -> HlsManifestResult.Ready(
        effectiveProfileId = header("X-Igloo-Effective-Profile")?.takeIf { it.isNotBlank() }
            ?: spec.profileId,
        actualStartSec = header("X-Igloo-Actual-Start")?.toDoubleOrNull()
            ?: spec.startSec.toDouble(),
    )
    503 -> HlsManifestResult.Busy(retryAfterSec = header("Retry-After")?.toIntOrNull())
    404 -> HlsManifestResult.Lost
    401 -> HlsManifestResult.Failed(
        message = PLAYBACK_UNAUTHORIZED_MESSAGE,
        unauthorized = true,
    )
    409 -> HlsManifestResult.Failed(PLAYBACK_FILE_CHANGED_MESSAGE)
    else -> HlsManifestResult.Failed(
        message = playbackServerRefusedMessage(status),
        rejectedRequest = status == 400 || status == 422,
    )
}
