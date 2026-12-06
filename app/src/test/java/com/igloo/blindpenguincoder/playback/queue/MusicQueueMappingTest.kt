package com.igloo.blindpenguincoder.playback.queue

import com.igloo.blindpenguincoder.data.model.trackListItem
import com.igloo.blindpenguincoder.playback.model.MusicPlayTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class MusicQueueMappingTest {

    @Test
    fun `a library row maps milliseconds to seconds and carries its own metadata`() {
        val track = trackListItem(900, "Yesterday").toMusicPlayTrack()

        assertEquals(900L, track.id)
        assertEquals("Yesterday", track.title)
        assertEquals(125.0, track.durationSec, 0.0)
        assertEquals("The Beatles", track.artistName)
        assertEquals("Help!", track.albumTitle)
        assertEquals("https://i.scdn.co/image/help.jpg", track.coverUrl)
    }

    @Test
    fun `invalid wrappers and a missing duration become null and zero`() {
        val track = trackListItem(900, "Yesterday", durationMs = 0, musician = null, album = null)
            .toMusicPlayTrack()

        assertEquals(0.0, track.durationSec, 0.0)
        assertNull(track.artistName)
        assertNull(track.albumTitle)
        assertNull(track.coverUrl)
    }

    @Test
    fun `a blank wrapper is absent, the album page's rule`() {
        val track = trackListItem(900, "Yesterday", musician = "  ", cover = "").toMusicPlayTrack()

        assertNull(track.artistName)
        assertNull(track.coverUrl)
    }

    @Test
    fun `a shuffled queue is a permutation on a copy with duplicates dropped`() {
        val original = (1L..6L).map { MusicPlayTrack(it, "T$it", 100.0) } +
            MusicPlayTrack(3, "T3 again", 100.0)
        val snapshot = original.toList()

        val shuffles = (1L..5L).map { seed -> original.shuffledQueue(Random(seed)) }

        shuffles.forEach { shuffled ->
            assertEquals((1L..6L).toSet(), shuffled.map { it.id }.toSet())
            assertEquals(6, shuffled.size)
        }
        // Any one seed may land on the identity; five in a row cannot.
        assertTrue(shuffles.any { it != original.take(6) })
        assertEquals(snapshot, original)
    }
}
