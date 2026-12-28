package com.igloo.blindpenguincoder.playback.hls

import com.igloo.blindpenguincoder.data.model.WatchRoomStream
import com.igloo.blindpenguincoder.playback.model.HLS_AUDIO_CONVERSION_UNAVAILABLE_MESSAGE
import com.igloo.blindpenguincoder.playback.model.HLS_RECONNECTING_MESSAGE
import com.igloo.blindpenguincoder.playback.model.HLS_WAITING_FOR_CAPACITY_MESSAGE
import com.igloo.blindpenguincoder.playback.model.HlsAudioProfile
import com.igloo.blindpenguincoder.playback.model.PLAYBACK_SERVER_BUSY_MESSAGE
import com.igloo.blindpenguincoder.playback.model.PLAYBACK_SESSION_LOST_MESSAGE
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

interface HlsSessionApi {
    /** [keepalive]: a refresh-only ping that never creates a session. */
    suspend fun fetchHlsManifest(spec: HlsSessionSpec, keepalive: Boolean = false): HlsManifestResult
    suspend fun stopHlsSession(media: PlaybackMediaRef, sessionUuid: String)
    fun hlsPlaylistUrl(spec: HlsSessionSpec): String
    fun subtitleStreamUrl(media: PlaybackMediaRef, trackIndex: Int, startSec: Double): String
}

class HlsStartException(message: String, val unauthorized: Boolean = false) : Exception(message)

/**
 * The `playback_session` UUID is reused across restarts so the backend evicts the previous session
 * on commit.
 */
class HlsSessionController(
    private val media: PlaybackMediaRef,
    private val api: HlsSessionApi,
    private val scope: CoroutineScope,
    /** App-lifetime scope; the stop POST must survive the engine's release. */
    private val stopScope: CoroutineScope,
    sessionUuid: String = UUID.randomUUID().toString(),
    private val videoCodecs: suspend () -> String? = { null },
    private val elapsedMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    /** What was spent on retries and on waiting for the server; see [start] for how long it counts. */
    private class StartBudget {
        var spentMs = 0L
            private set
        var busyAttempts = 0
        var lostAttempts = 0
        private var runningStarts = 0
        private var countedUntilMs = 0L

        /** A replaced start can still be unwinding when the next one begins; time both ran counts once. */
        fun noteRunning(change: Int, nowMs: Long) {
            if (runningStarts > 0) spentMs += nowMs - countedUntilMs
            countedUntilMs = nowMs
            runningStarts += change
        }
    }

    private var sessionUuid: String = sessionUuid
    private var currentSpec: HlsSessionSpec? = null
    private var manifestRequestIssued = false
    private var reload = 0
    private var keepaliveJob: Job? = null
    private var generation = 0L
    private var generationReserved = false
    private var unfinishedStart: StartBudget? = null

    /** Marks this UUID as owned by a pending HLS transition before its coroutine is dispatched. */
    fun reserveGeneration() {
        generationReserved = true
    }

    /** The started session has delivered: the next start has a budget of its own. */
    fun notePlayable() {
        unfinishedStart = null
    }

    /**
     * In a room's named window it goes on with what is left of the budget since the last
     * [notePlayable], so a room that keeps moving on, or whose files keep failing, is not waited
     * for without end.
     */
    suspend fun start(
        profileId: String,
        audioTypeIndex: Int?,
        audioProfile: HlsAudioProfile?,
        startSec: Int,
        playOffsetSec: Int? = null,
        roomStream: WatchRoomStream? = null,
        onStatus: (String?) -> Unit = {},
    ): HlsSessionStart {
        reserveGeneration()
        val startGeneration = generation
        val startUuid = sessionUuid
        val budget = unfinishedStart?.takeIf { roomStream != null } ?: StartBudget()
        unfinishedStart = budget
        budget.noteRunning(+1, elapsedMs())
        // Attempt budgets bound retries, not time: a server that never answers spends the
        // request timeout on each one.
        return try {
            withTimeout(HLS_START_TOTAL_BUDGET_MS - budget.spentMs) {
                startLoop(
                    startGeneration, startUuid, profileId, audioTypeIndex, audioProfile,
                    startSec, playOffsetSec, roomStream, budget, onStatus,
                )
            }
        } catch (_: TimeoutCancellationException) {
            throw HlsStartException(PLAYBACK_SERVER_BUSY_MESSAGE)
        } finally {
            budget.noteRunning(-1, elapsedMs())
        }
    }

    private suspend fun startLoop(
        startGeneration: Long,
        startUuid: String,
        profileId: String,
        audioTypeIndex: Int?,
        requestedAudioProfile: HlsAudioProfile?,
        startSec: Int,
        playOffsetSec: Int?,
        requestedRoomStream: WatchRoomStream?,
        budget: StartBudget,
        onStatus: (String?) -> Unit,
    ): HlsSessionStart {
        var audioProfile = requestedAudioProfile
        var roomStream = requestedRoomStream
        val declaredVideoCodecs = videoCodecs()
        while (true) {
            ensureCurrent(startGeneration, startUuid)
            val spec = HlsSessionSpec(
                media = media,
                profileId = profileId,
                audioTypeIndex = audioTypeIndex,
                startSec = startSec,
                sessionUuid = startUuid,
                reload = reload,
                audioProfile = audioProfile,
                videoCodecs = declaredVideoCodecs,
                playOffsetSec = playOffsetSec,
                roomStream = roomStream,
            )
            manifestRequestIssued = true
            val result = api.fetchHlsManifest(spec)
            ensureCurrent(startGeneration, startUuid)
            when (result) {
                is HlsManifestResult.Ready -> {
                    currentSpec = spec
                    onStatus(null)
                    return HlsSessionStart(
                        effectiveProfileId = result.effectiveProfileId,
                        actualStartSec = result.actualStartSec,
                        playlistUrl = api.hlsPlaylistUrl(spec),
                        roomStream = roomStream,
                    )
                }
                is HlsManifestResult.Busy -> {
                    budget.busyAttempts++
                    val delayMs = capacityRetryDelayMs(budget.busyAttempts, result.retryAfterSec)
                        ?: throw HlsStartException(PLAYBACK_SERVER_BUSY_MESSAGE)
                    onStatus(HLS_WAITING_FOR_CAPACITY_MESSAGE)
                    delay(delayMs)
                }
                is HlsManifestResult.Lost -> {
                    budget.lostAttempts++
                    reload++
                    val delayMs = sessionLostRetryDelayMs(budget.lostAttempts)
                        ?: throw HlsStartException(PLAYBACK_SESSION_LOST_MESSAGE)
                    onStatus(HLS_RECONNECTING_MESSAGE)
                    delay(delayMs)
                }
                is HlsManifestResult.Moved -> {
                    if (++budget.lostAttempts > HLS_SESSION_LOST_MAX_ATTEMPTS) {
                        throw HlsStartException(PLAYBACK_SESSION_LOST_MESSAGE)
                    }
                    roomStream = result.stream
                }
                is HlsManifestResult.Failed ->
                    // A 400/422 on the conversion pair: retry once with legacy audio. The
                    // profile drops for good, so it cannot loop.
                    if (result.rejectedRequest && audioProfile != null) {
                        audioProfile = null
                        onStatus(HLS_AUDIO_CONVERSION_UNAVAILABLE_MESSAGE)
                    } else {
                        throw HlsStartException(result.message, result.unauthorized)
                    }
            }
        }
    }

    /** The next [start] busts caches with a fresh reload. */
    fun noteSessionLost() {
        reload++
    }

    /**
     * Keeps the server's 5-minute idle TTL alive while paused. Refresh-only: a plain request would
     * recreate an evicted session at its old start; the 404 instead lets the engine rebase.
     */
    fun startKeepalive(onSessionLost: () -> Unit) {
        keepaliveJob?.cancel()
        val keepaliveGeneration = generation
        val keepaliveUuid = sessionUuid
        keepaliveJob = scope.launch {
            while (true) {
                delay(HLS_KEEPALIVE_INTERVAL_MS)
                if (!isCurrent(keepaliveGeneration, keepaliveUuid)) return@launch
                val spec = currentSpec ?: continue
                // A throwing tick must not end the loop or reach the scope's uncaught handler.
                val result = try {
                    api.fetchHlsManifest(spec, keepalive = true)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    continue
                }
                if (!isCurrent(keepaliveGeneration, keepaliveUuid)) return@launch
                when (result) {
                    is HlsManifestResult.Lost -> onSessionLost()
                    else -> Unit
                }
            }
        }
    }

    fun cancelKeepalive() {
        keepaliveJob?.cancel()
        keepaliveJob = null
    }

    /**
     * Rotating before the stop POST launches means a delayed old stop never hits a later session.
     */
    fun releaseAndStop() {
        cancelKeepalive()
        if (!generationReserved) return
        val stoppedUuid = sessionUuid
        val shouldStopServer = manifestRequestIssued
        generation++
        currentSpec = null
        manifestRequestIssued = false
        reload = 0
        generationReserved = false
        sessionUuid = UUID.randomUUID().toString()
        if (shouldStopServer) {
            stopScope.launch {
                try {
                    api.stopHlsSession(media, stoppedUuid)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    // Best effort. The server expires idle sessions if the stop request fails.
                }
            }
        }
    }

    private fun ensureCurrent(expectedGeneration: Long, expectedUuid: String) {
        if (!isCurrent(expectedGeneration, expectedUuid)) {
            throw CancellationException("HLS session generation was invalidated")
        }
    }

    private fun isCurrent(expectedGeneration: Long, expectedUuid: String): Boolean =
        generation == expectedGeneration && sessionUuid == expectedUuid
}
