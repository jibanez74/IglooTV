package com.igloo.blindpenguincoder.playback.media3

import androidx.media3.datasource.DataSource
import com.igloo.blindpenguincoder.playback.hls.HlsSessionApi
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import kotlinx.coroutines.CoroutineScope

/**
 * Two factories: HLS must outlast the server's 2-minute segment long-poll, which would mask
 * progressive stalls.
 */
class VideoPlaybackServices(
    val progressiveDataSourceFactory: DataSource.Factory,
    val hlsDataSourceFactory: DataSource.Factory,
    val directStreamUrl: (media: PlaybackMediaRef) -> String,
    val hlsSessionApi: HlsSessionApi,
    val canPlayVideoMime: (mimeType: String) -> Boolean,
    val canPlayAudioMime: (mimeType: String, channels: Int?) -> Boolean,
    /** App-lifetime scope: the HLS stop request must survive the engine's release. */
    val stopScope: CoroutineScope,
    /** Suspends on the stored setting (§11.7), so a restored player cannot start ahead of it. */
    val hlsVideoCodecs: suspend () -> String? = { null },
)
