package com.igloo.blindpenguincoder.feature.player

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withResumed
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.data.model.PrerollTrailer
import com.igloo.blindpenguincoder.playback.youtube.TrailerPhase
import com.igloo.blindpenguincoder.playback.youtube.TrailerPlayerEngine
import com.igloo.blindpenguincoder.playback.youtube.TrailerPlayerState
import kotlinx.coroutines.delay

internal class PrerollControls(
    /** One engine per position: two entries may name the same video. */
    val position: Int,
    val onNext: () -> Unit,
    val onStartMovie: () -> Unit,
)

/**
 * §11.8.3. Plays [trailers] in order, then [onStartMovie]. Nothing here saves progress, and no
 * failure stops short of the movie.
 */
@Composable
fun PrerollScreen(
    trailers: List<PrerollTrailer>,
    onStartMovie: () -> Unit,
    onClose: () -> Unit,
    engineFactory: (Context, String) -> TrailerPlayerEngine,
) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val shown = index
    TrailerPlayerScreen(
        videoKey = trailers[shown].youtubeKey,
        title = trailers[shown].title,
        typeLabel = "Trailer ${shown + 1} of ${trailers.size}",
        onClose = onClose,
        engineFactory = engineFactory,
        preroll = PrerollControls(
            position = shown,
            // From the trailer on screen: a press that meets its end must not skip two.
            onNext = { if (shown < trailers.lastIndex) index = shown + 1 else onStartMovie() },
            onStartMovie = onStartMovie,
        ),
    )
}

/** Only while resumed: a trailer that fails in standby must not start the next one, or the movie. */
@Composable
internal fun PrerollAdvance(
    engine: TrailerPlayerEngine,
    state: TrailerPlayerState,
    preroll: PrerollControls,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latest by rememberUpdatedState(preroll)

    val over = state.phase == TrailerPhase.Ended || state.phase == TrailerPhase.Error
    LaunchedEffect(engine, over) {
        if (!over) return@LaunchedEffect
        lifecycle.withResumed {
            if (state.playerUnavailable) latest.onStartMovie() else latest.onNext()
        }
    }

    // Asked to play and still not playing this long means YouTube is out of reach, for the next
    // trailer too. Paused counts: it stays the phase after Play until YouTube answers.
    val stalled = state.playWhenReady && !over && state.phase != TrailerPhase.Playing
    LaunchedEffect(engine, stalled) {
        if (!stalled) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(TRAILER_WATCHDOG_MS)
            latest.onStartMovie()
        }
    }
}

@Composable
internal fun PrerollButtons(
    preroll: PrerollControls,
    skipRequester: FocusRequester,
    upRequester: FocusRequester,
) {
    IglooButton(
        text = "Skip trailer",
        onClick = preroll.onNext,
        variant = IglooButtonVariant.Ghost,
        overMedia = true,
        modifier = Modifier
            .focusRequester(skipRequester)
            .transportFocus(upRequester)
            .testTag("preroll_skip"),
    )
    IglooButton(
        text = "Start movie",
        onClick = preroll.onStartMovie,
        variant = IglooButtonVariant.Ghost,
        overMedia = true,
        modifier = Modifier
            .transportFocus(upRequester, isLast = true)
            .testTag("preroll_start_movie"),
    )
}
