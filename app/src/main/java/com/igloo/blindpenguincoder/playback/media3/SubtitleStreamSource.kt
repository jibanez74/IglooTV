@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.IndexSeekMap
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import java.io.IOException

/**
 * The original track (PGS, VobSub, SSA...) alone in Matroska, already on the session's timeline.
 */
internal fun subtitleStreamSource(
    url: String,
    dataSourceFactory: DataSource.Factory,
    onLoadFailed: (IOException) -> Unit,
): MediaSource = SubtitleStreamMediaSource(
    ProgressiveMediaSource.Factory(dataSourceFactory, ExtractorsFactory { arrayOf(SubtitleStreamExtractor()) })
        .setLoadErrorHandlingPolicy(SubtitleStreamLoadErrorPolicy(onLoadFailed))
        .createMediaSource(
            MediaItem.Builder()
                .setUri(url)
                .setMimeType(MimeTypes.APPLICATION_MATROSKA)
                .build(),
        ),
)

private class SubtitleStreamMediaSource(stream: MediaSource) : WrappingMediaSource(stream) {
    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod =
        SubtitleStreamPeriod(mediaSource.createPeriod(id, allocator, startPositionUs))

    override fun releasePeriod(mediaPeriod: MediaPeriod) {
        mediaSource.releasePeriod((mediaPeriod as SubtitleStreamPeriod).stream)
    }
}

/**
 * A merged source only loads its furthest-behind child, and a sparse track's position sticks at its
 * last cue, stalling the video. Reporting no position while loading lets the video load by its
 * buffer.
 */
internal class SubtitleStreamPeriod(val stream: MediaPeriod) : MediaPeriod by stream {
    override fun prepare(callback: MediaPeriod.Callback, positionUs: Long) {
        stream.prepare(
            object : MediaPeriod.Callback {
                override fun onPrepared(mediaPeriod: MediaPeriod) = callback.onPrepared(this@SubtitleStreamPeriod)

                override fun onContinueLoadingRequested(source: MediaPeriod) =
                    callback.onContinueLoadingRequested(this@SubtitleStreamPeriod)
            },
            positionUs,
        )
    }

    override fun getNextLoadPositionUs(): Long =
        if (stream.isLoading) C.TIME_END_OF_SOURCE else stream.nextLoadPositionUs
}

/**
 * Matroska reports an index-less stream unseekable and a merged source then fails every seek; one
 * seek
 * point at byte 0 makes a seek re-request the stream, which the server serves from its cached copy.
 * Marked default because a track without the default flag was left unselected, opening it twice.
 */
internal class SubtitleStreamExtractor(
    private val inner: Extractor = MatroskaExtractor(DefaultSubtitleParserFactory(), /* flags= */ 0),
) : Extractor by inner {
    override fun init(output: ExtractorOutput) {
        inner.init(
            object : ForwardingExtractorOutput(output) {
                override fun seekMap(seekMap: SeekMap) {
                    super.seekMap(STREAM_START_SEEK_MAP)
                }

                override fun track(id: Int, type: Int): TrackOutput {
                    val track = super.track(id, type)
                    return if (type == C.TRACK_TYPE_TEXT) DefaultSelectedTrackOutput(track) else track
                }
            },
        )
    }

    private companion object {
        val STREAM_START_SEEK_MAP = IndexSeekMap(
            /* positions= */ longArrayOf(0),
            /* timesUs= */ longArrayOf(0),
            /* durationUs= */ C.TIME_UNSET,
        )
    }
}

internal class DefaultSelectedTrackOutput(private val inner: TrackOutput) : TrackOutput by inner {
    override fun format(format: Format) {
        inner.format(format.buildUpon().setSelectionFlags(format.selectionFlags or C.SELECTION_FLAG_DEFAULT).build())
    }
}

/**
 * Never retried: Media3's retry of a length-less stream restarts it at a jump or waits silently for
 * a seek. Media3 calls this off the main thread.
 */
internal class SubtitleStreamLoadErrorPolicy(
    private val onLoadFailed: (IOException) -> Unit,
) : LoadErrorHandlingPolicy {
    override fun getFallbackSelectionFor(
        fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo,
    ): LoadErrorHandlingPolicy.FallbackSelection? = null

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        onLoadFailed(loadErrorInfo.exception)
        return C.TIME_UNSET
    }

    override fun getMinimumLoadableRetryCount(dataType: Int): Int = 0
}
