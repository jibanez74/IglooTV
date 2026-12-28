package com.igloo.blindpenguincoder.feature.player

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.igloo.blindpenguincoder.core.ui.PoliteAnnouncement
import com.igloo.blindpenguincoder.core.ui.requestFocusSafely
import com.igloo.blindpenguincoder.playback.youtube.TrailerPhase
import com.igloo.blindpenguincoder.playback.youtube.TrailerPlayerEngine
import com.igloo.blindpenguincoder.playback.youtube.TrailerPlayerState
import com.igloo.blindpenguincoder.playback.youtube.onEvent
import kotlinx.coroutines.delay

/**
 * §11.8.1. The WebView surface never takes focus. [engineFactory] has no default because the
 * real engine needs the server origin, which is the host's to know. With [preroll] the trailer
 * runs before a movie (§11.8.3).
 */
@Composable
internal fun TrailerPlayerScreen(
    videoKey: String,
    title: String,
    typeLabel: String,
    onClose: () -> Unit,
    engineFactory: (Context, String) -> TrailerPlayerEngine,
    modifier: Modifier = Modifier,
    preroll: PrerollControls? = null,
) {
    val context = LocalContext.current
    var reloadKey by remember { mutableIntStateOf(0) }
    val engine = remember(reloadKey, preroll?.position) { engineFactory(context, videoKey) }
    var state by remember(engine) { mutableStateOf(TrailerPlayerState()) }
    val playing = state.phase == TrailerPhase.Playing
    // A pre-roll's chrome stays, so one press always skips.
    val chromeMayHide = playing && preroll == null
    val chrome = rememberChromeAutoHide(canHide = chromeMayHide, mustShow = !chromeMayHide)
    val lifecycleOwner = LocalLifecycleOwner.current

    val playPauseRequester = remember { FocusRequester() }
    val backRequester = remember { FocusRequester() }
    val retryRequester = remember { FocusRequester() }
    val skipRequester = remember { FocusRequester() }
    val entryRequester = if (preroll == null) playPauseRequester else skipRequester

    DisposableEffect(engine) {
        onDispose { engine.release() }
    }

    LaunchedEffect(engine) {
        engine.events.collect { event -> state = state.onEvent(event) }
    }

    if (preroll == null) {
        // Ready watchdog (§11.8.1). onWatchdogExpired no-ops once ready, so it needs no cancelling.
        LaunchedEffect(engine) {
            delay(TRAILER_WATCHDOG_MS)
            state = state.onWatchdogExpired()
        }
        LaunchedEffect(state.phase) {
            if (state.phase == TrailerPhase.Ended) onClose()
        }
    } else {
        PrerollAdvance(engine, state, preroll)
    }

    val play = {
        state = state.onPlayRequested()
        engine.play()
    }
    val pause = {
        state = state.onPauseRequested()
        engine.pause()
    }
    val togglePlayPause = {
        if (state.playWhenReady) pause() else play()
    }
    val seekBy = { deltaSec: Double ->
        val target = state.seekTarget(deltaSec)
        engine.seekTo(target)
        state = state.onSeekApplied(target)
    }

    // A pre-roll moves past a failure instead of showing it.
    val showsFailure = state.phase == TrailerPhase.Error && preroll == null
    // Entry focus on Play/Pause (§11.4) or Skip trailer; the error state moves it to Retry.
    LaunchedEffect(showsFailure) {
        if (showsFailure) {
            retryRequester.requestFocus()
        } else {
            entryRequester.requestFocusSafely()
        }
    }

    BackHandler {
        if (chrome.visible && chromeMayHide) chrome.visible = false else onClose()
    }

    // Standby must silence playback; on return only the WebView's pipeline resumes, not the video.
    DisposableEffect(engine, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    state = state.onPauseRequested()
                    engine.onHostPaused()
                }
                Lifecycle.Event.ON_RESUME -> engine.onHostResumed()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(
        modifier = modifier.playerRoot(
            paneTitle = if (preroll == null) "Trailer player" else "Trailers before the movie",
            tag = "trailer_player",
        ) { event ->
            handlePlayerKey(
                event = event,
                chromeVisible = chrome.visible,
                controlsDisabled = state.phase == TrailerPhase.Error,
                showChrome = chrome::show,
                play = play,
                pause = pause,
                togglePlayPause = togglePlayPause,
                seekBy = seekBy,
                focusPlayPause = { playPauseRequester.requestFocusSafely() },
            )
        },
    ) {
        key(engine) {
            engine.surface()?.let { surfaceView ->
                AndroidView(
                    factory = { surfaceView },
                    modifier = Modifier
                        .fillMaxSize()
                        .focusProperties { canFocus = false },
                )
            }
        }

        if (showsFailure) {
            PlayerFailureSurface(
                message = state.errorMessage,
                unauthorized = false,
                mediaNoun = "trailer",
                actionRequester = retryRequester,
                onRetry = { reloadKey++ },
                onClose = onClose,
            )
        } else {
            PlayerChrome(
                title = title,
                typeLabel = typeLabel,
                state = state,
                visible = chrome.visible,
                playPauseRequester = playPauseRequester,
                backRequester = backRequester,
                entryRequester = entryRequester,
                onAnyControlFocused = chrome::interact,
                onBack = onClose,
                onTogglePlayPause = togglePlayPause,
                onSeekBy = seekBy,
                preroll = preroll,
            )
        }

        PoliteAnnouncement(
            when {
                state.phase == TrailerPhase.Paused -> "Paused: $title"
                // One sentence from loading to the end, so each trailer is named once.
                preroll != null -> "$typeLabel: $title"
                state.phase == TrailerPhase.Playing -> "Playing: $title"
                state.phase == TrailerPhase.Loading -> "Loading trailer"
                else -> null
            },
        )
    }
}

@Composable
private fun PlayerChrome(
    title: String,
    typeLabel: String,
    state: TrailerPlayerState,
    visible: Boolean,
    playPauseRequester: FocusRequester,
    backRequester: FocusRequester,
    entryRequester: FocusRequester,
    onAnyControlFocused: () -> Unit,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Double) -> Unit,
    preroll: PrerollControls?,
) {
    PlayerChromeFrame(
        visible = visible,
        topBar = {
            PlayerTopBar(
                title = title,
                subtitle = typeLabel,
                backRequester = backRequester,
                downRequester = entryRequester,
                backTag = "trailer_back",
                onBack = onBack,
                onFocused = onAnyControlFocused,
                closeLabel = "Close trailer",
            )
        },
        middle = {
            if (state.phase == TrailerPhase.Loading) {
                PlayerHoldMessage(text = "Loading trailer…", tag = "trailer_loading")
            }
        },
    ) {
        PlayerTransportRow {
            SeekTransportButtons(
                tagPrefix = "trailer_",
                playing = state.playWhenReady,
                playPauseRequester = playPauseRequester,
                upRequester = backRequester,
                onTogglePlayPause = onTogglePlayPause,
                onSeekBy = onSeekBy,
                isLast = preroll == null,
                onFocused = onAnyControlFocused,
            )
            if (preroll != null) {
                PrerollButtons(preroll, skipRequester = entryRequester, upRequester = backRequester)
            }
        }
        PlayerSeekBar(
            currentTimeSec = state.currentTimeSec,
            durationSec = state.durationSec,
            seekTrackTag = "trailer_seek_track",
        )
    }
}

// The outer net, deliberately later than the engine's in-page API-load guard: that one names the
// narrower cause and must get to report first, this one catches everything else that stalls.
internal const val TRAILER_WATCHDOG_MS = 12_000L
