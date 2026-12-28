package com.igloo.blindpenguincoder.core.storage

import com.igloo.blindpenguincoder.playback.model.HLS_VIDEO_CODEC_HEVC
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPreferencesStoreTest {

    private val store = PlaybackPreferencesStore(InMemoryPreferencesDataStore())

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
}
