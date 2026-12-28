package com.igloo.blindpenguincoder.feature.settings

import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.MainDispatcherRule
import com.igloo.blindpenguincoder.core.storage.InMemoryPreferencesDataStore
import com.igloo.blindpenguincoder.core.storage.PlaybackPreferencesStore
import com.igloo.blindpenguincoder.playback.model.HLS_VIDEO_CODEC_HEVC
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class SettingsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val preferences = PlaybackPreferencesStore(InMemoryPreferencesDataStore())
    private val deviceCodecs = MutableSharedFlow<String?>()
    private val model by lazy {
        SettingsViewModel(preferences, deviceCodecs).also { model ->
            model.uiState.launchIn(model.viewModelScope)
            main.closeAfter { model.viewModelScope.cancel() }
        }
    }

    private val shown get() = model.uiState.value.hevcCopy

    @Test
    fun `nothing is claimed before the device has been checked`() = runTest {
        assertNull(shown)

        deviceCodecs.emit(HLS_VIDEO_CODEC_HEVC)

        assertEquals(HevcCopySetting.On, shown)
    }

    @Test
    fun `a press is stored and shown`() = runTest {
        assertNull(shown)
        deviceCodecs.emit(HLS_VIDEO_CODEC_HEVC)

        model.setHevcCopyEnabled(false)

        assertEquals(HevcCopySetting.Off, shown)
        assertEquals(false, preferences.hevcCopyEnabled.first())
    }

    @Test
    fun `a screen that loses 4K HDR makes the setting unavailable without forgetting the choice`() = runTest {
        model.setHevcCopyEnabled(false)

        deviceCodecs.emit(null)
        assertEquals(HevcCopySetting.Unavailable, shown)

        deviceCodecs.emit(HLS_VIDEO_CODEC_HEVC)
        assertEquals(HevcCopySetting.Off, shown)
    }
}
