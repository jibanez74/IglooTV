// ExoPlayer's media-source and subtitle surfaces are marked unstable; the engine seam keeps the
// instability from spreading above this package.
@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.playback.hls.HLS_SEEK_SETTLE_MS
import com.igloo.blindpenguincoder.playback.hls.HlsSessionController
import com.igloo.blindpenguincoder.playback.hls.HlsSessionStart
import com.igloo.blindpenguincoder.playback.hls.HlsStartException
import com.igloo.blindpenguincoder.playback.hls.effectivePlaybackMode
import com.igloo.blindpenguincoder.playback.hls.hlsResumeStartSec
import com.igloo.blindpenguincoder.playback.hls.isPastEndHlsSegment
import com.igloo.blindpenguincoder.playback.hls.sessionLostRecoveriesAt
import com.igloo.blindpenguincoder.playback.hls.sessionLostRecoveryDelayMs
import com.igloo.blindpenguincoder.playback.hls.shouldRebaseHlsSeek
import com.igloo.blindpenguincoder.playback.hls.shouldRebasePendingHlsSeek
import com.igloo.blindpenguincoder.playback.hls.shouldRecoverLostHlsSession
import com.igloo.blindpenguincoder.core.network.causeChain
import com.igloo.blindpenguincoder.playback.model.HlsAudioProfile
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import com.igloo.blindpenguincoder.playback.model.VideoPlayerEvent
import com.igloo.blindpenguincoder.playback.model.PlaybackGateResult
import com.igloo.blindpenguincoder.playback.model.SUBTITLES_UNAVAILABLE_MESSAGE
import com.igloo.blindpenguincoder.playback.model.TrackOption
import com.igloo.blindpenguincoder.playback.model.TransportCommand
import com.igloo.blindpenguincoder.playback.model.evaluatePlaybackGate
import com.igloo.blindpenguincoder.playback.model.hlsAudioConversionFor
import com.igloo.blindpenguincoder.playback.model.msToSec
import com.igloo.blindpenguincoder.playback.model.noun
import com.igloo.blindpenguincoder.playback.model.playbackModeLabel
import com.igloo.blindpenguincoder.playback.model.secToMs
import kotlin.math.floor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * The real engine: one ExoPlayer whose source is swapped in place between the direct
 * progressive stream and backend HLS sessions — one player instance means the surface, the
 * MediaSession, and audio focus all survive a quality or audio switch. The renderers keep
 * their default audio configuration — `DefaultAudioSink` negotiates passthrough with the
 * current output route on its own, which is how TrueHD/DTS-HD/Atmos reach a receiver
 * untouched under direct play; nothing here may narrow that.
 *
 * Every position that crosses the engine seam is in absolute movie seconds. An HLS session's
 * media starts at the server-reported actual start; [timelineOffsetSec] holds that offset and
 * this class is the only place it exists.
 */
internal class ExoVideoPlayerEngine(
    context: Context,
    private val request: VideoPlayRequest,
    private val services: VideoPlaybackServices,
) : VideoPlayerEngine {

    private val _events = MutableSharedFlow<VideoPlayerEvent>(replay = ENGINE_EVENT_REPLAY)
    override val events: SharedFlow<VideoPlayerEvent> = _events.asSharedFlow()

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val controller = HlsSessionController(
        media = request.media,
        api = services.hlsSessionApi,
        scope = scope,
        stopScope = services.stopScope,
        videoCodecs = services.hlsVideoCodecs,
    )

    /**
     * Last successfully committed user intent; every seek, audio swap, and recovery asks for it
     * again. Resolved through [resolveModeForAudio] at construction: a Direct request whose track
     * needs audio conversion starts (and reports itself upstream) as Remux from the first frame.
     */
    private var committedRequestedMode = resolveModeForAudio(request.mode, request.audioTypeIndex)
    /** A switch whose manifest has not resolved yet; keeps repeated OK presses idempotent. */
    private var pendingMode: PlaybackMode? = null
    /** What the prepared source actually uses; the Quality menu reports this truth. */
    private var effectiveMode = committedRequestedMode
    override var currentAudioTypeIndex: Int? = request.audioTypeIndex
        private set
    override var currentSubtitleTypeIndex: Int? = request.subtitleTypeIndex
        private set
    /** The HLS session the prepared source plays; null under Direct. */
    private var preparedHlsStart: HlsSessionStart? = null
    /** The subtitle ordinal the prepared HLS source streams; null when it streams none. */
    private var streamedSubtitleTypeIndex: Int? = null
    /**
     * Counts subtitle streams, so a failure reported for a stream an earlier source carried —
     * Media3 reports it off the main thread — cannot drop the track the current one streams.
     */
    private var subtitleStreamGeneration = 0L
    /** The last failure a subtitle stream reported, matched against the player's error. */
    private var subtitleStreamFailure: IOException? = null
    /** A discarded source can report its terminal error after its replacement was prepared. */
    private var droppedSubtitleStreamFailure: IOException? = null
    /** Absolute movie second where the prepared source's own zero sits; 0 for direct play. */
    private var timelineOffsetSec = 0.0
    private var restartJob: Job? = null
    private var restartGeneration = 0L
    /** The HLS session being established, if any; cleared once its source is prepared. */
    private var pendingRestart: PendingRestart? = null
    /** Absolute movie second where playback last came to rest; seeks are measured from here. */
    private var settledAbsoluteSec = 0.0
    /** A rebase waiting out [HLS_SEEK_SETTLE_MS]; the current source plays on meanwhile. */
    private var heldRebaseTargetSec: Double? = null
    private var heldRebaseJob: Job? = null
    /**
     * A system Forward or Back is on its way up to the screen, which adds it to its seek bar. A
     * tick sampled meanwhile still shows where the player was and, collected after the step,
     * would pull the bar back under it: a second quick press then lands where the first did.
     * The screen's seek clears it; a step the screen drops costs the one tick it skips, and
     * nothing carries into the next press.
     */
    private var sessionStepInFlight = false
    private var sessionLostRecoveries = 0
    private var lastSessionLostRecoveryAtMs = 0L
    private var initialSelectionApplied = false
    private val playbackIntent = PlaybackIntent()

    /**
     * A watch room's shared session covers the whole movie from 0 and is everyone's, so this
     * player never starts a session of its own elsewhere: no seek rebases and no resume rewinds.
     * A far seek waits on the room's encoder instead (docs/known-issues.md).
     */
    private val roomSession = request.watchRoomId != null

    private val loadControl = heapBoundedLoadControl()

    private val player: ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(videoPlaybackAudioAttributes, /* handleAudioFocus= */ true)
        .setLoadControl(loadControl)
        .build()

    private val session = buildVideoMediaSession(
        context,
        AbsoluteTimelinePlayer(player),
        request,
        services.progressiveDataSourceFactory,
    )

    private val hlsMediaSourceFactory = DefaultMediaSourceFactory(services.hlsDataSourceFactory)
        .setLoadErrorHandlingPolicy(HlsLoadErrorPolicy())

    private val subtitleView = SubtitleView(context).apply {
        setUserDefaultStyle()
        setUserDefaultTextSize()
        keepScreenOn = true
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            loadControl.playerNeedsData = playbackState == Player.STATE_BUFFERING
            when (playbackState) {
                Player.STATE_READY -> emit(VideoPlayerEvent.Ready(durationSec()))
                Player.STATE_BUFFERING -> emit(VideoPlayerEvent.Buffering)
                Player.STATE_ENDED -> emit(VideoPlayerEvent.Ended)
                else -> Unit
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            emit(VideoPlayerEvent.IsPlayingChanged(isPlaying))
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            emitDesiredPlayWhenReady()
        }

        override fun onTracksChanged(tracks: Tracks) {
            // The pre-swap choice can only be applied once real track groups exist; doing it
            // here re-triggers this callback, which then reports the updated selected flags.
            if (!initialSelectionApplied && tracks.groups.isNotEmpty()) {
                initialSelectionApplied = true
                applySelectionAfterSourceSwap(tracks)
            }
            emit(
                VideoPlayerEvent.TracksChanged(
                    audio = when {
                        isHls -> hlsAudioTrackOptions(request.audioTracks, effectiveAudioOrdinal())
                        else -> audioTrackOptions(tracks)
                    },
                    subtitles = when {
                        isHls -> hlsSubtitleTrackOptions(request.subtitleTracks, currentSubtitleTypeIndex)
                        else -> subtitleTrackOptions(tracks)
                    },
                ),
            )
        }

        override fun onCues(cueGroup: CueGroup) {
            currentCues = cueGroup.cues
            subtitleView.setCues(cueGroup.cues)
        }

        override fun onPlayerError(error: PlaybackException) {
            if (isReportedSubtitleFailure(error, droppedSubtitleStreamFailure)) return
            if (isHls && isSubtitleStreamFailure(error)) {
                dropFailedSubtitleStream()
                return
            }
            if (isHls && endAtPastEndSegment(error)) return
            if (isHls && recoverFromLostHlsSession(error)) return
            transitionToTerminal(errorEvent(error))
        }
    }

    private val ticker = PlaybackTicker(handler) {
        if (!playbackIntent.acceptsCommands) {
            false
        } else {
            // A pending switch leaves the outgoing source frozen, a held rebase leaves it
            // playing, and a system step on its way up has not moved it yet: each is a position
            // that is no longer where the viewer is going, and reporting it snaps the seek bar
            // back and feeds the progress cadence a stale second.
            if (sessionStepInFlight) {
                sessionStepInFlight = false
            } else if (pendingMode == null && heldRebaseTargetSec == null) {
                // A seek turns the player BUFFERING at once, so READY means it has come to rest.
                if (player.playbackState == Player.STATE_READY) {
                    settledAbsoluteSec = currentAbsoluteSec()
                }
                if (player.isReadyOrBuffering) {
                    emit(VideoPlayerEvent.Time(currentAbsoluteSec(), durationSec()))
                }
            }
            true
        }
    }

    private val isHls: Boolean
        get() = effectiveMode != PlaybackMode.Direct

    init {
        player.addListener(listener)
    }

    @Composable
    override fun VideoSurface(modifier: Modifier) {
        Box(modifier = modifier) {
            ContentFrame(
                player = player,
                modifier = Modifier.fillMaxSize(),
                surfaceType = SURFACE_TYPE_SURFACE_VIEW,
                contentScale = ContentScale.Fit,
            )
            AndroidView(
                factory = { subtitleView },
                modifier = Modifier
                    .fillMaxSize()
                    .focusProperties { canFocus = false },
            )
        }
    }

    override fun startPlayback(
        startPositionSec: Double?,
        initialPlayWhenReady: Boolean,
        rewindOnResume: Boolean,
    ) {
        if (!playbackIntent.start(initialPlayWhenReady)) return
        emitDesiredPlayWhenReady()
        // A step from before playback started was dropped; it must not swallow the first tick.
        sessionStepInFlight = false
        ticker.start()
        val targetSec = when {
            !isHls -> startPositionSec ?: 0.0
            // Resuming over HLS rewinds a little; the session then starts right at the target.
            // Only a genuine resume earns it — a reconstruction already knows this visit's own
            // playhead, and rewinding again on every one walks the movie backwards.
            startPositionSec != null && rewindOnResume && !roomSession ->
                hlsResumeStartSec(startPositionSec).toDouble()
            startPositionSec != null -> startPositionSec
            else -> 0.0
        }
        restartInPlace(committedRequestedMode, currentAudioTypeIndex, targetSec)
    }

    override fun play() {
        if (!playbackIntent.play()) return
        emitDesiredPlayWhenReady()
        // A pending switch deliberately holds the outgoing source frozen on screen; resuming it
        // would play media the viewer is already leaving. `prepareSource` applies the intent.
        if (pendingMode != null) return
        player.play()
    }

    override fun pause() {
        if (!playbackIntent.pause()) return
        emitDesiredPlayWhenReady()
        player.pause()
    }

    override fun seekTo(seconds: Double) {
        sessionStepInFlight = false
        if (!playbackIntent.acceptsCommands) return
        val pending = pendingRestart
        when {
            // The frozen source is about to be replaced, so it is no measure: a seek the new
            // session covers only moves where its source will be prepared.
            pending != null -> if (!roomSession && shouldRebasePendingHlsSeek(seconds, pending.startSec)) {
                holdRebase(seconds)
            } else {
                dropHeldRebase()
                pendingRestart = pending.copy(targetSec = seconds)
            }
            !isHls -> player.seekTo(seconds.secToMs())
            !roomSession && shouldRebaseHlsSeek(seconds, timelineOffsetSec, settledAbsoluteSec) ->
                holdRebase(seconds)
            else -> {
                // Back in range: a far target the same run passed through is dropped.
                dropHeldRebase()
                player.seekTo((seconds - timelineOffsetSec).secToMs())
            }
        }
    }

    /**
     * Rebases to [targetSec] once seeking has been quiet for [HLS_SEEK_SETTLE_MS]; a later seek
     * re-arms it. A switch still pending when it fires keeps its mode.
     */
    private fun holdRebase(targetSec: Double) {
        heldRebaseTargetSec = targetSec
        heldRebaseJob?.cancel()
        heldRebaseJob = scope.launch {
            delay(HLS_SEEK_SETTLE_MS)
            heldRebaseJob = null
            heldRebaseTargetSec = null
            restartInPlace(pendingMode ?: committedRequestedMode, currentAudioTypeIndex, targetSec)
        }
    }

    private fun dropHeldRebase() {
        heldRebaseJob?.cancel()
        heldRebaseJob = null
        heldRebaseTargetSec = null
    }

    override fun selectAudioTrack(optionId: String) {
        if (!playbackIntent.acceptsCommands) return
        val hlsOrdinal = parseHlsAudioOptionId(optionId)
        if (hlsOrdinal != null) {
            // Only one audio track exists in an HLS mux; another track is another session.
            if (hlsOrdinal == effectiveAudioOrdinal()) return
            restartInPlace(committedRequestedMode, hlsOrdinal, intendedAbsoluteSec())
            return
        }
        val override = overrideFor(optionId) ?: return
        // Remembered as the type ordinal so the choice survives a later switch into HLS.
        val typeIndex = typeIndexForOptionId(player.currentTracks, C.TRACK_TYPE_AUDIO, optionId)
        typeIndex?.let { currentAudioTypeIndex = it }
        // A track that needs the audio conversion cannot stay under Direct — the restart
        // resolves to Remux with the converted soundtrack instead of an in-place override.
        if (typeIndex != null && conversionFor(typeIndex) != null) {
            restartInPlace(committedRequestedMode, typeIndex, intendedAbsoluteSec())
            return
        }
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(override)
            .build()
    }

    override fun selectSubtitleTrack(optionId: String?) {
        if (!playbackIntent.acceptsCommands) return
        val streamOrdinal = optionId?.let(::parseHlsSubtitleOptionId)
        if (streamOrdinal != null) {
            selectStreamedSubtitle(streamOrdinal)
            return
        }
        val builder = player.trackSelectionParameters.buildUpon()
        if (optionId == null) {
            currentSubtitleTypeIndex = null
            builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            // Resolve the ordinal before committing anything: an id that maps to no wire
            // ordinal must not half-apply, or the remembered choice gets corrupted to null
            // while a track still renders.
            val typeIndex =
                typeIndexForOptionId(player.currentTracks, C.TRACK_TYPE_TEXT, optionId) ?: return
            val override = overrideFor(optionId) ?: return
            currentSubtitleTypeIndex = typeIndex
            builder.setOverrideForType(override)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        }
        player.trackSelectionParameters = builder.build()
    }

    /**
     * Under HLS a subtitle is a stream of its own next to the session. The track the source
     * already streams is turned back on in place; another track means a source that streams it,
     * rebuilt on the same session at the same position.
     */
    private fun selectStreamedSubtitle(typeIndex: Int) {
        currentSubtitleTypeIndex = typeIndex
        val streamedOptionId = subtitleStreamOptionId(player.currentTracks)
        val alreadyStreamed = typeIndex == streamedSubtitleTypeIndex && streamedOptionId != null
        if (!alreadyStreamed) {
            rebuildHlsSourceInPlace()
            return
        }
        val override = overrideFor(requireNotNull(streamedOptionId)) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(override)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
    }

    /**
     * Prepares the current session's source again where the player is, for the subtitle choice
     * as it is now. No new server session: the video keeps its copy or transcode, and a choice
     * cannot fail for want of transcode capacity. A source still being established builds from
     * the current choice already.
     */
    private fun rebuildHlsSourceInPlace() {
        if (pendingRestart != null || heldRebaseTargetSec != null || pendingMode != null) return
        val start = preparedHlsStart ?: return
        initialSelectionApplied = false
        prepareSource(hlsMediaSource(start), player.currentPosition)
    }

    override fun selectPlaybackMode(optionId: String) {
        if (!playbackIntent.acceptsCommands) return
        val picked = PlaybackMode.entries.firstOrNull { it.name == optionId } ?: return
        // Picking Direct with an unreliable track resolves straight to Remux — usually the
        // active mode already, making the press a no-op instead of a wasted session restart.
        val mode = resolveModeForAudio(picked, currentAudioTypeIndex)
        if (mode == pendingMode) return
        if (mode == effectiveMode) {
            if (pendingMode != null) cancelPendingModeSwitch()
            return
        }
        refusalFor(mode)?.let { message ->
            emit(VideoPlayerEvent.ModeRefused(message))
            return
        }
        restartInPlace(mode, currentAudioTypeIndex, intendedAbsoluteSec())
    }

    /**
     * Why this mode cannot start, or null to proceed. The same pre-play gate, over the video and
     * the audio track this session would actually use: switching to Direct is the one in-player
     * choice that can land on a video codec this TV cannot decode, or a track it has no decoder
     * and no passthrough for, and a black screen or silent video is worse than the refusal that
     * names the codec. The mode is never substituted.
     */
    private fun refusalFor(mode: PlaybackMode): String? {
        val gate = evaluatePlaybackGate(
            request = request,
            canPlayVideoMime = services.canPlayVideoMime,
            canPlayAudioMime = services.canPlayAudioMime,
            mode = mode,
            track = effectiveAudioOrdinal()?.let(request.audioTracks::getOrNull),
        )
        return (gate as? PlaybackGateResult.Blocked)?.message
    }

    override fun onHostPaused() {
        if (!playbackIntent.hostPaused()) return
        emitDesiredPlayWhenReady()
        player.pause()
    }

    override fun onHostResumed() {
        if (!playbackIntent.hostResumed()) return
        // Stays paused; resuming a movie that went to standby is the user's call.
    }

    override fun release() {
        if (!playbackIntent.release()) return
        invalidateRestart()
        pendingMode = null
        ticker.stop()
        controller.releaseAndStop()
        scope.cancel()
        // Media3 requires the session gone before its player.
        session.release()
        player.release()
    }

    /**
     * The one path that swaps what the player is playing: initial start, quality switch, HLS
     * audio switch, out-of-window seek, and lost-session recovery all land here. For HLS the
     * swap happens only after the manifest preflight succeeds, so the old media keeps the
     * screen (frozen) through capacity waits instead of going black.
     */
    private fun restartInPlace(
        requestedModeArg: PlaybackMode,
        audioTypeIndex: Int?,
        targetAbsoluteSec: Double,
        startDelayMs: Long = 0L,
        onStart: (() -> Unit)? = null,
    ) {
        if (!playbackIntent.acceptsCommands) return
        // Recovery, keepalive, and seeks re-enter here with the stored intent; resolving again
        // means no entry point can regress into Direct with a track that needs conversion.
        val mode = resolveModeForAudio(requestedModeArg, audioTypeIndex)
        // Every caller passes where the viewer is headed, so a held rebase is answered here.
        val generation = invalidateRestart()
        pendingMode = mode
        currentAudioTypeIndex = audioTypeIndex
        // currentSubtitleTypeIndex is deliberately not reassigned: it is the cross-mode memory
        // of the user's choice, and prepareSource decides per source whether it can render.
        initialSelectionApplied = false
        controller.cancelKeepalive()
        // Freeze the old source while preflight runs without changing transport intent.
        player.pause()
        emit(VideoPlayerEvent.Buffering)
        emitQualityOptions()
        if (mode == PlaybackMode.Direct) {
            // Leaving HLS ends and rotates that generation before Direct can later start HLS.
            controller.releaseAndStop()
            effectiveMode = PlaybackMode.Direct
            timelineOffsetSec = 0.0
            preparedHlsStart = null
            prepareSource(directMediaSource(), targetAbsoluteSec.secToMs())
            committedRequestedMode = mode
            pendingMode = null
            emitQualityOptions()
            return
        }
        val profileId = requireNotNull(mode.hlsProfileId)
        val startSec = floor(targetAbsoluteSec).toInt().coerceAtLeast(0)
        pendingRestart = PendingRestart(startSec, targetAbsoluteSec)
        // Reserve synchronously so selecting Direct again can rotate even before launch runs.
        controller.reserveGeneration()
        restartJob = scope.launch {
            try {
                // A spaced-out recovery waits here, cancellable like the rest of the restart.
                if (startDelayMs > 0) delay(startDelayMs)
                onStart?.invoke()
                val start = controller.start(
                    profileId = profileId,
                    audioTypeIndex = audioTypeIndex ?: request.effectiveAudioTypeIndex,
                    audioProfile = conversionFor(audioTypeIndex),
                    startSec = startSec,
                ) { message ->
                    if (isRestartCurrent(generation)) {
                        emit(VideoPlayerEvent.StatusMessage(message))
                    }
                }
                if (!isRestartCurrent(generation)) return@launch
                effectiveMode = effectivePlaybackMode(mode, start.effectiveProfileId)
                timelineOffsetSec = start.actualStartSec
                // Seeks made during the preflight may have moved the target within the session.
                val targetSec = pendingRestart?.targetSec ?: targetAbsoluteSec
                val relativeMs = (targetSec - start.actualStartSec).coerceAtLeast(0.0).secToMs()
                preparedHlsStart = start
                prepareSource(hlsMediaSource(start), relativeMs)
                committedRequestedMode = mode
                pendingMode = null
                controller.startKeepalive(::onKeepaliveSessionLost)
                emitQualityOptions()
            } catch (failure: HlsStartException) {
                failRestart(generation, failure.message ?: "Playback failed.", failure.unauthorized)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                // The repository deliberately rethrows programming errors rather than dressing
                // them as transport failures. They still belong on the error surface: this scope
                // has no exception handler, so an escape would kill the app mid-movie.
                val detail = failure.message?.let { " ($it)" }.orEmpty()
                failRestart(generation, "Playback failed$detail.")
            } finally {
                if (restartGeneration == generation) {
                    pendingMode = null
                    pendingRestart = null
                    restartJob = null
                }
            }
        }
    }

    private fun prepareSource(source: MediaSource, positionMs: Long) {
        if (!playbackIntent.acceptsCommands) return
        // With no subtitle chosen the text renderer goes off outright and any stale override is
        // dropped, so Media3 never auto-selects a track the container flags.
        val subtitleOn = currentSubtitleTypeIndex != null
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitleOn)
            .apply { if (!subtitleOn) clearOverridesOfType(C.TRACK_TYPE_TEXT) }
            .build()
        player.setMediaSource(source, positionMs)
        player.playWhenReady = playbackIntent.shouldPlay
        player.prepare()
        settledAbsoluteSec = timelineOffsetSec + positionMs.msToSec()
    }

    /** Selecting the active row is an explicit cancellation of a different pending switch. */
    private fun cancelPendingModeSwitch() {
        // Seeks made during the switch went with it; playback stays where the old source is.
        invalidateRestart()
        val canceledWhileDirect = effectiveMode == PlaybackMode.Direct
        pendingMode = null
        if (canceledWhileDirect) {
            // The unused HLS preflight may already have reached the backend; stop and rotate it.
            controller.releaseAndStop()
        } else {
            // The abandoned preflight may also have started a new-profile session server-side.
            // It cannot be stopped from here — stop is keyed by the shared session UUID, so it
            // would take the live session with it; the server's idle TTL is what reaps it.
            controller.startKeepalive(::onKeepaliveSessionLost)
        }
        player.playWhenReady = playbackIntent.shouldPlay
        emit(VideoPlayerEvent.StatusMessage(null))
        emitQualityOptions()
        // A track picked while the switch was pending waited for the new source. The old one
        // stays, so it streams the pick now; None needed no wait, as it applies in place.
        val picked = currentSubtitleTypeIndex
        if (isHls && picked != null && picked != streamedSubtitleTypeIndex) rebuildHlsSourceInPlace()
    }

    private fun rollbackPendingMode() {
        pendingMode = null
        emitQualityOptions()
    }

    /**
     * Abandons any in-flight restart along with the seek targets it carried, and returns the new
     * generation every restart coroutine checks before it touches the player.
     */
    private fun invalidateRestart(): Long {
        restartJob?.cancel()
        restartJob = null
        pendingRestart = null
        dropHeldRebase()
        return ++restartGeneration
    }

    private fun isRestartCurrent(generation: Long): Boolean =
        playbackIntent.acceptsCommands && restartGeneration == generation

    private fun failRestart(generation: Long, message: String, unauthorized: Boolean = false) {
        if (!isRestartCurrent(generation)) return
        rollbackPendingMode()
        transitionToTerminal(VideoPlayerEvent.Error(message, unauthorized))
    }

    private fun directMediaSource(): MediaSource =
        ProgressiveMediaSource.Factory(services.progressiveDataSourceFactory)
            .createMediaSource(
                MediaItem.Builder()
                    .setUri(services.directStreamUrl(request.media))
                    .setMimeType(request.mimeType)
                    .setMediaMetadata(videoMediaMetadata(request))
                    .build(),
            )

    /**
     * The session's playlist, merged with the chosen subtitle track's stream when there is one.
     * The playlist itself never carries subtitles, and only the chosen track is streamed, so a
     * session without subtitles costs the server nothing for them.
     */
    private fun hlsMediaSource(start: HlsSessionStart): MediaSource {
        val session = hlsMediaSourceFactory.createMediaSource(
            MediaItem.Builder()
                .setUri(start.playlistUrl)
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .setMediaMetadata(videoMediaMetadata(request))
                // A remux session is a live EVENT playlist until FFmpeg finishes; pinning the
                // speed stops ExoPlayer's live catch-up from subtly fast-forwarding the movie.
                .setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setMinPlaybackSpeed(1f)
                        .setMaxPlaybackSpeed(1f)
                        .build(),
                )
                .build(),
        )
        streamedSubtitleTypeIndex = currentSubtitleTypeIndex
        subtitleStreamGeneration++
        subtitleStreamFailure = null
        val typeIndex = streamedSubtitleTypeIndex ?: return session
        val generation = subtitleStreamGeneration
        // Its `start` is the session's actual start, which puts the stream's packets on the
        // session's timeline.
        val subtitles = subtitleStreamSource(
            url = services.hlsSessionApi.subtitleStreamUrl(request.media, typeIndex, start.actualStartSec),
            dataSourceFactory = services.hlsDataSourceFactory,
            onLoadFailed = { failure ->
                handler.post { onSubtitleStreamFailed(generation, failure) }
            },
        )
        return MergingMediaSource(session, subtitles)
    }

    private fun onSubtitleStreamFailed(generation: Long, failure: IOException) {
        if (!playbackIntent.acceptsCommands || generation != subtitleStreamGeneration) return
        subtitleStreamFailure = failure
        dropFailedSubtitleStream()
    }

    /**
     * A subtitle stream that fails costs the subtitles, never the movie: the track is dropped
     * and the session's source prepared again without it, where the player is.
     */
    private fun dropFailedSubtitleStream() {
        if (streamedSubtitleTypeIndex == null) return
        subtitleStreamFailure?.let { droppedSubtitleStreamFailure = it }
        currentSubtitleTypeIndex = null
        emit(VideoPlayerEvent.StatusMessage(SUBTITLES_UNAVAILABLE_MESSAGE))
        rebuildHlsSourceInPlace()
    }

    /**
     * Whether [error] came from the subtitle stream: the failure its load policy reported, an
     * HTTP failure on its URL, or the text renderer choking on what it delivered. A failed text
     * load surfaces only when the player next rebuffers, so the policy's report is the first
     * signal and this is the backstop.
     */
    private fun isSubtitleStreamFailure(error: PlaybackException): Boolean {
        if (streamedSubtitleTypeIndex == null) return false
        if (isReportedSubtitleFailure(error, subtitleStreamFailure)) return true
        val requestPath = error.causeChain()
            .filterIsInstance<HttpDataSource.HttpDataSourceException>()
            .firstOrNull()
            ?.requestPath
        if (requestPath != null && SUBTITLE_STREAM_PATH.containsMatchIn(requestPath)) return true
        val rendererFormat = (error as? ExoPlaybackException)
            ?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }
            ?.rendererFormat
        return rendererFormat != null &&
            MimeTypes.getTrackType(rendererFormat.sampleMimeType) == C.TRACK_TYPE_TEXT
    }

    private fun applySelectionAfterSourceSwap(tracks: Tracks) {
        val builder = player.trackSelectionParameters.buildUpon()
        if (!isHls) {
            currentAudioTypeIndex
                ?.let { trackOptionId(tracks, C.TRACK_TYPE_AUDIO, it) }
                ?.let { overrideFor(it, tracks) }
                ?.let(builder::setOverrideForType)
        }
        // Under HLS the chosen track is the streamed group; under Direct the container's Nth
        // text group. A null option id leaves prepareSource's choice in force.
        currentSubtitleTypeIndex
            ?.let { subtitleOptionIdFor(tracks, it) }
            ?.let { overrideFor(it, tracks) }
            ?.let {
                builder.setOverrideForType(it)
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            }
        player.trackSelectionParameters = builder.build()
    }

    /** Direct exposes the container's Nth text group; HLS streams the chosen one alone. */
    private fun subtitleOptionIdFor(tracks: Tracks, typeIndex: Int): String? = when {
        isHls -> subtitleStreamOptionId(tracks)
        else -> trackOptionId(tracks, C.TRACK_TYPE_TEXT, typeIndex)
    }

    /** The concrete audio ordinal an HLS session would use right now. */
    private fun effectiveAudioOrdinal(): Int? =
        currentAudioTypeIndex ?: request.effectiveAudioTypeIndex

    /**
     * The server-side conversion the track with this ordinal needs, or null for legacy audio
     * handling or a video-only movie.
     */
    private fun conversionFor(audioTypeIndex: Int?): HlsAudioProfile? = hlsAudioConversionFor(
        (audioTypeIndex ?: request.effectiveAudioTypeIndex)?.let(request.audioTracks::getOrNull),
    )

    /**
     * Direct with a track that needs conversion becomes Remux — the video plays as-is while
     * the server converts the soundtrack; every other combination is the user's ask untouched.
     */
    private fun resolveModeForAudio(mode: PlaybackMode, audioTypeIndex: Int?): PlaybackMode =
        if (mode == PlaybackMode.Direct && conversionFor(audioTypeIndex) != null) {
            PlaybackMode.Remux
        } else {
            mode
        }

    /** The in-player menu exposes the same normative seven-mode contract as pre-play settings. */
    private fun emitQualityOptions() {
        val options = PlaybackMode.entries
            .map { TrackOption(id = it.name, label = playbackModeLabel(it), selected = it == effectiveMode) }
        emit(
            VideoPlayerEvent.QualityOptionsChanged(
                options,
                pendingMode ?: committedRequestedMode,
            ),
        )
    }

    private fun onKeepaliveSessionLost() {
        if (!playbackIntent.acceptsCommands) return
        controller.noteSessionLost()
        restartInPlace(committedRequestedMode, currentAudioTypeIndex, intendedAbsoluteSec())
    }

    /**
     * The server's end-of-media 404 ends playback like STATE_ENDED would. Media3 raises a load
     * error only once the buffer before it has played out, so nothing the viewer could still
     * watch is cut off.
     */
    private fun endAtPastEndSegment(error: PlaybackException): Boolean {
        val http = httpErrorCause(error)
        if (!isPastEndHlsSegment(http?.responseCode, http?.requestPath, http?.headerFields)) {
            return false
        }
        emit(VideoPlayerEvent.Ended)
        return true
    }

    /**
     * A recoverable load failure restarts the session in place at the current position via the
     * manifest preflight in [restartInPlace]; the decision itself lives in
     * [shouldRecoverLostHlsSession], and the budget per incident in [sessionLostRecoveriesAt].
     */
    private fun recoverFromLostHlsSession(error: PlaybackException): Boolean {
        val http = httpErrorCause(error)
        val nowMs = SystemClock.elapsedRealtime()
        sessionLostRecoveries =
            sessionLostRecoveriesAt(sessionLostRecoveries, lastSessionLostRecoveryAtMs, nowMs)
        if (
            !shouldRecoverLostHlsSession(
                responseCode = http?.responseCode,
                requestPath = http?.requestPath,
                recoveries = sessionLostRecoveries,
            )
        ) return false
        val delayMs = sessionLostRecoveryDelayMs(lastSessionLostRecoveryAtMs, nowMs)
        sessionLostRecoveries++
        // The spacing to the next recovery counts from when this one actually runs: the
        // planned start covers a failure during the wait, and the restart records the real
        // one, since a delay can resume late but never early.
        lastSessionLostRecoveryAtMs = nowMs + delayMs
        controller.noteSessionLost()
        restartInPlace(
            pendingMode ?: committedRequestedMode,
            currentAudioTypeIndex,
            intendedAbsoluteSec(),
            startDelayMs = delayMs,
            onStart = { lastSessionLostRecoveryAtMs = SystemClock.elapsedRealtime() },
        )
        return true
    }

    private fun overrideFor(
        optionId: String,
        tracks: Tracks = player.currentTracks,
    ): TrackSelectionOverride? = resolveTrackOption(tracks, optionId)
        ?.let { (group, trackIndex) -> TrackSelectionOverride(group.mediaTrackGroup, trackIndex) }

    private fun currentAbsoluteSec(): Double =
        player.currentPosition.msToSec() + timelineOffsetSec

    /**
     * Where the viewer is headed: a held rebase's target, then a pending session's, then the
     * playhead. A switch or recovery made mid-seek, or a relative seek built on one, starts there
     * rather than from a source that is about to be replaced.
     */
    private fun intendedAbsoluteSec(): Double =
        heldRebaseTargetSec ?: pendingRestart?.targetSec ?: currentAbsoluteSec()

    /**
     * Under HLS the player only ever sees one session's window, so the movie's real duration
     * comes from the request; the playlist-derived value is a fallback for the rare movie row
     * without one.
     */
    private fun durationSec(): Double {
        val playerDuration = player.durationSecOrNull()
        return when {
            isHls -> request.durationSec ?: playerDuration?.plus(timelineOffsetSec) ?: 0.0
            else -> playerDuration ?: 0.0
        }
    }

    private fun errorEvent(error: PlaybackException): VideoPlayerEvent.Error {
        val failure = error.toPlaybackFailure(isHls = isHls, mediaNoun = request.media.noun)
        return VideoPlayerEvent.Error(failure.message, failure.unauthorized)
    }

    private fun emit(event: VideoPlayerEvent) {
        if (playbackIntent.released) return
        _events.tryEmit(event)
    }

    private fun emitDesiredPlayWhenReady() {
        emit(VideoPlayerEvent.PlayWhenReadyChanged(playbackIntent.shouldPlay))
    }

    /**
     * One terminal boundary for player and HLS-start failures. The surface and session object
     * stay alive for the error screen, but all loading, transport, keepalive, and backend work
     * stops until the screen creates a fresh engine for an explicit Retry.
     */
    private fun transitionToTerminal(error: VideoPlayerEvent.Error) {
        if (!playbackIntent.failTerminal()) return
        invalidateRestart()
        pendingMode = null
        ticker.stop()
        controller.releaseAndStop()
        player.stop()
        player.clearMediaItems()
        emitDesiredPlayWhenReady()
        emit(error)
    }

    /**
     * [IntentRoutingPlayer] shifted onto the absolute movie timeline, so the system's
     * now-playing surface and Assistant seeks agree with the on-screen seek bar. Its transport
     * goes up to the screen as [VideoPlayerEvent.SessionTransport] and
     * [VideoPlayerEvent.SessionSeekBy] instead of acting here: the screen runs it through the
     * same controls a press does, which then come back down to [play], [pause] and [seekTo] and
     * the rebase logic behind it.
     */
    private inner class AbsoluteTimelinePlayer(player: Player) : IntentRoutingPlayer(
        player,
        playbackIntent,
        onPlay = { sessionTransport(TransportCommand.Play) },
        onPause = { sessionTransport(TransportCommand.Pause) },
    ) {
        private val offsetMs: Long
            get() = timelineOffsetSec.secToMs()

        override fun getCurrentPosition(): Long = super.getCurrentPosition() + offsetMs
        override fun getContentPosition(): Long = super.getContentPosition() + offsetMs
        override fun getBufferedPosition(): Long = super.getBufferedPosition() + offsetMs

        override fun getDuration(): Long =
            durationSec().takeIf { it > 0.0 }?.secToMs() ?: super.getDuration()

        override fun getContentDuration(): Long = getDuration()

        override fun seekTo(positionMs: Long) {
            sessionTransport(TransportCommand.SeekTo(positionMs.msToSec()))
        }

        override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
            sessionTransport(TransportCommand.SeekTo(positionMs.msToSec()))
        }

        override fun seekBack() = sessionSeekBy((-seekBackIncrement).msToSec())

        override fun seekForward() = sessionSeekBy(seekForwardIncrement.msToSec())

    }

    private fun sessionTransport(command: TransportCommand) = emit(VideoPlayerEvent.SessionTransport(command))

    private fun sessionSeekBy(deltaSec: Double) {
        sessionStepInFlight = true
        emit(VideoPlayerEvent.SessionSeekBy(deltaSec))
    }

    /** Instrumentation seam: the player the system's media controls and Assistant drive. */
    internal val sessionPlayer: Player get() = session.player

    /** Instrumentation seam: the deterministic subtitle off/on contract is asserted on these. */
    internal val currentTrackSelectionParameters get() = player.trackSelectionParameters

    /** Instrumentation seam: the tracks the prepared source exposes, and which are selected. */
    internal val currentTracks get() = player.currentTracks

    /** Instrumentation seam: the cues on screen now. */
    internal var currentCues: List<androidx.media3.common.text.Cue> = emptyList()
        private set

    private companion object {
        val SUBTITLE_STREAM_PATH = Regex("/subtitles/[0-9]+/stream\\.mkv$")
    }

    /** A session being established from [startSec] whose source will be prepared at [targetSec]. */
    private data class PendingRestart(val startSec: Int, val targetSec: Double)
}

