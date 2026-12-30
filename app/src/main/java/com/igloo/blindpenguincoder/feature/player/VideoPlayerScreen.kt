package com.igloo.blindpenguincoder.feature.player

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.igloo.blindpenguincoder.core.design.IglooMotion
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.iglooTween
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.core.ui.IglooInlineError
import com.igloo.blindpenguincoder.core.ui.IglooListDialog
import com.igloo.blindpenguincoder.core.ui.IglooRadioRow
import com.igloo.blindpenguincoder.core.ui.IglooDialogCard
import com.igloo.blindpenguincoder.core.ui.PoliteAnnouncement
import com.igloo.blindpenguincoder.core.ui.clearedSemanticsIf
import com.igloo.blindpenguincoder.core.ui.formatSpokenTime
import com.igloo.blindpenguincoder.core.ui.formatTimecode
import com.igloo.blindpenguincoder.core.ui.pinnedSideways
import com.igloo.blindpenguincoder.core.ui.rememberRefocusAfterSwap
import com.igloo.blindpenguincoder.core.ui.requestFocusSafely
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.feature.auth.toFailureNotice
import com.igloo.blindpenguincoder.feature.shared.DetailsProgressSyncRetry
import com.igloo.blindpenguincoder.playback.media3.VideoPlayerEngine
import com.igloo.blindpenguincoder.playback.model.PLAYBACK_FILE_CHANGED_MESSAGE
import com.igloo.blindpenguincoder.playback.model.PlaybackChapter
import com.igloo.blindpenguincoder.playback.model.TrackOption
import com.igloo.blindpenguincoder.playback.model.TransportCommand
import com.igloo.blindpenguincoder.playback.model.UpNextEpisode
import com.igloo.blindpenguincoder.playback.model.UpNextOffer
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import com.igloo.blindpenguincoder.playback.model.VideoPlayerEvent
import com.igloo.blindpenguincoder.playback.model.VideoPlayerPhase
import com.igloo.blindpenguincoder.playback.model.VideoPlayerState
import com.igloo.blindpenguincoder.playback.model.endedPositionSec
import com.igloo.blindpenguincoder.playback.model.followRoom
import com.igloo.blindpenguincoder.playback.model.noun
import com.igloo.blindpenguincoder.playback.model.onEvent
import com.igloo.blindpenguincoder.playback.model.upNextOffer
import com.igloo.blindpenguincoder.playback.model.upNextOutsideLead
import com.igloo.blindpenguincoder.playback.model.videoPlayerAnnouncement
import kotlinx.coroutines.launch

/** §11.8. In a watch room ([room], §11.10.2) the track menus and [viewModel] go unused. */
@Composable
fun VideoPlayerScreen(
    request: VideoPlayRequest,
    viewModel: VideoPlayerViewModel,
    onClose: () -> Unit,
    onPlaybackModeRequested: (PlaybackMode) -> Unit,
    onTrackSelectionChanged: (audioTypeIndex: Int?, subtitleTypeIndex: Int?) -> Unit,
    engineFactory: (Context, VideoPlayRequest) -> VideoPlayerEngine,
    prepareUpNext: suspend (UpNextEpisode) -> ApiResult<VideoPlayRequest>,
    onAdvance: (VideoPlayRequest) -> Unit,
    /** Gives [request] the tracks of the file that the server has now. */
    rereadFile: suspend () -> ApiResult<Unit>,
    modifier: Modifier = Modifier,
    room: PlayerRoom? = null,
    topBarAccessory: (@Composable () -> Unit)? = null,
    /** §11.8.3. Takes the prompt's Start over, for a movie with trailers to play first. */
    onStartOver: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    // A resuming title opens on the prompt, so the intent arms only once the user chooses.
    val host = rememberPlayerHostLifecycle(
        initialPlayWhenReady = room?.startPlaying ?: (request.resumePromptSec == null),
    )
    val engine = remember(host.reloadKey) { engineFactory(context, room?.request ?: request) }
    val latestRequest by rememberUpdatedState(request)
    val latestOnPlaybackModeRequested by rememberUpdatedState(onPlaybackModeRequested)
    val latestOnTrackSelectionChanged by rememberUpdatedState(onTrackSelectionChanged)
    var reconstructedMode by remember(engine) { mutableStateOf(request.mode) }
    val progress = viewModel.takeIf { room == null }
    val progressSyncError = progress?.progressSyncUiState?.collectAsStateWithLifecycle()
        ?.let { (it.value as? ProgressSyncUiState.Failed)?.message }
    // Read at use: the collector and transport lambdas outlive the composition that made them.
    val latestRoom by rememberUpdatedState(room)

    // Saved so a recreated engine neither restarts at zero nor autoplays a paused movie.
    var resumeDecided by rememberSaveable { mutableStateOf(request.resumePromptSec == null) }
    var chosenStartSec by rememberSaveable { mutableDoubleStateOf(request.resumeAtSec ?: 0.0) }
    var lastPositionSec by rememberSaveable { mutableDoubleStateOf(0.0) }
    var lastDurationSec by rememberSaveable { mutableDoubleStateOf(request.durationSec ?: 0.0) }

    var state by remember(engine) {
        mutableStateOf(
            VideoPlayerState(
                phase = if (resumeDecided) VideoPlayerPhase.Loading else VideoPlayerPhase.AwaitingResume,
                playWhenReady = host.playWhenReadyIntent,
                currentTimeSec = lastPositionSec.takeIf { it > 0.0 }
                    ?: chosenStartSec.takeIf { resumeDecided }
                    ?: 0.0,
                durationSec = lastDurationSec,
            ),
        )
    }
    var unauthorized by remember(engine) { mutableStateOf(false) }
    var playerMenu by remember { mutableStateOf<PlayerMenu?>(null) }
    val playing = state.phase == VideoPlayerPhase.Playing
    val chrome = rememberChromeAutoHide(
        canHide = playing && playerMenu == null && progressSyncError == null,
        mustShow = !playing || progressSyncError != null,
    )

    // §11.8. A dismissal survives recreation; the next request is spent exactly once.
    val upNext = request.episode?.upNext
    var upNextDismissed by rememberSaveable { mutableStateOf(false) }
    var preparedNext by remember { mutableStateOf<ApiResult<VideoPlayRequest>?>(null) }
    var handedOff by remember { mutableStateOf(false) }
    var upNextFocused by remember { mutableStateOf(false) }
    val upNextRequester = remember { FocusRequester() }
    var bottomBlockHeightPx by remember { mutableIntStateOf(0) }

    val playPauseRequester = remember { FocusRequester() }
    val backRequester = remember { FocusRequester() }
    val retryRequester = remember { FocusRequester() }
    val progressRetryRequester = remember { FocusRequester() }
    val menuButtonRequesters = remember { PlayerMenu.entries.associateWith { FocusRequester() } }

    val engineRequest = remember(engine) { request }
    val persistTrackSelection: (VideoPlayerEngine) -> Unit = persist@{ source ->
        val audioTypeIndex = source.currentAudioTypeIndex
        val subtitleTypeIndex = source.currentSubtitleTypeIndex
        val saved = latestRequest
        // The numbers count in the lists the engine was built with; a replaced file has its own.
        val sameTracks = saved.audioTracks == engineRequest.audioTracks &&
            saved.subtitleTracks == engineRequest.subtitleTracks
        if (!sameTracks) return@persist
        if (
            audioTypeIndex != saved.audioTypeIndex ||
            subtitleTypeIndex != saved.subtitleTypeIndex
        ) {
            latestOnTrackSelectionChanged(audioTypeIndex, subtitleTypeIndex)
        }
    }

    val releaseEngine: () -> Unit = {
        persistTrackSelection(engine)
        engine.release()
    }
    DisposableEffect(engine) {
        onDispose { releaseEngine() }
    }
    val closeAndRelease: () -> Unit = {
        releaseEngine()
        onClose()
    }
    // Survives a failed read, which replaces the message.
    var fileChanged by remember(engine) { mutableStateOf(false) }
    var rereading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val retry: () -> Unit = {
        persistTrackSelection(engine)
        if (state.errorMessage == PLAYBACK_FILE_CHANGED_MESSAGE) fileChanged = true
        if (!fileChanged) {
            // A fresh Play intent: the failed engine's terminal boundary cleared every pending
            // transport command.
            host.rebuildEngine(playWhenReady = true)
        } else if (!rereading) {
            rereading = true
            host.playWhenReadyIntent = true
            val pressedAt = host.reloadKey
            scope.launch {
                when (val read = rereadFile()) {
                    is ApiResult.Success -> host.rebuildEngineLate()
                    is ApiResult.Failure -> {
                        // The press is over; an engine rebuilt meanwhile has its own intent.
                        if (host.reloadKey == pressedAt) host.playWhenReadyIntent = false
                        state = state.copy(errorMessage = read.error.toFailureNotice("load the new version"))
                    }
                }
                rereading = false
            }
        }
    }

    // The exit save fires on *any* unmount; the ViewModel outlives this composable.
    LaunchedEffect(Unit) { progress?.startSession(request.media) }
    DisposableEffect(Unit) {
        onDispose { progress?.endSession(request.media, lastPositionSec, lastDurationSec) }
    }

    // In a room each is the viewer's command to everyone; following the room calls the engine
    // directly, so the room's own moves never echo back as this viewer's.
    val play: () -> Unit = {
        engine.play()
        latestRoom?.onTransport(TransportCommand.Play, state.currentTimeSec)
    }
    val pause: () -> Unit = {
        engine.pause()
        latestRoom?.onTransport(TransportCommand.Pause, state.currentTimeSec)
    }
    val togglePlayPause = {
        if (state.playWhenReady) pause() else play()
    }
    val seekToSec: (Double) -> Unit = { targetSec ->
        engine.seekTo(targetSec, awaitsRoom = latestRoom != null)
        state = state.onSeekApplied(targetSec)
        if (upNextOutsideLead(state)) upNextDismissed = false
        latestRoom?.onTransport(TransportCommand.SeekTo(targetSec), targetSec)
    }
    val seekBy = { deltaSec: Double -> seekToSec(state.seekTarget(deltaSec)) }

    var followedGeneration by remember { mutableLongStateOf(room?.followGeneration ?: 0) }
    LaunchedEffect(engine) {
        // In-place source switches keep the same engine, so their open menu deliberately survives.
        playerMenu = null
        if (resumeDecided) playPauseRequester.requestFocusSafely()
        var startReported = false
        engine.events.collect { event ->
            // An end can arrive behind a seek away from it, or in the frame before the follow below
            // makes that seek. It would pause everyone at a place they have just left.
            if (
                event is VideoPlayerEvent.Ended &&
                (engine.hasLeftItsEnd() || latestRoom?.hasLeft(followedGeneration, state.currentTimeSec) == true)
            ) {
                return@collect
            }
            val previous = state
            val next = previous.onEvent(event)
            state = next
            // System media controls obey the keys' gate; in a room they'd move everyone.
            val systemControlsLive = next.phase != VideoPlayerPhase.Error &&
                next.phase != VideoPlayerPhase.AwaitingResume &&
                playerMenu == null
            when (event) {
                is VideoPlayerEvent.Error -> if (event.unauthorized) unauthorized = true
                is VideoPlayerEvent.IsPlayingChanged -> if (event.playing && !startReported) {
                    startReported = true
                    latestRoom?.onPlaybackStarted(next.currentTimeSec)
                }
                // Published before HLS preflight so background reconstruction can preserve
                // them; refused choices never reach this event.
                is VideoPlayerEvent.QualityOptionsChanged ->
                    if (event.requestedMode != reconstructedMode) {
                        reconstructedMode = event.requestedMode
                        latestOnPlaybackModeRequested(event.requestedMode)
                    }
                is VideoPlayerEvent.TracksChanged -> persistTrackSelection(engine)
                is VideoPlayerEvent.PlayWhenReadyChanged -> {
                    host.onEnginePlayWhenReady(event.playWhenReady)
                    // A real pause writes progress at once, like the web; a rebuilt engine's
                    // paused start arrives with the intent already false and writes nothing.
                    if (
                        !event.playWhenReady && previous.playWhenReady &&
                        previous.phase in PROGRESS_FLUSH_PHASES
                    ) {
                        progress?.flushProgress(lastPositionSec, lastDurationSec)
                    }
                }
                // A tick that outruns Ended must not pull the final snapshot back below the end.
                is VideoPlayerEvent.Time -> if (next.phase != VideoPlayerPhase.Ended) {
                    lastPositionSec = event.currentSec
                    if (event.durationSec > 0.0) lastDurationSec = event.durationSec
                    progress?.onTick(
                        positionSec = event.currentSec,
                        durationSec = lastDurationSec,
                        isPlaying = next.phase == VideoPlayerPhase.Playing,
                    )
                    if (upNextOutsideLead(next)) upNextDismissed = false
                }
                // Record the end, not the last tick; a room pauses at the end, as on the web.
                is VideoPlayerEvent.Ended -> {
                    lastPositionSec = next.currentTimeSec
                    latestRoom?.onTransport(TransportCommand.Pause, next.currentTimeSec)
                }
                is VideoPlayerEvent.SessionTransport -> if (systemControlsLive) {
                    when (val command = event.command) {
                        TransportCommand.Play -> play()
                        TransportCommand.Pause -> pause()
                        is TransportCommand.SeekTo -> seekToSec(command.seconds)
                    }
                }
                is VideoPlayerEvent.SessionSeekBy -> if (systemControlsLive) seekBy(event.deltaSec)
                else -> Unit
            }
        }
    }

    OnNetworkRecovered {
        persistTrackSelection(engine)
        // The answer to a pending read rebuilds, with the new file's tracks.
        if (!rereading) host.rebuildEngine(playWhenReady = host.playWhenReadyIntent)
    }

    // Before any tick a restart falls back to the resume decision, the only resume point a mode
    // may rewind before.
    LaunchedEffect(engine, resumeDecided) {
        if (resumeDecided) {
            val watched = lastPositionSec.takeIf { it > 0.0 }
            engine.startPlayback(
                watched ?: chosenStartSec.takeIf { it > 0.0 },
                initialPlayWhenReady = host.playWhenReadyIntent,
                rewindOnResume = watched == null,
                room = latestRoom?.playback,
            )
        }
    }

    // Before the follow below, which then measures a player already on the room's source.
    LaunchedEffect(engine, room?.playback) {
        val current = latestRoom ?: return@LaunchedEffect
        engine.followRoom(
            current.playback,
            positionSec = current.confirmed?.positionAt(current.clock()) ?: state.currentTimeSec,
            paused = if (current.playhead == null) !state.playWhenReady else current.confirmed?.paused == true,
        )
    }
    // The server refuses a room whose file was replaced by one with other tracks until the owner saves
    // the settings again. That save may come while the source that then fails is still loading. The
    // room may have moved on since: start where it is.
    // One that has yet to name the stream of its new settings has nothing to start: that would
    // spend the only try.
    val failed = state.phase == VideoPlayerPhase.Error
    val hasSource = room != null && (room.request.mode == PlaybackMode.Direct || room.stream != null)
    LaunchedEffect(failed, room?.settingsVersion, hasSource) {
        if (!failed || room == null || !hasSource) return@LaunchedEffect
        if (room.settingsVersion <= engine.sourceSettingsVersion) return@LaunchedEffect
        room.confirmed?.let {
            chosenStartSec = it.positionAt(room.clock())
            lastPositionSec = 0.0
        }
        room.onRestarted()
        host.rebuildEngine(playWhenReady = room.confirmed?.paused != true)
    }

    val followable = state.phase == VideoPlayerPhase.Playing ||
        state.phase == VideoPlayerPhase.Paused ||
        state.phase == VideoPlayerPhase.Buffering
    // Leaving Buffering rechecks the room: a rebuild prepared at the room's old target (preflight
    // can take half a minute) would otherwise stay that far behind.
    val settled = state.phase == VideoPlayerPhase.Playing || state.phase == VideoPlayerPhase.Paused
    LaunchedEffect(engine, room?.followGeneration, followable, settled) {
        val current = latestRoom ?: return@LaunchedEffect
        followedGeneration = current.followGeneration
        val playhead = current.playhead ?: return@LaunchedEffect
        if (!followable) return@LaunchedEffect
        val follow = followRoom(state.currentTimeSec, playhead, current.clock())
        follow.seekToSec?.let { target ->
            engine.seekTo(target)
            state = state.onSeekApplied(target)
        }
        if (follow.play) engine.play() else engine.pause()
    }

    LaunchedEffect(state.phase) {
        // A menu must not survive into the error surface: it would swallow the screen while
        // entry focus lands on the Retry button hidden underneath it.
        if (state.phase == VideoPlayerPhase.Error) playerMenu = null
    }

    val upNextOffer: UpNextOffer? = upNext?.let { upNextOffer(state, upNextDismissed) }
    // Also wanted at the end when the card never showed (a duration the engine never reported).
    val wantsNext = upNext != null && !upNextDismissed &&
        (upNextOffer != null || state.phase == VideoPlayerPhase.Ended)
    LaunchedEffect(wantsNext) {
        if (wantsNext && preparedNext == null) preparedNext = prepareUpNext(requireNotNull(upNext))
    }
    // The exit save records the end, and the engine goes before the host mounts the next screen.
    val advance: () -> Unit = {
        val next = (preparedNext as? ApiResult.Success)?.value
        if (next != null && !handedOff) {
            handedOff = true
            lastPositionSec = endedPositionSec(lastPositionSec, lastDurationSec)
            progress?.endSession(request.media, lastPositionSec, lastDurationSec)
            releaseEngine()
            onAdvance(next)
        }
    }
    LaunchedEffect(state.phase, preparedNext, upNextDismissed) {
        if (state.phase != VideoPlayerPhase.Ended || handedOff) return@LaunchedEffect
        when {
            !wantsNext -> closeAndRelease()
            preparedNext is ApiResult.Success -> advance()
            preparedNext is ApiResult.Failure -> closeAndRelease()
            else -> Unit
        }
    }

    val focusAnchor = when {
        state.phase == VideoPlayerPhase.Error -> FocusAnchor.ErrorAction
        state.phase == VideoPlayerPhase.AwaitingResume -> FocusAnchor.Modal
        upNextOffer != null && playerMenu == null -> FocusAnchor.UpNext
        else -> FocusAnchor.Transport
    }
    LaunchedEffect(focusAnchor) {
        when (focusAnchor) {
            FocusAnchor.ErrorAction -> retryRequester.requestFocusSafely()
            FocusAnchor.Transport -> playPauseRequester.requestFocusSafely()
            FocusAnchor.UpNext -> upNextRequester.requestFocusSafely()
            FocusAnchor.Modal -> Unit
        }
    }
    val onProgressRetryFocus = rememberRefocusAfterSwap(progressSyncError) {
        if (progressSyncError == null) playPauseRequester.requestFocusSafely()
    }

    // The menus and the resume prompt register their own handlers below this one.
    BackHandler {
        when {
            upNextOffer != null -> upNextDismissed = true
            !chrome.hide() -> closeAndRelease()
        }
    }

    PlayerHostLifecycleEffect(
        host = host,
        engine = engine,
        onHostPaused = { engine.onHostPaused() },
        onHostResumed = { engine.onHostResumed() },
        onBackgroundRelease = {
            // Like the web's page hide: progress goes out before the engine does.
            progress?.flushProgress(lastPositionSec, lastDurationSec)
            releaseEngine()
        },
    )

    val modalUp = state.phase == VideoPlayerPhase.AwaitingResume || playerMenu != null
    Box(
        modifier = modifier.playerRoot(
            paneTitle = "${request.media.noun.replaceFirstChar(Char::uppercase)} player",
            tag = "movie_player",
        ) { event ->
            handlePlayerKey(
                event = event,
                chromeVisible = chrome.visible,
                controlsDisabled = state.phase == VideoPlayerPhase.Error || modalUp,
                showChrome = chrome::show,
                play = play,
                pause = pause,
                togglePlayPause = togglePlayPause,
                seekBy = seekBy,
                focusPlayPause = { playPauseRequester.requestFocusSafely() },
                // Gated on the offer: a card that left composition under its focus must not
                // keep Left and Right pinned on the chrome that took it back.
                upNextFocused = upNextFocused && upNextOffer != null,
            )
        },
    ) {
        key(engine) {
            engine.VideoSurface(
                modifier = Modifier
                    .fillMaxSize()
                    .focusProperties { canFocus = false },
            )
        }

        if (state.phase == VideoPlayerPhase.Error) {
            PlayerFailureSurface(
                message = state.errorMessage,
                unauthorized = unauthorized,
                mediaNoun = request.media.noun,
                actionRequester = retryRequester,
                onRetry = retry,
                onClose = closeAndRelease,
            )
        } else {
            VideoPlayerChrome(
                title = request.title,
                mediaNoun = request.media.noun,
                state = state,
                visible = chrome.visible,
                chapterCount = request.chapters.size,
                trackMenus = room == null,
                topBarAccessory = topBarAccessory,
                playPauseRequester = playPauseRequester,
                backRequester = backRequester,
                menuButtonRequesters = menuButtonRequesters,
                progressRetryRequester = progressRetryRequester,
                upNextRequester = upNextRequester.takeIf { upNextOffer != null },
                progressSyncError = progressSyncError,
                onRetryProgressSync = { progress?.retryFailedSave() },
                onProgressRetryFocusChanged = onProgressRetryFocus,
                onAnyControlFocused = chrome::interact,
                onBottomBlockSizeChanged = { bottomBlockHeightPx = it },
                onBack = closeAndRelease,
                onTogglePlayPause = togglePlayPause,
                onSeekBy = seekBy,
                onOpenMenu = { playerMenu = it },
                // A menu or the resume prompt clears the controls it covers from semantics, or
                // TalkBack stays on them (§9.3). An open menu also refuses focus entry, or a
                // touch-opened menu's first key wandered to Back and Select closed the player.
                modifier = Modifier
                    .testTag("movie_chrome")
                    .focusProperties { onEnter = { if (playerMenu != null) cancelFocusChange() } }
                    .focusGroup()
                    .clearedSemanticsIf(modalUp),
            )
        }

        if (upNext != null && upNextOffer != null) {
            val preparationFailure = (preparedNext as? ApiResult.Failure)?.error
            val status = when {
                preparationFailure != null -> preparationFailure.toFailureNotice("prepare the next episode")
                state.phase == VideoPlayerPhase.Ended -> UP_NEXT_LOADING
                else -> upNextCountdown(upNextOffer.secondsLeft, upNext.resumable)
            }
            // Lifted above the transport block while the chrome is up, so the two never overlap.
            val bottomInset by animateDpAsState(
                targetValue = if (chrome.visible) {
                    with(LocalDensity.current) { bottomBlockHeightPx.toDp() }
                } else {
                    IglooTheme.layout.safeAreaVertical
                },
                animationSpec = iglooTween(IglooMotion.STANDARD_MS),
                label = "upNextLift",
            )
            // Frozen to the two facts that change its meaning; never spoken per second (§12).
            val upNextSpoken = remember(preparationFailure != null, state.phase == VideoPlayerPhase.Ended) {
                when {
                    preparationFailure != null || state.phase == VideoPlayerPhase.Ended ->
                        upNextSpokenStatus(upNext, status)
                    else -> upNextAnnouncement(upNext, upNextOffer.secondsLeft)
                }
            }
            UpNextCard(
                next = upNext,
                status = status,
                spoken = upNextSpoken,
                requester = upNextRequester,
                upRequester = if (progressSyncError != null) progressRetryRequester else backRequester,
                downRequester = playPauseRequester,
                onPlayNow = advance,
                onFocusChanged = { upNextFocused = it },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = IglooTheme.layout.safeAreaHorizontal, bottom = bottomInset)
                    .testTag("movie_up_next"),
            )
        }

        if (state.phase == VideoPlayerPhase.AwaitingResume) {
            val resume = {
                host.playWhenReadyIntent = true
                resumeDecided = true
                state = state.onResumeChosen(chosenStartSec)
            }
            ResumePrompt(
                resumeAtSec = requireNotNull(request.resumePromptSec),
                onResume = resume,
                onStartOver = onStartOver ?: {
                    chosenStartSec = 0.0
                    resume()
                },
                onClose = closeAndRelease,
            )
        }

        playerMenu?.let { menu ->
            val closeMenu: () -> Unit = {
                playerMenu = null
                state = state.onModeRefusalDismissed()
                menuButtonRequesters.getValue(menu).requestFocus()
            }
            when (menu) {
                PlayerMenu.Chapters -> ChapterMenuDialog(
                    chapters = request.chapters,
                    currentTimeSec = state.currentTimeSec,
                    // A chapter pick dismisses: the jump's result is the picture behind the scrim.
                    onSelectChapter = { startSec ->
                        seekToSec(startSec)
                        closeMenu()
                    },
                    onDismiss = closeMenu,
                )
                PlayerMenu.Audio -> TrackMenuDialog(
                    title = "Audio",
                    options = state.audioOptions,
                    noneRow = null,
                    onSelect = { id ->
                        engine.selectAudioTrack(requireNotNull(id))
                        persistTrackSelection(engine)
                    },
                    onDismiss = closeMenu,
                )
                PlayerMenu.Subtitles -> TrackMenuDialog(
                    title = "Subtitles",
                    options = state.subtitleOptions,
                    noneRow = "None",
                    onSelect = { id ->
                        engine.selectSubtitleTrack(id)
                        persistTrackSelection(engine)
                    },
                    onDismiss = closeMenu,
                )
                // Selection keeps the dialog up; the mark follows the engine's re-emitted options.
                PlayerMenu.Quality -> TrackMenuDialog(
                    title = "Quality",
                    options = state.qualityOptions,
                    noneRow = null,
                    onSelect = { id -> engine.selectPlaybackMode(requireNotNull(id)) },
                    onDismiss = closeMenu,
                    footerMessage = state.modeRefusalMessage,
                )
            }
        }

        val phaseAnnouncement = videoPlayerAnnouncement(
            phase = state.phase,
            statusMessage = state.statusMessage,
            title = request.title,
            mediaNoun = request.media.noun,
        )
        // A member's move is the news while settled; loading and buffering words still win.
        val roomNotice = room?.notice?.text?.takeIf { settled }
        PoliteAnnouncement(roomNotice ?: phaseAnnouncement)
    }
}

private enum class PlayerMenu(val text: String, val semanticLabel: String, val tag: String) {
    Chapters("Chapters", "Chapters", "movie_chapters"),
    Audio("Audio", "Audio track", "movie_audio"),
    Subtitles("Subtitles", "Subtitles", "movie_subtitles"),
    Quality("Quality", "Playback quality", "movie_quality"),
}

private enum class FocusAnchor { Transport, ErrorAction, UpNext, Modal }

@Composable
private fun VideoPlayerChrome(
    title: String,
    mediaNoun: String,
    state: VideoPlayerState,
    visible: Boolean,
    chapterCount: Int,
    trackMenus: Boolean,
    topBarAccessory: (@Composable () -> Unit)?,
    playPauseRequester: FocusRequester,
    backRequester: FocusRequester,
    menuButtonRequesters: Map<PlayerMenu, FocusRequester>,
    progressRetryRequester: FocusRequester,
    upNextRequester: FocusRequester?,
    progressSyncError: String?,
    onRetryProgressSync: () -> Unit,
    onProgressRetryFocusChanged: (Boolean) -> Unit,
    onAnyControlFocused: () -> Unit,
    onBottomBlockSizeChanged: (Int) -> Unit,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Double) -> Unit,
    onOpenMenu: (PlayerMenu) -> Unit,
    modifier: Modifier = Modifier,
) {
    val playing = state.playWhenReady
    // A one-option menu is no choice; subtitles qualify with one track since "None" is a second.
    val menus = PlayerMenu.entries.filter { menu ->
        trackMenus && when (menu) {
            PlayerMenu.Chapters -> chapterCount >= 2
            PlayerMenu.Audio -> state.audioOptions.size >= 2
            PlayerMenu.Subtitles -> state.subtitleOptions.isNotEmpty()
            PlayerMenu.Quality -> state.qualityOptions.size >= 2
        }
    }

    PlayerChromeFrame(
        modifier = modifier,
        visible = visible,
        bottomModifier = Modifier.onSizeChanged { onBottomBlockSizeChanged(it.height) },
        topBar = {
            PlayerTopBar(
                title = title,
                backRequester = backRequester,
                downRequester = when {
                    progressSyncError != null -> progressRetryRequester
                    upNextRequester != null -> upNextRequester
                    else -> playPauseRequester
                },
                backTag = "movie_back",
                onBack = onBack,
                onFocused = onAnyControlFocused,
                titleAccessory = topBarAccessory,
            )
        },
        middle = {
            val holdMessage = when (state.phase) {
                VideoPlayerPhase.Loading -> state.statusMessage ?: "Loading $mediaNoun…"
                VideoPlayerPhase.Buffering -> state.statusMessage ?: "Buffering…"
                else -> null
            }
            if (holdMessage != null) {
                PlayerHoldMessage(text = holdMessage, tag = "movie_loading")
            }
            if (progressSyncError != null) {
                DetailsProgressSyncRetry(
                    message = progressSyncError,
                    onRetry = onRetryProgressSync,
                    requester = progressRetryRequester,
                    upRequester = backRequester,
                    downRequester = upNextRequester ?: playPauseRequester,
                    onFocusChanged = { focused ->
                        onProgressRetryFocusChanged(focused)
                        if (focused) onAnyControlFocused()
                    },
                    modifier = Modifier.align(Alignment.Center),
                    tagPrefix = "movie_",
                )
            }
        },
    ) {
        val transportUp = upNextRequester
            ?: if (progressSyncError != null) progressRetryRequester else backRequester
        fun Modifier.transportEdges(isFirst: Boolean = false, isLast: Boolean = false) =
            transportFocus(transportUp, isFirst, isLast, onAnyControlFocused)
        PlayerTransportRow {
            SeekTransportButtons(
                tagPrefix = "movie_",
                playing = playing,
                playPauseRequester = playPauseRequester,
                upRequester = transportUp,
                onTogglePlayPause = onTogglePlayPause,
                onSeekBy = onSeekBy,
                isLast = menus.isEmpty(),
                onFocused = onAnyControlFocused,
            )
            // Text, not icons: there are no chapter/audio/CC glyphs, and §5.4 prefers a word.
            menus.forEach { menu ->
                IglooButton(
                    text = menu.text,
                    onClick = { onOpenMenu(menu) },
                    variant = IglooButtonVariant.Ghost,
                    semanticLabel = menu.semanticLabel,
                    overMedia = true,
                    modifier = Modifier
                        .focusRequester(menuButtonRequesters.getValue(menu))
                        .transportEdges(isLast = menu == menus.last())
                        .testTag(menu.tag),
                )
            }
        }
        PlayerSeekBar(
            currentTimeSec = state.currentTimeSec,
            durationSec = state.durationSec,
            seekTrackTag = "movie_seek_track",
        )
    }
}

/** Three outcomes (Back leaves), so not the two-outcome [IglooConfirmDialog] (§11.8). */
@Composable
private fun ResumePrompt(
    resumeAtSec: Double,
    onResume: () -> Unit,
    onStartOver: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)

    val resumeRequester = remember { FocusRequester() }
    val startOverRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { resumeRequester.requestFocus() }

    IglooDialogCard(
        title = "Resume from ${formatTimecode(resumeAtSec)}?",
        paneTitle = "Resume playback",
        modifier = Modifier.testTag("movie_resume_prompt"),
    ) {
        IglooButton(
            text = "Resume",
            onClick = onResume,
            semanticLabel = "Resume from ${formatSpokenTime(resumeAtSec)}",
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(resumeRequester)
                .pinnedSideways(down = startOverRequester)
                .testTag("movie_resume"),
        )
        IglooButton(
            text = "Start over",
            onClick = onStartOver,
            variant = IglooButtonVariant.Ghost,
            semanticLabel = "Start over from the beginning",
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(startOverRequester)
                .pinnedSideways(up = resumeRequester)
                .testTag("movie_start_over"),
        )
    }
}

/** Selection is not dismissal, so the user can hear the result and keep adjusting. */
@Composable
private fun TrackMenuDialog(
    title: String,
    options: List<TrackOption>,
    noneRow: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
    footerMessage: String? = null,
) {
    val noneSelected = options.none { it.selected }
    val noneRows = if (noneRow != null) 1 else 0
    IglooListDialog(
        title = title,
        rowCount = options.size + noneRows,
        entryIndex = if (noneRow != null && noneSelected) {
            0
        } else {
            options.indexOfFirst { it.selected }.takeIf { it >= 0 }?.plus(noneRows) ?: 0
        },
        onDismiss = onDismiss,
        testTag = "movie_track_menu",
        doneTestTag = "movie_track_done",
        footer = {
            if (footerMessage != null) {
                IglooInlineError(
                    message = footerMessage,
                    // Polite: the rows keep focus, and the choice was declined, not failed.
                    liveRegionMode = LiveRegionMode.Polite,
                    modifier = Modifier.testTag("movie_track_refusal"),
                )
            }
        },
    ) { rowFocus ->
        var row = 0
        if (noneRow != null) {
            IglooRadioRow(
                label = noneRow,
                selected = noneSelected,
                onSelect = { onSelect(null) },
                modifier = Modifier
                    .rowFocus(row++)
                    .testTag("movie_track_none"),
            )
        }
        options.forEach { option ->
            IglooRadioRow(
                label = option.label,
                selected = option.selected,
                onSelect = { onSelect(option.id) },
                modifier = Modifier
                    .rowFocus(row++)
                    .testTag("movie_track_${option.id}"),
            )
        }
    }
}

@Composable
private fun ChapterMenuDialog(
    chapters: List<PlaybackChapter>,
    currentTimeSec: Double,
    onSelectChapter: (Double) -> Unit,
    onDismiss: () -> Unit,
) {
    val activeIndex = activeChapterIndex(chapters, currentTimeSec)
    IglooListDialog(
        title = "Chapters",
        rowCount = chapters.size,
        entryIndex = activeIndex.coerceAtLeast(0),
        onDismiss = onDismiss,
        testTag = "movie_chapter_menu",
        doneTestTag = "movie_chapter_done",
    ) { rowFocus ->
        chapters.forEachIndexed { index, chapter ->
            IglooRadioRow(
                label = chapterLabel(chapter, index),
                detail = formatTimecode(chapter.startTimeSec),
                selected = index == activeIndex,
                semanticLabel = chapterSpokenLabel(chapter, index, chapters.size),
                onSelect = { onSelectChapter(chapter.startTimeSec) },
                modifier = Modifier
                    .rowFocus(index)
                    .testTag("movie_chapter_$index"),
            )
        }
    }
}

/** Any seek or new source turns a player that has ended to buffering at once. */
private fun VideoPlayerEngine.hasLeftItsEnd(): Boolean =
    events.replayCache.takeLastWhile { it != VideoPlayerEvent.Ended }.any { it == VideoPlayerEvent.Buffering }

private val PROGRESS_FLUSH_PHASES = setOf(
    VideoPlayerPhase.Playing,
    VideoPlayerPhase.Paused,
    VideoPlayerPhase.Buffering,
)
