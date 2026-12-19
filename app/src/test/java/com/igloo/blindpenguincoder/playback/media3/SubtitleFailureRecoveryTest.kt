package com.igloo.blindpenguincoder.playback.media3

import com.igloo.blindpenguincoder.playback.media3.SubtitleFailureRecovery.Action
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class SubtitleFailureRecoveryTest {
    private val recovery = SubtitleFailureRecovery()
    private val stream = requireNotNull(recovery.changeSource(1))
    private val failure = IOException("subtitle 404")
    private val playerError = RuntimeException("source error", IOException("loader", failure))

    @Test
    fun `late wrapped failure from a discarded subtitle stream prepares its idle replacement once`() {
        recovery.recordLoad(stream, failure)
        assertEquals(Action.Drop, recovery.report(stream, playerIdle = false))
        recovery.changeSource(null, recovering = true)
        val reported = requireNotNull(recovery.reportedStream(playerError))
        assertEquals(Action.Prepare, recovery.report(reported, playerIdle = true))
        assertEquals(Action.Ignore, recovery.report(reported, playerIdle = true))
    }

    @Test
    fun `player error before main thread load callback drops only once`() {
        recovery.recordLoad(stream, failure)
        val reported = requireNotNull(recovery.reportedStream(playerError))
        assertEquals(Action.Drop, recovery.report(reported, playerIdle = true))
        recovery.changeSource(null, recovering = true)
        assertEquals(Action.Ignore, recovery.report(stream, playerIdle = false))
    }

    @Test
    fun `duplicate reports during a pending switch and after a healthy replacement are ignored`() {
        assertEquals(Action.Drop, recovery.report(stream, playerIdle = false))
        assertEquals(Action.Ignore, recovery.report(stream, playerIdle = true))
        recovery.changeSource(2, recovering = true)
        assertEquals(Action.Ignore, recovery.report(stream, playerIdle = false))
        recovery.changeSource(1)
        assertEquals(Action.Ignore, recovery.report(stream, playerIdle = true))
    }

    @Test
    fun `old callback cannot drop a new selection even at the same index`() {
        recovery.changeSource(2)
        val current = requireNotNull(recovery.changeSource(1))
        recovery.recordLoad(stream, failure)
        assertSame(stream, recovery.reportedStream(playerError))
        assertEquals(Action.Ignore, recovery.report(stream, playerIdle = true))
        assertEquals(Action.Drop, recovery.report(current, playerIdle = false))
    }

    @Test
    fun `another load with the same error still fails normally`() {
        recovery.recordLoad(stream, failure)
        assertNull(recovery.reportedStream(RuntimeException(IOException("subtitle 404"))))
    }

    @Test
    fun `without a discarded subtitle no player failure is ignored`() {
        assertNull(recovery.reportedStream(playerError))
    }
}
