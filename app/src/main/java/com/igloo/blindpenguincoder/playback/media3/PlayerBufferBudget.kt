@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator

/**
 * Media3 buffers ~144 MB on the Java heap by default; on a 192 MB heap a high-bitrate remux crashed
 * the app. Loads stop at a third of the heap, and the allocator caps in-progress loads at half.
 */
internal class HeapBoundedLoadControl(
    private val delegate: LoadControl,
    private val capBytes: Long,
) : LoadControl {

    private val allocators = HashMap<PlayerId, BoundedAllocator>()

    @Volatile
    var playerNeedsData: Boolean = false
        set(value) {
            field = value
            synchronized(allocators) { allocators.values.forEach { it.playerNeedsData = value } }
        }

    override fun getAllocator(playerId: PlayerId): Allocator = synchronized(allocators) {
        allocators.getOrPut(playerId) {
            BoundedAllocator(delegate.getAllocator(playerId), capBytes)
                .also { it.playerNeedsData = playerNeedsData }
        }
    }

    override fun onPrepared(playerId: PlayerId) = delegate.onPrepared(playerId)

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>,
    ) = delegate.onTracksSelected(parameters, trackGroups, trackSelections)

    override fun onStopped(playerId: PlayerId) = delegate.onStopped(playerId)

    override fun onReleased(playerId: PlayerId) {
        delegate.onReleased(playerId)
        synchronized(allocators) { allocators.remove(playerId) }
    }

    override fun getBackBufferDurationUs(playerId: PlayerId): Long =
        delegate.getBackBufferDurationUs(playerId)

    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean =
        delegate.retainBackBufferFromKeyframe(playerId)

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean =
        delegate.shouldContinueLoading(parameters)

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean =
        delegate.shouldStartPlayback(parameters)

    override fun shouldContinuePreloading(
        playerId: PlayerId,
        timeline: Timeline,
        mediaPeriodId: MediaSource.MediaPeriodId,
        bufferedDurationUs: Long,
    ): Boolean =
        delegate.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)
}

/**
 * Callers must set [HeapBoundedLoadControl.playerNeedsData], or a stalled player can't pass the
 * cap.
 */
internal fun heapBoundedLoadControl(): HeapBoundedLoadControl {
    val maxHeapBytes = Runtime.getRuntime().maxMemory()
    return HeapBoundedLoadControl(
        delegate = DefaultLoadControl.Builder()
            .setTargetBufferBytes(videoBufferBudgetBytes(maxHeapBytes))
            .build(),
        capBytes = allocationCapBytes(maxHeapBytes),
    )
}

internal fun videoBufferBudgetBytes(maxHeapBytes: Long): Int =
    minOf(maxHeapBytes / 3, MEDIA3_DEFAULT_BUFFER_BYTES.toLong()).toInt()

internal fun allocationCapBytes(maxHeapBytes: Long): Long = maxHeapBytes / 2

internal const val MEDIA3_DEFAULT_BUFFER_BYTES =
    DefaultLoadControl.DEFAULT_VIDEO_BUFFER_SIZE + DefaultLoadControl.DEFAULT_AUDIO_BUFFER_SIZE
