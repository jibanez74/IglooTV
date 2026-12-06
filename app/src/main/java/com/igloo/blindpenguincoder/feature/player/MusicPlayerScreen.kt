package com.igloo.blindpenguincoder.feature.player

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.igloo.blindpenguincoder.core.ui.PoliteAnnouncement
import com.igloo.blindpenguincoder.core.ui.rememberSpokenAccessibilityEnabled
import com.igloo.blindpenguincoder.core.ui.requestFocusSafely
import com.igloo.blindpenguincoder.data.repository.MusicQueueFetcher
import com.igloo.blindpenguincoder.playback.media3.MusicPlayerEngine
import com.igloo.blindpenguincoder.playback.model.MusicPlayRequest
import com.igloo.blindpenguincoder.playback.model.MusicPlayerEvent
import com.igloo.blindpenguincoder.playback.model.MusicPlayerPhase
import com.igloo.blindpenguincoder.playback.model.MusicPlayerState
import com.igloo.blindpenguincoder.playback.model.musicPlayerAnnouncement
import com.igloo.blindpenguincoder.playback.model.onEvent
import com.igloo.blindpenguincoder.playback.queue.MusicQueueController
import kotlinx.coroutines.flow.MutableStateFlow

/** §11.8: chrome over a cover never hides, so Back always leaves. */
@Composable
fun MusicPlayerScreen(
    request: MusicPlayRequest,
    onClose: () -> Unit,
    engineFactory: (Context, MusicPlayRequest) -> MusicPlayerEngine,
    queueFetcher: MusicQueueFetcher,
    modifier: Modifier = Modifier,
    onQueueChanged: (MusicPlayRequest) -> Unit = {},
    spokenAccessibilityEnabled: Boolean = rememberSpokenAccessibilityEnabled(),
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    // Armed: the launching press is itself the play press.
    val host = rememberPlayerHostLifecycle(initialPlayWhenReady = true)
    val controller = remember { MusicQueueController(request, queueFetcher) }
    val queue by controller.state.collectAsState()
    val engine = remember(host.reloadKey) { engineFactory(context, controller.state.value.request) }

    // The overlay owns wakefulness: loading, paused and error states must stay visible.
    DisposableEffect(hostView) {
        val previousKeepScreenOn = hostView.keepScreenOn
        hostView.keepScreenOn = true
        onDispose { hostView.keepScreenOn = previousKeepScreenOn }
    }

    var lastTrackIndex by rememberSaveable { mutableIntStateOf(request.startIndex) }
    var lastPositionSec by rememberSaveable { mutableDoubleStateOf(0.0) }

    var state by remember(engine) {
        mutableStateOf(
            MusicPlayerState(
                playWhenReady = host.playWhenReadyIntent,
                currentTrackIndex = lastTrackIndex,
                currentTimeSec = lastPositionSec,
                durationSec = queue.request.tracks.getOrNull(lastTrackIndex)?.durationSec ?: 0.0,
            ),
        )
    }
    var unauthorized by remember(engine) { mutableStateOf(false) }
    // A plain flow: the controller cannot collect the saveable snapshot state.
    val currentIndex = remember { MutableStateFlow(lastTrackIndex) }

    val playPauseRequester = remember { FocusRequester() }
    val backRequester = remember { FocusRequester() }
    val metadataRequester = remember { FocusRequester() }
    val retryRequester = remember { FocusRequester() }

    DisposableEffect(engine) {
        onDispose { engine.release() }
    }

    val closeAndRelease: () -> Unit = {
        engine.release()
        onClose()
    }

    LaunchedEffect(engine) {
        engine.events.collect { event ->
            state = state.onEvent(event)
            when (event) {
                is MusicPlayerEvent.Error -> if (event.unauthorized) unauthorized = true
                is MusicPlayerEvent.PlayWhenReadyChanged ->
                    host.onEnginePlayWhenReady(event.playWhenReady)
                is MusicPlayerEvent.TrackChanged -> {
                    // Setting the playlist is itself a transition, so the start index arrives
                    // before a frame plays; zeroing there would lose the position a Retry resumes.
                    val index = event.index.coerceAtLeast(0)
                    if (index != lastTrackIndex) {
                        lastTrackIndex = index
                        lastPositionSec = 0.0
                    }
                    currentIndex.value = index
                }
                is MusicPlayerEvent.Time -> lastPositionSec = event.currentSec
                else -> Unit
            }
        }
    }

    OnNetworkRecovered { host.rebuildEngine(playWhenReady = host.playWhenReadyIntent) }

    LaunchedEffect(engine) {
        engine.startPlayback(
            startTrackIndex = lastTrackIndex,
            startPositionSec = lastPositionSec,
            initialPlayWhenReady = host.playWhenReadyIntent,
        )
    }

    // The engine subscribes to appends before the refill loop starts: a short queue refills on
    // the loop's first look, and a batch emitted with nobody collecting is dropped.
    LaunchedEffect(controller, engine) { controller.appended.collect(engine::appendTracks) }
    // Leaving cancels a fetch in flight, so a late batch never lands in a dead queue.
    LaunchedEffect(controller) { controller.keepFilled(currentIndex) }
    LaunchedEffect(controller) { controller.state.collect { onQueueChanged(it.request) } }

    LaunchedEffect(state.phase) {
        if (state.phase == MusicPlayerPhase.Ended) closeAndRelease()
    }

    val play = { engine.play() }
    val pause = { engine.pause() }
    val togglePlayPause = {
        if (state.playWhenReady) pause() else play()
    }
    val seekBy = { deltaSec: Double ->
        val targetSec = state.seekTarget(deltaSec)
        engine.seekTo(targetSec)
        state = state.onSeekApplied(targetSec)
    }
    val controlsDisabled = state.phase == MusicPlayerPhase.Error
    val skipNext = { engine.skipToNext() }
    val skipPrevious = { engine.skipToPrevious() }

    // Keyed on the engine too, so a replacement re-anchors focus like the first composition.
    LaunchedEffect(engine, controlsDisabled) {
        if (controlsDisabled) {
            retryRequester.requestFocusSafely()
        } else {
            playPauseRequester.requestFocusSafely()
        }
    }

    BackHandler { closeAndRelease() }

    PlayerHostLifecycleEffect(
        host = host,
        engine = engine,
        onHostPaused = { engine.onHostPaused() },
        onHostResumed = { engine.onHostResumed() },
        onBackgroundRelease = { engine.release() },
    )

    val currentTrack = queue.request.tracks.getOrNull(state.currentTrackIndex)
    Box(
        modifier = modifier.playerRoot(paneTitle = "Music player", tag = "music_player") { event ->
            handleMusicSkipKey(
                event = event,
                controlsDisabled = controlsDisabled,
                skipToNext = skipNext,
                skipToPrevious = skipPrevious,
            ) || handlePlayerKey(
                event = event,
                // The chrome never hides, so d-pad presses fall through to the focused control.
                chromeVisible = true,
                controlsDisabled = controlsDisabled,
                showChrome = {},
                play = play,
                pause = pause,
                togglePlayPause = togglePlayPause,
                seekBy = seekBy,
                focusPlayPause = { playPauseRequester.requestFocusSafely() },
            )
        },
    ) {
        if (controlsDisabled) {
            PlayerFailureSurface(
                message = state.errorMessage,
                unauthorized = unauthorized,
                mediaNoun = "music",
                actionRequester = retryRequester,
                onRetry = {
                    // A fresh Play intent: the failed engine cleared every pending command.
                    host.rebuildEngine(playWhenReady = true)
                },
                onClose = closeAndRelease,
            )
        } else {
            MusicPlayerChrome(
                request = queue.request,
                state = state,
                currentTrack = currentTrack,
                notice = queue.notice,
                playPauseRequester = playPauseRequester,
                backRequester = backRequester,
                metadataRequester = metadataRequester,
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                onBack = closeAndRelease,
                onTogglePlayPause = togglePlayPause,
                onSeekBy = seekBy,
                onSkipToNext = skipNext,
                onSkipToPrevious = skipPrevious,
            )
        }

        // An auto-advance re-announces because the sentence carries the new track's title.
        PoliteAnnouncement(
            musicPlayerAnnouncement(
                phase = state.phase,
                trackTitle = currentTrack?.title ?: "",
            ),
        )
    }
}

/** Before [handlePlayerKey], which spends the skip keys on ±10s seeks; here they mean tracks. */
internal fun handleMusicSkipKey(
    event: KeyEvent,
    controlsDisabled: Boolean,
    skipToNext: () -> Unit,
    skipToPrevious: () -> Unit,
): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    return when (event.key) {
        Key.MediaNext, Key.MediaSkipForward -> {
            if (!controlsDisabled) skipToNext()
            true
        }

        Key.MediaPrevious, Key.MediaSkipBackward -> {
            if (!controlsDisabled) skipToPrevious()
            true
        }

        else -> false
    }
}
