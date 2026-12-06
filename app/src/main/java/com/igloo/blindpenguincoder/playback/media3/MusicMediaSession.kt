@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.session.MediaSession
import com.igloo.blindpenguincoder.playback.model.MusicPlayTrack

/**
 * Carried per media item so the session follows track changes itself; Media3 loads [artworkUrl]
 * itself.
 */
internal fun musicMediaMetadata(track: MusicPlayTrack, artworkUrl: String?): MediaMetadata = MediaMetadata.Builder()
    .setTitle(track.title)
    .setArtist(track.artistName)
    .setAlbumTitle(track.albumTitle)
    .setArtworkUri(artworkUrl?.let(Uri::parse))
    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
    .build()

/**
 * Artwork uses its own authenticated stack, so a rejected cover never invalidates the active
 * profile.
 */
internal fun buildMusicMediaSession(
    context: Context,
    player: Player,
    sessionKey: String,
    artworkDataSourceFactory: DataSource.Factory,
): MediaSession = buildIglooMediaSession(
    context = context,
    player = player,
    idPrefix = "music-$sessionKey",
    bitmapLoader = musicArtworkBitmapLoader(context, artworkDataSourceFactory),
)

/**
 * Capped as Media3's default loader is, so a large cover is subsampled on decode instead of OOMing.
 */
internal fun musicArtworkBitmapLoader(
    context: Context,
    artworkDataSourceFactory: DataSource.Factory,
): BitmapLoader = DataSourceBitmapLoader.Builder(context)
    .setDataSourceFactory(artworkDataSourceFactory)
    .setMaximumOutputDimension(MediaSession.getBitmapDimensionLimit(context) * 2 - 1)
    .build()
