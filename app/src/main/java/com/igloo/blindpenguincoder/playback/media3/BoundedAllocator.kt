@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.Allocation
import androidx.media3.exoplayer.upstream.Allocator
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Past [capBytes], [allocate] waits until playback releases data. Exception: once [playerNeedsData]
 * outlasts [BUFFERING_GRACE_MS], since audio and video interleave in one load and a held loader
 * could hold the samples needed to leave buffering. The grace covers seeks, which release within ms.
 */
internal class BoundedAllocator(
    private val inner: Allocator,
    private val capBytes: Long,
    private val nanoTime: () -> Long = System::nanoTime,
) : Allocator {

    private val lock = ReentrantLock()
    private val spaceAvailable = lock.newCondition()

    @Volatile
    var playerNeedsData: Boolean = false
        set(value) {
            if (value && !field) needsDataSinceNanos = nanoTime()
            field = value
        }

    @Volatile
    private var needsDataSinceNanos = 0L

    /** Guarded by [lock]. */
    private var overflowed = false

    /**
     * Guarded by [lock]. Not read from [inner]: its production count throws once the load control
     * releases the player, while a deferred HLS cleanup can still release blocks.
     */
    private var allocatedBytes = 0L

    /**
     * Under [lock] so two loaders can't both take the last block; [inner]'s monitor is only taken
     * inside it.
     */
    override fun allocate(): Allocation = lock.withLock {
        while (isAtCap() && !starvedPastGrace()) {
            try {
                spaceAvailable.await(RECHECK_MS, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
        }
        if (isAtCap()) overflowed = true
        inner.allocate().also { allocatedBytes += inner.individualAllocationLength }
    }

    override fun release(allocation: Allocation) = lock.withLock {
        inner.release(allocation)
        allocatedBytes -= inner.individualAllocationLength
        afterRelease()
    }

    override fun release(allocationNode: Allocator.AllocationNode) = lock.withLock {
        var released = 0
        var node: Allocator.AllocationNode? = allocationNode
        while (node != null) {
            released++
            node = node.next()
        }
        inner.release(allocationNode)
        allocatedBytes -= released.toLong() * inner.individualAllocationLength
        afterRelease()
    }

    override fun trim() = inner.trim()

    override fun getTotalBytesAllocated(): Int = lock.withLock { allocatedBytes.toInt() }

    override fun getIndividualAllocationLength(): Int = inner.individualAllocationLength

    private fun starvedPastGrace(): Boolean =
        playerNeedsData && nanoTime() - needsDataSinceNanos >= BUFFERING_GRACE_MS * 1_000_000

    private fun isAtCap(): Boolean =
        allocatedBytes + inner.individualAllocationLength > capBytes

    /**
     * After an overflow the pool would keep the over-cap arrays on the heap; trim it once back
     * under.
     */
    private fun afterRelease() {
        if (overflowed && !isAtCap()) {
            inner.trim()
            overflowed = false
        }
        spaceAvailable.signalAll()
    }

    internal companion object {
        /** A wait also ends on every release; this bounds a missed wake-up and the grace. */
        const val RECHECK_MS = 100L

        const val BUFFERING_GRACE_MS = 500L
    }
}
