@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.session.MediaSession
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest

internal fun videoMediaMetadata(request: VideoPlayRequest): MediaMetadata =
    MediaMetadata.Builder()
        .setTitle(request.title)
        .setArtworkUri(request.posterUrl?.let(Uri::parse))
        .setMediaType(
            when (request.media) {
                is PlaybackMediaRef.Movie -> MediaMetadata.MEDIA_TYPE_MOVIE
                is PlaybackMediaRef.Episode -> MediaMetadata.MEDIA_TYPE_TV_SHOW
            },
        )
        .build()

/**
 * §11.8. The poster proxy needs a bearer system surfaces can't attach, so the player's stack loads
 * it.
 */
internal fun buildVideoMediaSession(
    context: Context,
    player: Player,
    request: VideoPlayRequest,
    dataSourceFactory: DataSource.Factory,
): MediaSession = buildIglooMediaSession(
    context = context,
    player = player,
    idPrefix = when (val media = request.media) {
        is PlaybackMediaRef.Movie -> "movie-${media.id}"
        is PlaybackMediaRef.Episode -> "episode-${media.id}"
    },
    bitmapLoader = DataSourceBitmapLoader.Builder(context)
        .setDataSourceFactory(dataSourceFactory)
        .build(),
)
