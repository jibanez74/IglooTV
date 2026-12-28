package com.igloo.blindpenguincoder.core.storage

import com.igloo.blindpenguincoder.playback.model.HLS_VIDEO_CODEC_HEVC
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPreferencesStoreTest {

    private val dataStore = InMemoryPreferencesDataStore()
    private val store = PlaybackPreferencesStore(dataStore)

    @Test
    fun `with nothing stored the device check decides alone`() = runTest {
        assertTrue(store.hevcCopyEnabled.first())
        assertEquals(HLS_VIDEO_CODEC_HEVC, store.hlsVideoCodecs(HLS_VIDEO_CODEC_HEVC))
        assertNull(store.hlsVideoCodecs(null))
    }

    @Test
    fun `turning it off withdraws the declaration from the next stream and on restores it`() = runTest {
        store.saveHevcCopyEnabled(false)
        assertNull(store.hlsVideoCodecs(HLS_VIDEO_CODEC_HEVC))

        store.saveHevcCopyEnabled(true)
        assertEquals(HLS_VIDEO_CODEC_HEVC, store.hlsVideoCodecs(HLS_VIDEO_CODEC_HEVC))
    }

    @Test
    fun `turning it on cannot declare what the device check refused`() = runTest {
        store.saveHevcCopyEnabled(true)
        assertNull(store.hlsVideoCodecs(null))
    }

    @Test
    fun `the choice outlives the store that saved it`() = runTest {
        store.saveHevcCopyEnabled(false)
        assertFalse(PlaybackPreferencesStore(dataStore).hevcCopyEnabled.first())
    }
}
