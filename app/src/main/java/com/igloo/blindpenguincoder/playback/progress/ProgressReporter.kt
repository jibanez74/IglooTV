package com.igloo.blindpenguincoder.playback.progress

import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.data.model.UpdateWatchProgressRequest
import com.igloo.blindpenguincoder.data.model.WatchedData
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.model.clampSecondsToDuration
import java.util.UUID

/** Web parity; [MIN_POSITION_SEC] is the server's own continue-watching floor. */
internal fun shouldSaveProgress(
    playedSec: Double,
    positionSec: Double,
    durationSec: Double,
    secondsSinceLastSave: Double?,
): Boolean = playedSec >= MIN_PLAYED_SEC &&
    positionSec >= MIN_POSITION_SEC &&
    durationSec > 0.0 &&
    (secondsSinceLastSave == null || secondsSinceLastSave >= SAVE_INTERVAL_SEC)

/**
 * No actual-playback floor: resuming near the end and leaving seconds later must still mark it
 * finished.
 */
internal fun shouldPersistProgress(
    positionSec: Double,
    durationSec: Double,
): Boolean = positionSec.isFinite() &&
    durationSec.isFinite() &&
    durationSec > 0.0 &&
    positionSec >= 0.0 &&
    (positionSec >= MIN_POSITION_SEC || positionSec / durationSec >= COMPLETION_RATIO)

/**
 * Server upsert: within one session only a strictly higher sequence wins, so every attempt (a retry
 * of the same position included) takes a fresh `++sequence` or it could lose to the one it retries.
 */
internal class ProgressReporter(
    val media: PlaybackMediaRef,
    private val save: suspend (PlaybackMediaRef, UpdateWatchProgressRequest) ->
    ApiResult<WatchedData>,
    val sessionId: String = UUID.randomUUID().toString(),
) {
    private var sequence = 0L

    suspend fun saveNow(
        positionSec: Double,
        durationSec: Double,
    ): ApiResult<WatchedData> {
        if (durationSec <= 0.0) {
            return ApiResult.Failure(AppError.Validation("Playback duration is not available."))
        }
        val request = UpdateWatchProgressRequest(
            progressSec = clampSecondsToDuration(positionSec, durationSec),
            durationSec = durationSec,
            saveSessionId = sessionId,
            saveSequence = ++sequence,
        )
        return save(media, request)
    }
}

internal const val SAVE_INTERVAL_SEC = 15.0
internal const val MIN_PLAYED_SEC = 15.0
internal const val MIN_POSITION_SEC = 30.0

/** Past this ratio the server marks the title watched instead of storing progress. */
internal const val COMPLETION_RATIO = 0.95

internal const val MAX_TICK_DELTA_SEC = 2.0

internal const val FLUSH_DEDUPE_SEC = 1.0
