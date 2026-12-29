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
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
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
import com.igloo.blindpenguincoder.data.model.WatchRoomStream
import com.igloo.blindpenguincoder.playback.hls.HLS_SEEK_SETTLE_MS
import com.igloo.blindpenguincoder.playback.hls.HlsSessionController
import com.igloo.blindpenguincoder.playback.hls.HlsSessionStart
import com.igloo.blindpenguincoder.playback.hls.HlsStartException
import com.igloo.blindpenguincoder.playback.hls.RoomStreamStep
import com.igloo.blindpenguincoder.playback.hls.effectivePlaybackMode
import com.igloo.blindpenguincoder.playback.hls.hlsPlayOffsetSec
import com.igloo.blindpenguincoder.playback.hls.hlsResumeStartSec
import com.igloo.blindpenguincoder.playback.hls.isPastEndHlsSegment
import com.igloo.blindpenguincoder.playback.hls.roomStreamStep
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
import com.igloo.blindpenguincoder.playback.model.RoomPlayback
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

/**
 * Every position crossing the engine seam is in absolute movie seconds; [timelineOffsetSec] holds
 * the
 * HLS session's start. Keep the default audio config: DefaultAudioSink negotiates passthrough
 * itself.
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

    private var committedRequestedMode = resolveModeForAudio(request.mode, request.audioTypeIndex)
    /** A switch whose manifest has not resolved yet; keeps repeated OK presses idempotent. */
    private var pendingMode: PlaybackMode? = null
    private var effectiveMode = committedRequestedMode
    override var currentAudioTypeIndex: Int? = request.audioTypeIndex
        private set
    override var currentSubtitleTypeIndex: Int? = request.subtitleTypeIndex
        private set
    /** The session in use; its source can still be waiting for the room, see [sourceAwaitsRoom]. */
    private var preparedHlsStart: HlsSessionStart? = null
    private val sessionStartSec: Double get() = preparedHlsStart?.actualStartSec ?: 0.0
    private val subtitles = SubtitleFailureRecovery()
    /** Absolute movie second where the installed source's own zero sits; 0 for direct play. */
    private var timelineOffsetSec = 0.0
    private var restartJob: Job? = null
    private var restartGeneration = 0L
    private var pendingRestart: PendingRestart? = null
    /** Absolute movie second where playback last came to rest; seeks are measured from here. */
    private var settledAbsoluteSec = 0.0
    private var heldRebaseTargetSec: Double? = null
    private var heldRebaseJob: Job? = null
    // A system Forward/Back on its way up to the screen's seek bar: a tick sampled meanwhile would
    // pull the bar back, and a quick second press would land where the first did.
    private var sessionStepInFlight = false
    private var sessionLostRecoveries = 0
    private var lastSessionLostRecoveryAtMs = 0L
    /** Whether the prepared source's first tracks have been given the remembered choices. */
    private var initialSelectionApplied = false
    private var roomSubtitleIsBitmap = request.subtitleIsBitmap
    private var roomSubtitleChoice = 0
    private var openedRoomSubtitleChoice = 0
    // Read on Media3's loading threads.
    @Volatile
    private var openedRoomSubtitle = 0
    private val playbackIntent = PlaybackIntent()

    // A watch room's shared session is everyone's and the server alone moves it: never rebase a
    // seek or rewind a resume.
    private val roomSession = request.watchRoomId != null
    /** What the room last asked for. */
    private var room: RoomPlayback? = null
    override var sourceSettingsVersion = 0L
        private set
    /** The window of that session in use or being opened; null when the server names none. */
    private var roomStream: WatchRoomStream? = null
    /** A held seek only the room can place; the picture rests until its answer. */
    private val awaitingRoom: Boolean get() = roomStream != null && heldRebaseTargetSec != null
    /** The window is open but not on screen: the viewer sought while it loaded. */
    private var sourceAwaitsRoom = false
    /** The source in the player is not the room's window any more, or not yet. */
    private val roomSourceOutgoing: Boolean
        get() = roomStream != null && (pendingRestart != null || sourceAwaitsRoom)
    /** The window already loaded a second time for its start; see [seekTo]. */
    private var startCheckedWindow: Long? = null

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
            // Left by the room or its viewer: that it ends or is ready says nothing about the film.
            val left = roomSourceOutgoing || awaitingRoom
            when (playbackState) {
                Player.STATE_READY -> {
                    if (!roomSourceOutgoing) controller.notePlayable()
                    if (!left) emit(VideoPlayerEvent.Ready(durationSec()))
                }
                Player.STATE_BUFFERING -> emit(VideoPlayerEvent.Buffering)
                Player.STATE_ENDED -> if (!left) emit(VideoPlayerEvent.Ended)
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
            when {
                // Its subtitles would be opened for nothing; the next source brings the room's.
                roomSourceOutgoing -> Unit
                // Track overrides need real groups; applying one re-triggers this callback.
                !initialSelectionApplied && tracks.groups.isNotEmpty() -> {
                    initialSelectionApplied = true
                    applySelectionAfterSourceSwap(tracks)
                }
                roomSession -> settleRoomSubtitle(tracks)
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
            if (!playbackIntent.acceptsCommands) return
            // Asking for the room's new window ends the one still on screen.
            if (roomSourceOutgoing) return
            subtitleFailureStream(error)?.let { stream ->
                recoverSubtitle(stream, playerIdle = player.playbackState == Player.STATE_IDLE)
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
            // A pending switch, held rebase, or in-flight system step leaves a stale position;
            // reporting it would snap the seek bar back.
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
        room: RoomPlayback?,
    ) {
        if (!playbackIntent.start(initialPlayWhenReady)) return
        this.room = room
        roomStream = room?.stream
        emitDesiredPlayWhenReady()
        // A step from before playback started was dropped; it must not swallow the first tick.
        sessionStepInFlight = false
        ticker.start()
        val targetSec = when {
            !isHls -> startPositionSec ?: 0.0
            // Only a genuine resume rewinds; rewinding on every reconstruction walks the movie
            // back.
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
        // A pending switch holds the outgoing source frozen; prepareSource applies the intent. A
        // seek waiting for the room does too, until it is placed.
        if (pendingMode != null || awaitingRoom) return
        player.play()
    }

    override fun pause() {
        if (!playbackIntent.pause()) return
        emitDesiredPlayWhenReady()
        player.pause()
    }

    override fun seekTo(seconds: Double, awaitsRoom: Boolean) {
        sessionStepInFlight = false
        if (!playbackIntent.acceptsCommands) return
        val pending = pendingRestart
        when {
            // The frozen source is about to be replaced; measure against the pending session.
            pending != null -> if (!roomSession && shouldRebasePendingHlsSeek(seconds, pending.startSec)) {
                holdRebase(seconds)
            } else {
                dropHeldRebase()
                pendingRestart = pending.copy(targetSec = seconds, awaitsRoom = awaitsRoom)
            }
            !isHls -> player.seekTo(seconds.secToMs())
            roomStep(seconds, awaitsRoom) == RoomStreamStep.LoadAgain -> {
                startCheckedWindow = roomStream?.window
                restartInPlace(
                    committedRequestedMode,
                    currentAudioTypeIndex,
                    seconds,
                    awaitsRoom = false,
                )
            }
            roomStep(seconds, awaitsRoom) == RoomStreamStep.Rest -> awaitRoom(seconds)
            !roomSession && shouldRebaseHlsSeek(seconds, timelineOffsetSec, settledAbsoluteSec) ->
                holdRebase(seconds)
            else -> {
                val rested = awaitingRoom
                dropHeldRebase()
                val positionMs = (seconds - sessionStartSec).secToMs()
                // Cancelling the rebase also cancels the source swap a failed subtitle was waiting for.
                // A segment past the film's end leaves the player idle, where a seek alone starts nothing.
                if (
                    subtitles.needsReplacement || sourceAwaitsRoom ||
                    player.playbackState == Player.STATE_IDLE
                ) {
                    rebuildHlsSourceInPlace(positionMs)
                } else {
                    player.seekTo(positionMs)
                }
                if (rested) player.playWhenReady = playbackIntent.shouldPlay
            }
        }
    }

    override fun followRoom(room: RoomPlayback, positionSec: Double, paused: Boolean) {
        if (!playbackIntent.acceptsCommands) return
        val last = this.room
        this.room = room
        // A direct file has only its own tracks, so new settings give it nothing to load again. A
        // track list that comes later changes nothing either: the file has said what it holds.
        val otherSubtitle = last == null || room.subtitleTypeIndex != last.subtitleTypeIndex ||
            room.mode != last.mode ||
            isHls && (room.settingsVersion > last.settingsVersion || room.stream?.window != last.stream?.window)
        val before = restartGeneration
        followRoomSource(room, positionSec, moved = room.followGeneration != last?.followGeneration)
        if (restartGeneration != before) {
            if (paused) pause() else play()
        } else if (otherSubtitle && !roomSourceOutgoing) {
            takeRoomSubtitle(room)
            settleRoomSubtitle(player.currentTracks)
        }
    }

    private fun followRoomSource(room: RoomPlayback, positionSec: Double, moved: Boolean) {
        val direct = (pendingMode ?: committedRequestedMode) == PlaybackMode.Direct
        val stream = room.stream
        val known = roomStream
        when {
            room.mode == PlaybackMode.Direct -> if (!direct) {
                roomStream = null
                restartInPlace(room.mode, currentAudioTypeIndex, positionSec, awaitsRoom = false)
            }
            stream == null -> Unit
            // A 404 can teach the engine a window before that window's own event arrives.
            direct || known == null || stream.window > known.window -> {
                roomStream = stream
                restartInPlace(room.mode, currentAudioTypeIndex, positionSec, awaitsRoom = false)
            }
            moved && stream.window == known.window && (
                awaitingRoom || pendingRestart?.awaitsRoom == true ||
                    roomStep(positionSec, awaitsRoom = false) == RoomStreamStep.LoadAgain
                ) -> seekTo(positionSec)
        }
    }

    private fun roomStep(seconds: Double, awaitsRoom: Boolean): RoomStreamStep {
        val window = roomStream?.window ?: return RoomStreamStep.Play
        return roomStreamStep(
            targetSec = seconds,
            startSec = sessionStartSec,
            endSec = loadedEndSec(),
            ownSeek = awaitsRoom,
            startChecked = window == startCheckedWindow,
        )
    }

    private fun awaitRoom(targetSec: Double) {
        heldRebaseTargetSec = targetSec
        player.pause()
        emit(VideoPlayerEvent.Buffering)
    }

    /** A copied stream's playlist ends at what is written so far. */
    private fun loadedEndSec(): Double? =
        if (sourceAwaitsRoom) null else player.durationSecOrNull()?.plus(timelineOffsetSec)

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
            // An HLS mux carries one audio track; another track is another session.
            if (hlsOrdinal == effectiveAudioOrdinal()) return
            restartInPlace(committedRequestedMode, hlsOrdinal, intendedAbsoluteSec())
            return
        }
        val override = overrideFor(optionId) ?: return
        // Remembered as the type ordinal so the choice survives a later switch into HLS.
        val typeIndex = typeIndexForOptionId(player.currentTracks, C.TRACK_TYPE_AUDIO, optionId)
        typeIndex?.let { currentAudioTypeIndex = it }
        // Needs server audio conversion: the restart resolves to Remux instead of an override.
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
            // Resolve the ordinal first: an unmapped id must not null the remembered choice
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
     * None for a source that is not of these settings: a window that a 404 named before the room did,
     * or what still plays while the room has yet to name theirs. Its word is on its way.
     */
    private fun takeRoomSubtitle(room: RoomPlayback) {
        val ofThisSource =
            if (isHls) room.stream?.window == roomStream?.window else room.mode == PlaybackMode.Direct
        chooseRoomSubtitle(room.subtitleTypeIndex.takeIf { ofThisSource }, room.subtitleIsBitmap)
    }

    /** For the source in the player; the next one takes the room's as it is prepared. */
    private fun chooseRoomSubtitle(typeIndex: Int?, isBitmap: Boolean) {
        currentSubtitleTypeIndex = typeIndex
        roomSubtitleIsBitmap = isBitmap
        roomSubtitleChoice += 1
    }

    /**
     * One step towards the last choice; [Player.Listener.onTracksChanged] brings the next. What is
     * open is closed first, so that the same slot loads another file and late news of the old one is
     * told apart. A source whose tracks are not known yet takes the choice with them.
     */
    private fun settleRoomSubtitle(tracks: Tracks) {
        if (!initialSelectionApplied) return
        val open = tracks.isTypeSelected(C.TRACK_TYPE_TEXT)
        when {
            currentSubtitleTypeIndex == null -> disableText()
            // Under HLS it may still be opening, for an older choice.
            !open -> if (textDisabled || !isHls) applySelectionAfterSourceSwap(tracks)
            openedRoomSubtitleChoice != roomSubtitleChoice -> disableText()
        }
    }

    private val textDisabled: Boolean
        get() = C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes

    private fun disableText() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }

    /**
     * Under HLS a subtitle is its own stream next to the session; another track means a new source.
     */
    private fun selectStreamedSubtitle(typeIndex: Int) {
        currentSubtitleTypeIndex = typeIndex
        val streamedOptionId = subtitleStreamOptionId(player.currentTracks)
        val alreadyStreamed = typeIndex == subtitles.active?.typeIndex && streamedOptionId != null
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

    /** Same server session, so a subtitle change cannot fail for want of transcode capacity. */
    private fun rebuildHlsSourceInPlace(positionMs: Long = player.currentPosition) {
        if (pendingRestart != null || heldRebaseTargetSec != null || pendingMode != null) return
        val start = preparedHlsStart ?: return
        prepareSource(hlsMediaSource(start, recovering = subtitles.needsReplacement), positionMs)
    }

    override fun selectPlaybackMode(optionId: String) {
        if (!playbackIntent.acceptsCommands) return
        val picked = PlaybackMode.entries.firstOrNull { it.name == optionId } ?: return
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
     * Direct is the one in-player choice that can land on a codec this TV cannot decode; refusing
     * beats a black screen or silent video. The mode is never substituted.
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
     * The one path that swaps the source. For HLS the swap waits on the manifest preflight, so the
     * old frame stays on screen through capacity waits instead of going black.
     */
    private fun restartInPlace(
        requestedModeArg: PlaybackMode,
        audioTypeIndex: Int?,
        targetAbsoluteSec: Double,
        startDelayMs: Long = 0L,
        awaitsRoom: Boolean = awaitingRoom || pendingRestart?.awaitsRoom == true,
        onStart: (() -> Unit)? = null,
    ) {
        if (!playbackIntent.acceptsCommands) return
        // Re-resolve so no entry point regresses into Direct with a track that needs conversion.
        val mode = resolveModeForAudio(requestedModeArg, audioTypeIndex)
        val generation = invalidateRestart()
        pendingMode = mode
        currentAudioTypeIndex = audioTypeIndex
        // currentSubtitleTypeIndex is the cross-mode memory of the choice; deliberately kept.
        controller.cancelKeepalive()
        // Freeze the old source while preflight runs without changing transport intent.
        player.pause()
        emit(VideoPlayerEvent.Buffering)
        emitQualityOptions()
        if (mode == PlaybackMode.Direct) {
            // Leaving HLS ends and rotates that generation before Direct can later start HLS.
            controller.releaseAndStop()
            effectiveMode = PlaybackMode.Direct
            preparedHlsStart = null
            subtitles.changeSource(null)
            prepareSource(directMediaSource(), targetAbsoluteSec.secToMs())
            committedRequestedMode = mode
            pendingMode = null
            emitQualityOptions()
            return
        }
        val profileId = requireNotNull(mode.hlsProfileId)
        val startSec = floor(targetAbsoluteSec).toInt().coerceAtLeast(0)
        pendingRestart = PendingRestart(startSec, targetAbsoluteSec, awaitsRoom)
        // Reserve synchronously so selecting Direct again can rotate even before launch runs.
        controller.reserveGeneration()
        restartJob = scope.launch {
            try {
                if (startDelayMs > 0) delay(startDelayMs)
                onStart?.invoke()
                noteSourceSettings()
                val start = controller.start(
                    profileId = profileId,
                    audioTypeIndex = audioTypeIndex ?: request.effectiveAudioTypeIndex,
                    audioProfile = conversionFor(audioTypeIndex),
                    startSec = startSec,
                    playOffsetSec = hlsPlayOffsetSec(mode, targetAbsoluteSec, startSec),
                    roomStream = roomStream,
                ) { message ->
                    if (isRestartCurrent(generation)) {
                        emit(VideoPlayerEvent.StatusMessage(message))
                    }
                }
                if (!isRestartCurrent(generation)) return@launch
                effectiveMode = effectivePlaybackMode(mode, start.effectiveProfileId)
                roomStream = start.roomStream
                // Seeks made during the preflight may have moved the target within the session.
                val pending = pendingRestart
                val targetSec = pending?.targetSec ?: targetAbsoluteSec
                val ownSeek = roomStream != null && pending?.awaitsRoom == true
                preparedHlsStart = start
                // Preparing it would show its first frame before the room has placed the seek.
                sourceAwaitsRoom = ownSeek
                if (!ownSeek) {
                    val relativeMs = (targetSec - start.actualStartSec).coerceAtLeast(0.0).secToMs()
                    prepareSource(hlsMediaSource(start), relativeMs)
                }
                committedRequestedMode = mode
                pendingMode = null
                controller.startKeepalive(::onKeepaliveSessionLost)
                emitQualityOptions()
                pendingRestart = null
                if (roomStep(targetSec, ownSeek) != RoomStreamStep.Play) seekTo(targetSec, ownSeek)
            } catch (failure: HlsStartException) {
                failRestart(generation, failure.message ?: "Playback failed.", failure.unauthorized)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                // The repository rethrows programming errors; this scope has no exception
                // handler, so an escape would kill the app mid-movie.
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
        sourceAwaitsRoom = false
        timelineOffsetSec = sessionStartSec
        initialSelectionApplied = false
        noteSourceSettings()
        room?.let(::takeRoomSubtitle)
        // No subtitle: renderer off and stale overrides cleared, so Media3 never auto-selects
        // a track the container flags. In a room not even for a chosen one: its slot looks like the
        // last source's, whose override would open it before it is told which file.
        val subtitleOn = currentSubtitleTypeIndex != null && !roomSession
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitleOn)
            .apply { if (!subtitleOn) clearOverridesOfType(C.TRACK_TYPE_TEXT) }
            .build()
        player.setMediaSource(source, positionMs)
        player.playWhenReady = playbackIntent.shouldPlay
        player.prepare()
        settledAbsoluteSec = timelineOffsetSec + positionMs.msToSec()
    }

    /** Not for a window that the room's newest settings have not named: theirs is still to come. */
    private fun noteSourceSettings() {
        val room = room ?: return
        val named = room.stream?.window
        if (room.mode == PlaybackMode.Direct || named != null && named == roomStream?.window) {
            sourceSettingsVersion = room.settingsVersion
        }
    }

    private fun cancelPendingModeSwitch() {
        invalidateRestart()
        val canceledWhileDirect = effectiveMode == PlaybackMode.Direct
        pendingMode = null
        if (canceledWhileDirect) {
            // The unused HLS preflight may already have reached the backend; stop and rotate it.
            controller.releaseAndStop()
        } else {
            // A new-profile session the preflight started can't be stopped: stop is keyed by the
            // shared session UUID and would end the live one. The server's idle TTL reaps it.
            controller.startKeepalive(::onKeepaliveSessionLost)
        }
        player.playWhenReady = playbackIntent.shouldPlay
        emit(VideoPlayerEvent.StatusMessage(null))
        emitQualityOptions()
        // A subtitle picked while the switch was pending waited for the new source; stream it now.
        val picked = currentSubtitleTypeIndex
        if (isHls && (subtitles.needsReplacement || (picked != null && picked != subtitles.active?.typeIndex))) {
            rebuildHlsSourceInPlace()
        }
    }

    private fun rollbackPendingMode() {
        pendingMode = null
        emitQualityOptions()
    }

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
        ProgressiveMediaSource.Factory(
            services.progressiveDataSourceFactory,
            DirectPlayExtractorsFactory(SubRipHardSpaceParserFactory()),
        )
            .createMediaSource(
                MediaItem.Builder()
                    .setUri(services.directStreamUrl(request.media))
                    .setMimeType(request.mimeType)
                    .setMediaMetadata(videoMediaMetadata(request))
                    .build(),
            )

    /** The playlist never carries subtitles; only the chosen track is streamed alongside it. */
    private fun hlsMediaSource(start: HlsSessionStart, recovering: Boolean = false): MediaSource {
        val session = hlsMediaSourceFactory.createMediaSource(
            MediaItem.Builder()
                .setUri(start.playlistUrl)
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .setMediaMetadata(videoMediaMetadata(request))
                // A remux session is a live EVENT playlist until FFmpeg finishes; pinning the
                // speed stops ExoPlayer's live catch-up from fast-forwarding the movie.
                .setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setMinPlaybackSpeed(1f)
                        .setMaxPlaybackSpeed(1f)
                        .build(),
                )
                .build(),
        )
        // The owner may change a room's subtitles while it plays, which must not stop the picture.
        if (roomSession) return MergingMediaSource(session, *roomSubtitleSources(start))
        val stream = subtitles.changeSource(currentSubtitleTypeIndex, recovering) ?: return session
        // The session's actual start puts the stream's packets on the session's timeline.
        val source = subtitleStreamSource(
            url = services.hlsSessionApi.subtitleStreamUrl(request.media, stream.typeIndex, start.actualStartSec),
            dataSourceFactory = services.hlsDataSourceFactory,
            onLoadFailed = { failure ->
                if (httpErrorCause(failure)?.responseCode !in AUTH_ERRORS) {
                    subtitles.recordLoad(stream, failure)
                    handler.post { recoverSubtitle(stream, playerIdle = false) }
                }
            },
        )
        return MergingMediaSource(session, source)
    }

    /**
     * A slot for text and one for pictures; each opens the file of the choice it is selected for. The
     * room's track list can be of a file that was replaced since, so the opened file has the last word
     * on which it is.
     */
    private fun roomSubtitleSources(start: HlsSessionStart): Array<MediaSource> {
        fun url(typeIndex: Int) =
            services.hlsSessionApi.subtitleStreamUrl(request.media, typeIndex, start.actualStartSec)
        val chosenFile = ResolvingDataSource.Factory(services.hlsDataSourceFactory) { spec ->
            spec.withUri(url(openedRoomSubtitle).toUri())
        }
        return arrayOf(false, true).map { isBitmap ->
            OnDemandSubtitleSource(
                subtitleStreamSource(
                    url(0),
                    chosenFile,
                    onLoadFailed = {
                        ifStillOpen(start) {
                            chooseRoomSubtitle(null, isBitmap = false)
                            emit(VideoPlayerEvent.StatusMessage(SUBTITLES_UNAVAILABLE_MESSAGE))
                        }
                    },
                ),
                isBitmap = isBitmap,
                onOtherKind = { ifStillOpen(start) { chooseRoomSubtitle(currentSubtitleTypeIndex, !isBitmap) } },
            )
        }.toTypedArray()
    }

    /** News of a room's subtitle file, off the main thread; [choose] answers it with another choice. */
    private fun ifStillOpen(start: HlsSessionStart, choose: () -> Unit) {
        handler.post {
            if (!playbackIntent.acceptsCommands || roomSourceOutgoing || start !== preparedHlsStart) return@post
            // Closed, or about to be, for a newer choice.
            if (textDisabled || openedRoomSubtitleChoice != roomSubtitleChoice) return@post
            choose()
            settleRoomSubtitle(player.currentTracks)
        }
    }

    private fun recoverSubtitle(stream: SubtitleFailureRecovery.Stream, playerIdle: Boolean) {
        if (!playbackIntent.acceptsCommands) return
        when (subtitles.report(stream, playerIdle)) {
            SubtitleFailureRecovery.Action.Drop -> {
                // A different choice may already be waiting for a pending mode switch.
                if (currentSubtitleTypeIndex == stream.typeIndex) {
                    currentSubtitleTypeIndex = null
                    emit(VideoPlayerEvent.StatusMessage(SUBTITLES_UNAVAILABLE_MESSAGE))
                }
                rebuildHlsSourceInPlace()
            }
            SubtitleFailureRecovery.Action.Prepare -> {
                // A late fatal error can idle the already-installed replacement. Preparing
                // that source retains its session, position and track selection.
                player.playWhenReady = pendingMode == null && !awaitingRoom && playbackIntent.shouldPlay
                player.prepare()
            }
            SubtitleFailureRecovery.Action.Ignore -> Unit
        }
    }

    private fun subtitleFailureStream(error: PlaybackException): SubtitleFailureRecovery.Stream? {
        if (httpErrorCause(error)?.responseCode in AUTH_ERRORS) return null
        subtitles.reportedStream(error)?.let { return it }
        val active = subtitles.active ?: return null
        val path = error.causeChain().filterIsInstance<HttpDataSource.HttpDataSourceException>()
            .firstOrNull()?.requestPath
        if (path != null) return active.takeIf { path.endsWith("/subtitles/${it.typeIndex}/stream.mkv") }
        val format = (error as? ExoPlaybackException)
            ?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }
            ?.rendererFormat ?: return null
        return active.takeIf { MimeTypes.getTrackType(format.sampleMimeType) == C.TRACK_TYPE_TEXT }
    }

    private fun applySelectionAfterSourceSwap(tracks: Tracks) {
        openedRoomSubtitleChoice = roomSubtitleChoice
        currentSubtitleTypeIndex?.let { openedRoomSubtitle = it }
        val builder = player.trackSelectionParameters.buildUpon()
        if (!isHls) {
            currentAudioTypeIndex
                ?.let { trackOptionId(tracks, C.TRACK_TYPE_AUDIO, it) }
                ?.let { overrideFor(it, tracks) }
                ?.let(builder::setOverrideForType)
        }
        // A null option id leaves prepareSource's choice in force.
        currentSubtitleTypeIndex
            ?.let { subtitleOptionIdFor(tracks, it) }
            ?.let { overrideFor(it, tracks) }
            ?.let {
                builder.setOverrideForType(it)
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            }
        player.trackSelectionParameters = builder.build()
    }

    private fun subtitleOptionIdFor(tracks: Tracks, typeIndex: Int): String? = when {
        isHls -> subtitleStreamOptionId(tracks, slot = if (roomSession && roomSubtitleIsBitmap) 1 else 0)
        else -> trackOptionId(tracks, C.TRACK_TYPE_TEXT, typeIndex)
    }

    private fun effectiveAudioOrdinal(): Int? =
        currentAudioTypeIndex ?: request.effectiveAudioTypeIndex

    private fun conversionFor(audioTypeIndex: Int?): HlsAudioProfile? = hlsAudioConversionFor(
        (audioTypeIndex ?: request.effectiveAudioTypeIndex)?.let(request.audioTracks::getOrNull),
    )

    private fun resolveModeForAudio(mode: PlaybackMode, audioTypeIndex: Int?): PlaybackMode =
        if (mode == PlaybackMode.Direct && conversionFor(audioTypeIndex) != null) {
            PlaybackMode.Remux
        } else {
            mode
        }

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
     * The server 404s past the end of media. Media3 raises it only once the buffer before it has
     * played out, so nothing watchable is cut off.
     */
    private fun endAtPastEndSegment(error: PlaybackException): Boolean {
        val http = httpErrorCause(error)
        if (!isPastEndHlsSegment(http?.responseCode, http?.requestPath, http?.headerFields)) {
            return false
        }
        // As for STATE_ENDED: the viewer has left that place already.
        if (!awaitingRoom) emit(VideoPlayerEvent.Ended)
        return true
    }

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
        // Spacing counts from when this recovery actually runs: a delay can resume late, never
        // early.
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

    /** A switch or recovery made mid-seek starts here, not from a source about to be replaced. */
    private fun intendedAbsoluteSec(): Double =
        heldRebaseTargetSec ?: pendingRestart?.targetSec ?: currentAbsoluteSec()

    /**
     * Under HLS the player only sees one session's window, so the real duration is the request's.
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

    /** Surface and session stay for the error screen; all other work stops until Retry. */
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
     * Shifted onto the absolute timeline so system now-playing and Assistant seeks match the seek
     * bar. Transport goes up to the screen so it runs through the same controls a press does.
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

        override fun seekTo(positionMs: Long) = sessionSeekTo(positionMs)

        override fun seekTo(mediaItemIndex: Int, positionMs: Long) = sessionSeekTo(positionMs)

        override fun seekBack() = sessionSeekBy((-seekBackIncrement).msToSec())

        override fun seekForward() = sessionSeekBy(seekForwardIncrement.msToSec())

    }

    private fun sessionTransport(command: TransportCommand) = emit(VideoPlayerEvent.SessionTransport(command))

    private fun sessionSeekTo(positionMs: Long) {
        sessionStepInFlight = true
        sessionTransport(TransportCommand.SeekTo(positionMs.msToSec()))
    }

    private fun sessionSeekBy(deltaSec: Double) {
        sessionStepInFlight = true
        emit(VideoPlayerEvent.SessionSeekBy(deltaSec))
    }

    // Instrumentation seams.
    internal val sessionPlayer: Player get() = session.player

    internal val currentTrackSelectionParameters get() = player.trackSelectionParameters

    internal val currentTracks get() = player.currentTracks

    internal var currentCues: List<androidx.media3.common.text.Cue> = emptyList()
        private set

    private companion object {
        val AUTH_ERRORS = setOf(401, 403)
    }

    /** [awaitsRoom]: see [VideoPlayerEngine.seekTo]. */
    private data class PendingRestart(val startSec: Int, val targetSec: Double, val awaitsRoom: Boolean)
}

