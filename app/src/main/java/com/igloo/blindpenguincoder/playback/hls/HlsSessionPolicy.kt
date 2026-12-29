package com.igloo.blindpenguincoder.playback.hls

import com.igloo.blindpenguincoder.data.model.PlaybackMode
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

// Budgets mirror the Igloo web client, tuned against the server's 120s segment long-poll,
// 5-minute idle TTL, and `Retry-After` on capacity.

const val HLS_RESUME_REWIND_BUFFER_SEC = 10.0

/** Seeks this far past the settled position leave the produced window: rebase instead. */
const val HLS_FORWARD_REBASE_THRESHOLD_SEC = 120.0

/** Quiet time before a rebase, so a held key costs one session at its final target. */
const val HLS_SEEK_SETTLE_MS = 250L

/**
 * A paused or fully buffered player stops fetching; this keeps the server's 5-minute idle TTL
 * alive.
 */
const val HLS_KEEPALIVE_INTERVAL_MS = 120_000L

/** Must exceed the server's 120s segment long-poll or every not-yet-encoded segment "fails". */
const val HLS_SEGMENT_READ_TIMEOUT_MS = 150_000

const val HLS_CAPACITY_RETRY_MAX_ATTEMPTS = 6
private const val HLS_CAPACITY_RETRY_DEFAULT_DELAY_SEC = 5

/**
 * The server answers a segment 503 only after a full 120s long-poll, so each retry costs two
 * minutes.
 */
const val HLS_SEGMENT_NOT_READY_MAX_RETRIES = 3

/**
 * Ceiling on one [HlsSessionController.start], and in a room's window on all of them until a picture
 * is ready: a server that never answers burns the request timeout per attempt. Must fit a ~75s
 * server cold start plus capacity retries (web client gives up ~135s).
 */
const val HLS_START_TOTAL_BUDGET_MS = 150_000L

const val HLS_SESSION_LOST_MAX_ATTEMPTS = 3
private const val HLS_SESSION_LOST_MIN_DELAY_MS = 2_000L

/**
 * A failure repeating at one point in the film reaches READY each time, so incidents reset on time.
 */
const val HLS_SESSION_LOST_INCIDENT_WINDOW_MS = 60_000L

/**
 * The server's 404 for a segment FFmpeg never wrote after finishing cleanly (audio outlasting
 * video):
 * end of media, not a lost session.
 */
private const val HLS_SEGMENT_STATUS_HEADER = "X-Igloo-Segment"
private const val HLS_SEGMENT_STATUS_PAST_END = "past-end"

// A watch room's one session has no profile segment; its profile is fixed with the room.
private const val VIDEO_HLS_PREFIX =
    "^/api/(?:(?:movies|shows/episodes)/[^/]+/hls/[^/]+|watch-rooms/[^/]+/hls)/"

private val VIDEO_HLS_REQUEST_PATH =
    Regex(VIDEO_HLS_PREFIX + "(?:playlist\\.m3u8|init\\.mp4|segment_[0-9]+\\.m4s)$")

private val VIDEO_HLS_SEGMENT_PATH = Regex(VIDEO_HLS_PREFIX + "segment_[0-9]+\\.m4s$")

private val ROOM_HLS_INIT_PATH = Regex("^/api/watch-rooms/[^/]+/hls/init\\.mp4$")

private fun isVideoHlsSegmentPath(path: String?): Boolean =
    path != null && VIDEO_HLS_SEGMENT_PATH.matches(path)

fun isVideoHlsRequestPath(path: String?): Boolean =
    path != null && VIDEO_HLS_REQUEST_PATH.matches(path)

/** The files that answer 500 once FFmpeg died: a segment, and in a room init.mp4 as well. */
private fun isFailedHlsSessionPath(path: String?): Boolean =
    isVideoHlsSegmentPath(path) || path != null && ROOM_HLS_INIT_PATH.matches(path)

fun hlsResumeStartSec(requestedSec: Double): Int =
    floor(max(0.0, requestedSec - HLS_RESUME_REWIND_BUFFER_SEC)).toInt()

/**
 * The `play_offset` of a session opened at [startSec] to play from [targetSec]. The server then
 * answers once a copy's output covers that place and it knows where the copy really starts. Without
 * it, a slow server can answer with no actual start: [startSec] stands in for it, and the picture is
 * up to a keyframe interval early. Null, so not sent, for a transcode (it starts where it was asked
 * to) and for a play from the beginning.
 */
fun hlsPlayOffsetSec(mode: PlaybackMode, targetSec: Double, startSec: Int): Int? =
    if (mode == PlaybackMode.Remux && targetSec > 0.0) ceil(targetSec - startSec).toInt() else null

/**
 * [settledSec] is where playback last came to rest: ExoPlayer reports a pending seek's target as
 * its
 * position, so a run of 10s steps measured from it walks past the encoder without rebasing.
 */
fun shouldRebaseHlsSeek(targetSec: Double, actualStartSec: Double, settledSec: Double): Boolean =
    targetSec < actualStartSec || targetSec > settledSec + HLS_FORWARD_REBASE_THRESHOLD_SEC

/** Measured from the pending session's start, so a run of seeks cannot walk past the encoder. */
fun shouldRebasePendingHlsSeek(targetSec: Double, pendingStartSec: Int): Boolean =
    shouldRebaseHlsSeek(targetSec, pendingStartSec.toDouble(), pendingStartSec.toDouble())

enum class RoomStreamStep { Play, LoadAgain, Rest }

/**
 * What a watch room's player does with a place in the film while it has a window loaded from
 * [startSec] to [endSec] (null while no playlist is). The room's own place is always in its window,
 * so one before [startSec] means that the server had not measured the start yet: load the window
 * once more, unless [startChecked]. Only the room can place an [ownSeek] outside of what is loaded.
 */
fun roomStreamStep(
    targetSec: Double,
    startSec: Double,
    endSec: Double?,
    ownSeek: Boolean,
    startChecked: Boolean,
): RoomStreamStep = when {
    ownSeek ->
        if (endSec != null && targetSec in startSec..endSec) RoomStreamStep.Play else RoomStreamStep.Rest
    targetSec >= startSec -> RoomStreamStep.Play
    startChecked -> RoomStreamStep.Rest
    else -> RoomStreamStep.LoadAgain
}

/** Null = give up. */
fun capacityRetryDelayMs(attempt: Int, retryAfterSec: Int?): Long? {
    if (attempt > HLS_CAPACITY_RETRY_MAX_ATTEMPTS) return null
    val seconds = retryAfterSec?.takeIf { it > 0 } ?: HLS_CAPACITY_RETRY_DEFAULT_DELAY_SEC
    return seconds * 1000L
}

/** Null = give up. */
fun sessionLostRetryDelayMs(attempt: Int): Long? {
    if (attempt > HLS_SESSION_LOST_MAX_ATTEMPTS) return null
    return HLS_SESSION_LOST_MIN_DELAY_MS
}

/** Spaces recoveries out so a segment FFmpeg always dies on can't burn the whole budget at once. */
fun sessionLostRecoveryDelayMs(lastRecoveryAtMs: Long, nowMs: Long): Long =
    (HLS_SESSION_LOST_MIN_DELAY_MS - (nowMs - lastRecoveryAtMs)).coerceIn(0L, HLS_SESSION_LOST_MIN_DELAY_MS)

/**
 * A 404 on a video HLS asset means the server session evaporated (idle eviction, restart); a 500 on
 * a segment (in a room on any file) means FFmpeg died, and the server replaces a failed session on
 * the next manifest request.
 */
fun shouldRecoverLostHlsSession(
    responseCode: Int?,
    requestPath: String?,
    recoveries: Int,
): Boolean = recoveries < HLS_SESSION_LOST_MAX_ATTEMPTS &&
    when (responseCode) {
        404 -> isVideoHlsRequestPath(requestPath)
        500 -> isFailedHlsSessionPath(requestPath)
        else -> false
    }

fun sessionLostRecoveriesAt(recoveries: Int, lastRecoveryAtMs: Long, nowMs: Long): Int =
    if (nowMs - lastRecoveryAtMs >= HLS_SESSION_LOST_INCIDENT_WINDOW_MS) 0 else recoveries

fun isPastEndHlsSegment(
    responseCode: Int?,
    requestPath: String?,
    headerFields: Map<out String?, List<String>>?,
): Boolean = responseCode == 404 &&
    isVideoHlsSegmentPath(requestPath) &&
    headerValueFrom(headerFields, HLS_SEGMENT_STATUS_HEADER) == HLS_SEGMENT_STATUS_PAST_END

/** HttpURLConnection's map is case-preserving and holds the status line under a null key. */
fun retryAfterSecondsFrom(headerFields: Map<out String?, List<String>>?): Int? =
    headerValueFrom(headerFields, "Retry-After")?.toIntOrNull()

private fun headerValueFrom(headerFields: Map<out String?, List<String>>?, name: String): String? =
    headerFields?.entries
        ?.firstOrNull { it.key?.equals(name, ignoreCase = true) == true }
        ?.value?.firstOrNull()

/**
 * A 503 (not encoded yet / no capacity) gets patient retries honoring `Retry-After`, not Media3's
 * three quick ones. A 500 of a dead FFmpeg fails at once: only session recovery helps.
 */
internal fun hlsLoadRetryDelayMs(
    responseCode: Int?,
    requestPath: String?,
    retryAfterSec: Int?,
    errorCount: Int,
    defaultRetryCount: Int,
    defaultRetryDelayMs: Long?,
): Long? {
    val segment = isVideoHlsSegmentPath(requestPath)
    return when {
        responseCode == 503 && segment && errorCount > HLS_SEGMENT_NOT_READY_MAX_RETRIES -> null
        responseCode == 503 -> capacityRetryDelayMs(errorCount, retryAfterSec)
        responseCode == 500 && isFailedHlsSessionPath(requestPath) -> null
        defaultRetryDelayMs == null -> null
        errorCount > defaultRetryCount -> null
        else -> defaultRetryDelayMs
    }
}
