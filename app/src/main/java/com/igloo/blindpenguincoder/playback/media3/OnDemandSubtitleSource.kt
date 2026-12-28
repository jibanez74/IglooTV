@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.trackselection.FixedTrackSelection
import androidx.media3.exoplayer.upstream.Allocator

/**
 * Lists a [subtitleStreamSource] as a track that opens only while it is selected. Merged into a
 * session, another subtitle is a track selection: the video plays on, where a new source would
 * rebuffer it. [onOtherKind] is called off the main thread for a file that turns out to hold pictures
 * where text was asked for, or the reverse: it stays quiet, and belongs in the other kind's source.
 */
internal class OnDemandSubtitleSource(
    stream: MediaSource,
    private val isBitmap: Boolean,
    private val onOtherKind: () -> Unit,
) : WrappingMediaSource(stream) {
    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod =
        OnDemandSubtitlePeriod(
            isBitmap = isBitmap,
            open = { positionUs -> mediaSource.createPeriod(id, allocator, positionUs) },
            close = mediaSource::releasePeriod,
            onOtherKind = onOtherKind,
        )

    override fun releasePeriod(mediaPeriod: MediaPeriod) = (mediaPeriod as OnDemandSubtitlePeriod).closeStream()
}

/** A failed stream only goes quiet here; its load error policy is what reports it. */
internal class OnDemandSubtitlePeriod(
    isBitmap: Boolean,
    private val open: (positionUs: Long) -> MediaPeriod,
    private val close: (MediaPeriod) -> Unit,
    private val onOtherKind: () -> Unit,
) : MediaPeriod {
    // The renderer reads how cues follow each other from this format, before the stream's own.
    private val tracks = TrackGroupArray(
        TrackGroup(
            Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(
                    if (isBitmap) Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE else Format.CUE_REPLACEMENT_BEHAVIOR_MERGE,
                )
                .build(),
        ),
    )
    private lateinit var callback: MediaPeriod.Callback
    private var stream: MediaPeriod? = null
    private var samples: SampleStream? = null
    private var positionUs = 0L

    /** Before that most of a period's calls are illegal. */
    private val preparedStream: MediaPeriod? get() = stream.takeIf { samples != null }

    fun closeStream() {
        stream?.let(close)
        stream = null
        samples = null
    }

    private fun openStream() {
        val opened = open(positionUs)
        stream = opened
        opened.prepare(
            object : MediaPeriod.Callback {
                override fun onPrepared(mediaPeriod: MediaPeriod) {
                    if (mediaPeriod !== stream) return
                    if (!fits(mediaPeriod)) return onOtherKind()
                    val streams = arrayOfNulls<SampleStream>(1)
                    val only = FixedTrackSelection(mediaPeriod.trackGroups[0], /* track= */ 0)
                    mediaPeriod.selectTracks(arrayOf(only), BooleanArray(1), streams, BooleanArray(1), positionUs)
                    samples = streams[0]
                    callback.onContinueLoadingRequested(this@OnDemandSubtitlePeriod)
                }

                override fun onContinueLoadingRequested(source: MediaPeriod) {
                    if (source === stream) callback.onContinueLoadingRequested(this@OnDemandSubtitlePeriod)
                }
            },
            positionUs,
        )
    }

    /** The renderer throws on cues that do not follow each other as its track said. */
    private fun fits(opened: MediaPeriod): Boolean =
        opened.trackGroups[0].getFormat(0).cueReplacementBehavior == tracks[0].getFormat(0).cueReplacementBehavior

    override fun prepare(callback: MediaPeriod.Callback, positionUs: Long) {
        this.callback = callback
        this.positionUs = positionUs
        callback.onPrepared(this)
    }

    override fun maybeThrowPrepareError() = Unit

    override fun getTrackGroups(): TrackGroupArray = tracks

    override fun selectTracks(
        selections: Array<out ExoTrackSelection?>,
        mayRetainStreamFlags: BooleanArray,
        streams: Array<SampleStream?>,
        streamResetFlags: BooleanArray,
        positionUs: Long,
    ): Long {
        this.positionUs = positionUs
        for (index in selections.indices) {
            if (streams[index] != null && (selections[index] == null || !mayRetainStreamFlags[index])) {
                closeStream()
                streams[index] = null
            }
            if (streams[index] == null && selections[index] != null) {
                openStream()
                streams[index] = Samples()
                streamResetFlags[index] = true
            }
        }
        return positionUs
    }

    override fun discardBuffer(positionUs: Long, toKeyframe: Boolean) {
        preparedStream?.discardBuffer(positionUs, toKeyframe)
    }

    override fun readDiscontinuity(): Long = preparedStream?.readDiscontinuity() ?: C.TIME_UNSET

    override fun seekToUs(positionUs: Long): Long {
        this.positionUs = positionUs
        return preparedStream?.seekToUs(positionUs) ?: positionUs
    }

    override fun getAdjustedSeekPositionUs(positionUs: Long, seekParameters: SeekParameters): Long = positionUs

    override fun getBufferedPositionUs(): Long = preparedStream?.bufferedPositionUs ?: C.TIME_END_OF_SOURCE

    override fun getNextLoadPositionUs(): Long = preparedStream?.nextLoadPositionUs ?: C.TIME_END_OF_SOURCE

    override fun continueLoading(loadingInfo: LoadingInfo): Boolean {
        positionUs = loadingInfo.playbackPositionUs
        return preparedStream?.continueLoading(loadingInfo) ?: false
    }

    override fun isLoading(): Boolean = stream?.isLoading ?: false

    override fun reevaluateBuffer(positionUs: Long) {
        preparedStream?.reevaluateBuffer(positionUs)
    }

    private inner class Samples : SampleStream {
        override fun isReady(): Boolean = samples?.isReady ?: false

        override fun maybeThrowError() = Unit

        override fun readData(formatHolder: FormatHolder, buffer: DecoderInputBuffer, readFlags: Int): Int =
            samples?.readData(formatHolder, buffer, readFlags) ?: C.RESULT_NOTHING_READ

        override fun skipData(positionUs: Long): Int = samples?.skipData(positionUs) ?: 0
    }
}
