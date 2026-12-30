package com.igloo.blindpenguincoder.feature.player

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.igloo.blindpenguincoder.feature.auth.LocalNetworkRecovery

/**
 * §11.8: a lifecycle silence is not transport intent. A configuration teardown keeps the user's
 * choice; a real background trip releases the engine and comes back paused.
 */
@Stable
internal class PlayerHostLifecycleState(intent: MutableState<Boolean>) {

    var playWhenReadyIntent: Boolean by intent

    var reloadKey: Int by mutableIntStateOf(0)
        private set

    private var lifecycleSilenced = false
    private var hostPausePending = false
    private var releasedForBackground = false

    /** Dropped while silenced: that `false` is the standby's, not the user's. */
    fun onEnginePlayWhenReady(playWhenReady: Boolean) {
        if (!lifecycleSilenced) playWhenReadyIntent = playWhenReady
    }

    fun rebuildEngine(playWhenReady: Boolean) {
        playWhenReadyIntent = playWhenReady
        reloadKey += 1
    }

    /**
     * [rebuildEngine] with the current intent, for an answer that can come at any time: nothing plays
     * behind another app, and a return from there rebuilds by itself.
     */
    fun rebuildEngineLate() {
        if (!releasedForBackground) rebuildEngine(playWhenReady = playWhenReadyIntent && !lifecycleSilenced)
    }

    internal fun onHostPause() {
        lifecycleSilenced = true
        hostPausePending = true
    }

    internal fun onBackgroundRelease() {
        playWhenReadyIntent = false
        releasedForBackground = true
    }

    /** True when the return needs a replacement engine, which [rebuildEngine] then supplies. */
    internal fun onHostResume(): Boolean {
        val rebuilding = releasedForBackground
        releasedForBackground = false
        lifecycleSilenced = false
        if (rebuilding || hostPausePending) playWhenReadyIntent = false
        hostPausePending = false
        return rebuilding
    }
}

@Composable
internal fun rememberPlayerHostLifecycle(initialPlayWhenReady: Boolean): PlayerHostLifecycleState {
    val intent = rememberSaveable { mutableStateOf(initialPlayWhenReady) }
    return remember { PlayerHostLifecycleState(intent) }
}

@Composable
internal fun PlayerHostLifecycleEffect(
    host: PlayerHostLifecycleState,
    engine: Any,
    onHostPaused: () -> Unit,
    onHostResumed: () -> Unit,
    onBackgroundRelease: () -> Unit,
) {
    val context: Context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(host, engine, lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    host.onHostPause()
                    onHostPaused()
                }
                Lifecycle.Event.ON_STOP -> {
                    // A configuration change disposes the engine with the screen and must keep
                    // the saved intent; only a real trip away releases here.
                    if (context.findHostActivity()?.isChangingConfigurations != true) {
                        // The teardown runs first: the movie player persists its track
                        // selection here, and it reads the engine, not this state.
                        onBackgroundRelease()
                        host.onBackgroundRelease()
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (host.onHostResume()) {
                        host.rebuildEngine(playWhenReady = false)
                    } else {
                        onHostResumed()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

@Composable
internal fun OnNetworkRecovered(onRecovered: () -> Unit) {
    val networkRecovery = LocalNetworkRecovery.current
    var handled by remember { mutableIntStateOf(networkRecovery) }
    LaunchedEffect(networkRecovery) {
        if (networkRecovery != handled) {
            handled = networkRecovery
            onRecovered()
        }
    }
}
