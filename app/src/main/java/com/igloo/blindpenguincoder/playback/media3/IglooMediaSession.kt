@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import android.app.PendingIntent
import android.content.Context
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.BitmapLoader
import androidx.media3.session.MediaSession
import java.util.concurrent.atomic.AtomicLong

private val sessionInstance = AtomicLong(0)

/**
 * Media3's default callback is kept on purpose: it splits play/pause/PLAY_PAUSE and SKIP like the
 * on-screen key map (§11.8). [bitmapLoader] attaches the bearer system surfaces cannot.
 */
internal fun buildIglooMediaSession(
    context: Context,
    player: Player,
    idPrefix: String,
    bitmapLoader: BitmapLoader,
): MediaSession {
    val builder = MediaSession.Builder(context, player)
        // On error-Retry the replacement session is built before the old one is released, and two
        // live sessions with equal ids throw.
        .setId("$idPrefix-${sessionInstance.incrementAndGet()}")
        .setBitmapLoader(bitmapLoader)
    context.packageManager.getLeanbackLaunchIntentForPackage(context.packageName)?.let { launch ->
        builder.setSessionActivity(
            PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_IMMUTABLE),
        )
    }
    return builder.build()
}
