package com.igloo.blindpenguincoder.playback.hls

import kotlin.math.floor
import kotlin.math.max

/**
 * Every timing and retry decision the HLS session machinery makes, as pure functions so the
 * rules are JVM-testable and live in one place. The numbers mirror the Igloo web client, whose
 * budgets are tuned against the server's own timeouts (120s segment long-poll, 5-minute idle
 * TTL, `Retry-After` on capacity).
 */

/** Resuming over HLS rewinds a little so the viewer re-enters on context, not mid-sentence. */
const val HLS_RESUME_REWIND_BUFFER_SEC = 10.0

/** Seeks this far past the settled position leave the produced window — rebase instead. */
const val HLS_FORWARD_REBASE_THRESHOLD_SEC = 120.0

/**
 * A rebase waits until seeking has been quiet this long, so a held D-pad key or a run of presses
 * costs one new session at its final target rather than one per step that crossed the window.
 */
const val HLS_SEEK_SETTLE_MS = 250L

/**
 * Keepalive cadence for the whole session. A paused or fully buffered player stops fetching,
 * and this refresh is what carries the server's 5-minute idle TTL through those stretches.
 */
const val HLS_KEEPALIVE_INTERVAL_MS = 120_000L

/** Must exceed the server's 120s segment long-poll or every not-yet-encoded segment "fails". */
const val HLS_SEGMENT_READ_TIMEOUT_MS = 150_000

const val HLS_CAPACITY_RETRY_MAX_ATTEMPTS = 6
private const val HLS_CAPACITY_RETRY_DEFAULT_DELAY_SEC = 5

/**
 * Fresh attempts a segment 503 gets before the load fails, as in the web client. The server
 * answers it only after long-polling the full 120s for the encoder, so every attempt costs two
 * minutes: the capacity budget above, meant for a manifest's 15s permit wait, held a viewer on a
 * spinner for about 14 minutes before a stuck segment was reported. Four waits are about 8.
 */
const val HLS_SEGMENT_NOT_READY_MAX_RETRIES = 3

/**
 * Wall-clock ceiling on one [HlsSessionController.start], attempt budgets included. The attempt
 * counts alone bound nothing useful: a server that accepts connections but never answers spends
 * the manifest request timeout on every attempt, so six attempts can hold the viewer for minutes
 * on a loading screen whose only escape is Back. It still has to fit one worst-case cold start
 * (about 75s on the server) followed by capacity retries; the web client gives up after about
 * 135s of those.
 */
const val HLS_START_TOTAL_BUDGET_MS = 150_000L

const val HLS_SESSION_LOST_MAX_ATTEMPTS = 3
private const val HLS_SESSION_LOST_MIN_DELAY_MS = 2_000L

/**
 * A lost session this long after the previous recovery starts a new incident with a full
 * budget. Resetting on READY instead let a failure that repeats at the same point in the film
 * recover forever, because every recreated session reaches READY before it fails again.
 */
const val HLS_SESSION_LOST_INCIDENT_WINDOW_MS = 60_000L

/**
 * The server marks the segment 404 it sends once FFmpeg has finished cleanly without writing
 * the file. That is the end of the media, not a lost session: the synthesized transcode
 * playlist can list one or two segments more than FFmpeg writes when a source's audio outlasts
 * its video.
 */
private const val HLS_SEGMENT_STATUS_HEADER = "X-Igloo-Segment"
private const val HLS_SEGMENT_STATUS_PAST_END = "past-end"

// Movies and TV episodes serve the same session assets under their own prefixes, each behind a
// profile segment; a watch room's one session has none, its profile fixed with the room.
private const val VIDEO_HLS_PREFIX =
    "^/api/(?:(?:movies|shows/episodes)/[^/]+/hls/[^/]+|watch-rooms/[^/]+/hls)/"

private val VIDEO_HLS_REQUEST_PATH =
    Regex(VIDEO_HLS_PREFIX + "(?:playlist\\.m3u8|init\\.mp4|segment_[0-9]+\\.m4s)$")

private val VIDEO_HLS_SEGMENT_PATH = Regex(VIDEO_HLS_PREFIX + "segment_[0-9]+\\.m4s$")

private fun isVideoHlsSegmentPath(path: String?): Boolean =
    path != null && VIDEO_HLS_SEGMENT_PATH.matches(path)

/** True only for the video HLS routes whose assets are owned by an ephemeral FFmpeg session. */
fun isVideoHlsRequestPath(path: String?): Boolean =
    path != null && VIDEO_HLS_REQUEST_PATH.matches(path)

/** Session start second for a resume at [requestedSec], rewound and clamped at zero. */
fun hlsResumeStartSec(requestedSec: Double): Int =
    floor(max(0.0, requestedSec - HLS_RESUME_REWIND_BUFFER_SEC)).toInt()

/**
 * Whether a seek to [targetSec] needs a new session. Before the actual start the media simply
 * does not exist in this session; far ahead of the playhead the segments may not be produced
 * yet (remux) or would force a long transcode catch-up. Near-forward seeks ride the player and
 * the server's segment long-poll.
 *
 * [settledSec] is where playback last came to rest, not the player's position: ExoPlayer reports
 * a pending seek's target as its position, so measuring from it let a run of 10-second steps
 * walk minutes past the encoder without ever crossing the window.
 */
fun shouldRebaseHlsSeek(targetSec: Double, actualStartSec: Double, settledSec: Double): Boolean =
    targetSec < actualStartSec || targetSec > settledSec + HLS_FORWARD_REBASE_THRESHOLD_SEC

/**
 * Whether a seek made while a session starting at [pendingStartSec] is still being established
 * needs a session of its own; otherwise the seek only moves where that session's source is
 * prepared. The window is measured from the session's start rather than the moving target, so a
 * run of such seeks cannot walk it past the encoder either.
 */
fun shouldRebasePendingHlsSeek(targetSec: Double, pendingStartSec: Int): Boolean =
    shouldRebaseHlsSeek(targetSec, pendingStartSec.toDouble(), pendingStartSec.toDouble())

/**
 * Delay before capacity-retry number [attempt] (1-based), honoring the server's `Retry-After`;
 * null = give up.
 */
fun capacityRetryDelayMs(attempt: Int, retryAfterSec: Int?): Long? {
    if (attempt > HLS_CAPACITY_RETRY_MAX_ATTEMPTS) return null
    val seconds = retryAfterSec?.takeIf { it > 0 } ?: HLS_CAPACITY_RETRY_DEFAULT_DELAY_SEC
    return seconds * 1000L
}

/** Delay before session-lost recreate number [attempt] (1-based); null = give up. */
fun sessionLostRetryDelayMs(attempt: Int): Long? {
    if (attempt > HLS_SESSION_LOST_MAX_ATTEMPTS) return null
    return HLS_SESSION_LOST_MIN_DELAY_MS
}

/**
 * How long a mid-play recovery at [nowMs] waits so recoveries stay at least
 * [HLS_SESSION_LOST_MIN_DELAY_MS] apart, measured from the previous one at [lastRecoveryAtMs],
 * as in the web client. A failure that repeats as soon as the recreated session plays (a segment
 * FFmpeg dies on every time) otherwise spent the whole budget in well under a second. The first
 * recovery of an incident runs at once.
 */
fun sessionLostRecoveryDelayMs(lastRecoveryAtMs: Long, nowMs: Long): Long =
    (HLS_SESSION_LOST_MIN_DELAY_MS - (nowMs - lastRecoveryAtMs)).coerceIn(0L, HLS_SESSION_LOST_MIN_DELAY_MS)

/**
 * Whether a mid-play load failure should recreate the session in place rather than surface as
 * a terminal error. A 404 from an ephemeral video HLS playlist/init/segment means "the
 * server-side session evaporated" (idle eviction, restart). A 500 on a segment means FFmpeg
 * died partway through, and the server replaces a failed session on the next manifest
 * request. Sideloaded WebVTT and unrelated endpoints retain ordinary HTTP handling.
 * [recoveries] is how many recreations this incident has already run (see
 * [sessionLostRecoveriesAt]), so a genuinely missing title cannot loop forever.
 */
fun shouldRecoverLostHlsSession(
    responseCode: Int?,
    requestPath: String?,
    recoveries: Int,
): Boolean = recoveries < HLS_SESSION_LOST_MAX_ATTEMPTS &&
    when (responseCode) {
        404 -> isVideoHlsRequestPath(requestPath)
        500 -> isVideoHlsSegmentPath(requestPath)
        else -> false
    }

/** The recoveries a lost session at [nowMs] counts against, given the last one at [lastRecoveryAtMs]. */
fun sessionLostRecoveriesAt(recoveries: Int, lastRecoveryAtMs: Long, nowMs: Long): Int =
    if (nowMs - lastRecoveryAtMs >= HLS_SESSION_LOST_INCIDENT_WINDOW_MS) 0 else recoveries

/** Whether a load failure is the server's end-of-media 404 rather than a lost session. */
fun isPastEndHlsSegment(
    responseCode: Int?,
    requestPath: String?,
    headerFields: Map<out String?, List<String>>?,
): Boolean = responseCode == 404 &&
    isVideoHlsSegmentPath(requestPath) &&
    headerValueFrom(headerFields, HLS_SEGMENT_STATUS_HEADER) == HLS_SEGMENT_STATUS_PAST_END

/**
 * `Retry-After` seconds out of an HTTP header map. HttpURLConnection's map is case-preserving
 * and, despite its non-null declared key type, holds the status line under a null key — so the
 * key stays nullable here and a tolerant scan beats a direct get; null for a missing or
 * non-numeric header.
 */
fun retryAfterSecondsFrom(headerFields: Map<out String?, List<String>>?): Int? =
    headerValueFrom(headerFields, "Retry-After")?.toIntOrNull()

private fun headerValueFrom(headerFields: Map<out String?, List<String>>?, name: String): String? =
    headerFields?.entries
        ?.firstOrNull { it.key?.equals(name, ignoreCase = true) == true }
        ?.value?.firstOrNull()

/**
 * Retry delay for a failed Media3 load of a video HLS asset at [requestPath], or null to fail the
 * load. A 503 means "not encoded yet" or "no capacity", both worth patient retries honoring
 * `Retry-After` rather than Media3's three quick attempts; a segment's gets
 * [HLS_SEGMENT_NOT_READY_MAX_RETRIES] of them, a playlist's the capacity budget. A segment 500
 * fails at once: FFmpeg died, every retry gets the same answer, and only the recovery that
 * recreates the session helps. Other failures retain Media3's own delay only through its normal
 * retry count, and a null default delay preserves Media3's immediate fail-fast classifications.
 * [responseCode] is null for anything that is not a video HLS asset.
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
        responseCode == 500 && segment -> null
        defaultRetryDelayMs == null -> null
        errorCount > defaultRetryCount -> null
        else -> defaultRetryDelayMs
    }
}
