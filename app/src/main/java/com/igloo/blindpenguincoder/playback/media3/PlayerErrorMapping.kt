// HttpDataSource is part of Media3's unstable surface; kept below the engine seam.
@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import com.igloo.blindpenguincoder.core.network.causeChain
import com.igloo.blindpenguincoder.playback.hls.isVideoHlsRequestPath
import com.igloo.blindpenguincoder.playback.model.PLAYBACK_SERVER_BUSY_MESSAGE
import com.igloo.blindpenguincoder.playback.model.PLAYBACK_SERVER_UNREACHABLE_MESSAGE
import com.igloo.blindpenguincoder.playback.model.PLAYBACK_SESSION_LOST_MESSAGE
import com.igloo.blindpenguincoder.playback.model.PLAYBACK_UNAUTHORIZED_MESSAGE
import com.igloo.blindpenguincoder.playback.model.WATCH_ROOM_TRACKS_CHANGED_MESSAGE
import com.igloo.blindpenguincoder.playback.model.WATCH_ROOM_TRACKS_CHANGED_STATUS
import com.igloo.blindpenguincoder.playback.model.playbackServerRefusedMessage

/** The first HTTP status failure in [error]'s cause chain; null for non-HTTP failures. */
internal fun httpErrorCause(error: Throwable): HttpDataSource.InvalidResponseCodeException? =
    error.causeChain()
        .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
        .firstOrNull()

internal val HttpDataSource.HttpDataSourceException.requestPath: String?
    get() = dataSpec.uri.path

/**
 * One mapped failure. Deliberately not a player event: movies and albums have their own event
 * hierarchies, and a mapping that returned either would make one stack depend on the other's
 * types. Each engine wraps this into its own `Error`.
 */
internal data class PlaybackFailure(val message: String, val unauthorized: Boolean = false)

/** [playerFailure] over a live exception, the HTTP facts taken from its cause chain. */
internal fun PlaybackException.toPlaybackFailure(
    isHls: Boolean,
    mediaNoun: String,
): PlaybackFailure {
    val http = httpErrorCause(this)
    return playerFailure(
        errorCode = errorCode,
        errorCodeName = errorCodeName,
        httpResponseCode = http?.responseCode,
        isHls = isHls,
        httpRequestPath = http?.requestPath,
        mediaNoun = mediaNoun,
    )
}

/**
 * A player failure as the error surface's plain sentences, with the codec, container or network
 * detail that tells the user what to change. Pure over the exception's already-extracted facts so
 * the whole mapping table is JVM-testable. The 401 message rides `unauthorized = true` so the screen can
 * treat a revoked session distinctly; the session state machine was already signalled by the
 * data source.
 */
internal fun playerFailure(
    errorCode: Int,
    errorCodeName: String,
    httpResponseCode: Int?,
    isHls: Boolean,
    httpRequestPath: String?,
    mediaNoun: String,
): PlaybackFailure = when {
    httpResponseCode == 401 -> PlaybackFailure(
        message = PLAYBACK_UNAUTHORIZED_MESSAGE,
        unauthorized = true,
    )
    httpResponseCode == 404 && isVideoHlsRequestPath(httpRequestPath) ->
        PlaybackFailure(PLAYBACK_SESSION_LOST_MESSAGE)
    httpResponseCode == 503 && isVideoHlsRequestPath(httpRequestPath) ->
        PlaybackFailure(PLAYBACK_SERVER_BUSY_MESSAGE)
    httpResponseCode == WATCH_ROOM_TRACKS_CHANGED_STATUS && httpRequestPath?.startsWith(WATCH_ROOM_PATH_PREFIX) == true ->
        PlaybackFailure(WATCH_ROOM_TRACKS_CHANGED_MESSAGE)
    httpResponseCode != null -> PlaybackFailure(
        playbackServerRefusedMessage(httpResponseCode),
    )
    errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
        errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
        PlaybackFailure(PLAYBACK_SERVER_UNREACHABLE_MESSAGE)
    errorCode in DECODING_ERROR_CODES -> PlaybackFailure(
        "This TV couldn't decode the $mediaNoun ($errorCodeName). " +
            "The file may use a codec this device doesn't support.",
    )
    errorCode in PARSING_ERROR_CODES -> PlaybackFailure(
        "The $mediaNoun's ${if (isHls) "stream" else "file"} could not be read ($errorCodeName).",
    )
    else -> PlaybackFailure("Playback failed ($errorCodeName).")
}

/** A room's direct stream and HLS assets both live under it, and both answer the 409. */
private const val WATCH_ROOM_PATH_PREFIX = "/api/watch-rooms/"

private val DECODING_ERROR_CODES = setOf(
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
)

private val PARSING_ERROR_CODES = setOf(
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
)
