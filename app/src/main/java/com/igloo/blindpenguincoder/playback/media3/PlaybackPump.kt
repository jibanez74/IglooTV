@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.igloo.blindpenguincoder.playback.model.msToSec

/**
 * An engine starts working in its constructor; an event beating the collector must not strand
 * Loading.
 */
internal const val ENGINE_EVENT_REPLAY = 64

/**
 * ExoPlayer has no position callback. One cadence for every player: progress arithmetic is
 * calibrated on it.
 */
internal class PlaybackTicker(
    private val handler: Handler,
    private val onTick: () -> Boolean,
) {
    private val runnable = object : Runnable {
        override fun run() {
            if (!onTick()) return
            handler.postDelayed(this, TICK_INTERVAL_MS)
        }
    }

    fun start() {
        handler.post(runnable)
    }

    fun stop() {
        handler.removeCallbacks(runnable)
    }

    companion object {
        const val TICK_INTERVAL_MS = 500L
    }
}

internal val Player.isReadyOrBuffering: Boolean
    get() = playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING

internal fun Player.durationSecOrNull(): Double? =
    duration.takeIf { it != C.TIME_UNSET }?.msToSec()

/**
 * Transport routes back through the engine so [PlaybackIntent] stays authoritative: an Assistant
 * "play" while the host is paused must not restart audio behind a covered screen (§11.8).
 */
internal open class IntentRoutingPlayer(
    player: Player,
    private val intent: PlaybackIntent,
    private val onPlay: () -> Unit,
    private val onPause: () -> Unit,
) : ForwardingPlayer(player) {

    final override fun getPlayWhenReady(): Boolean = intent.shouldPlay

    final override fun play() {
        onPlay()
    }

    final override fun pause() {
        onPause()
    }

    final override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (playWhenReady) onPlay() else onPause()
    }
}
