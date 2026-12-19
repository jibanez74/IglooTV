package com.igloo.blindpenguincoder.playback.media3

import com.igloo.blindpenguincoder.core.network.causeChain
import java.io.IOException
import java.util.WeakHashMap

/** Each merged source gets its own identity, even when reselecting the same track. */
internal class SubtitleFailureRecovery {
    class Stream(val typeIndex: Int)

    private val loads = WeakHashMap<Throwable, Stream>()
    var active: Stream? = null
        private set
    private var failed: Stream? = null
    private var replaced: Stream? = null

    val needsReplacement: Boolean get() = failed != null

    fun changeSource(typeIndex: Int?, recovering: Boolean = false): Stream? {
        replaced = if (recovering) failed else null
        failed = null
        active = typeIndex?.let(::Stream)
        return active
    }

    // Record on the loader thread before posting to main. Media3 may deliver the wrapped
    // exception first. Weak keys let discarded loads expire with their callbacks.
    fun recordLoad(stream: Stream, failure: IOException) {
        synchronized(loads) { loads[failure] = stream }
    }

    fun reportedStream(error: Throwable): Stream? =
        synchronized(loads) { error.causeChain().firstNotNullOfOrNull { loads[it] } }

    enum class Action { Drop, Prepare, Ignore }

    /** Main thread only. Only the immediate replacement may need a second prepare. */
    fun report(stream: Stream, playerIdle: Boolean): Action = when {
        stream === active && failed == null -> {
            failed = stream
            Action.Drop
        }
        stream === replaced && playerIdle -> {
            replaced = null
            Action.Prepare
        }
        else -> Action.Ignore
    }
}
