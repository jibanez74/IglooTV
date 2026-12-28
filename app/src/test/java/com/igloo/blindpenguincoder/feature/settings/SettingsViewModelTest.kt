package com.igloo.blindpenguincoder.feature.settings

import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.MainDispatcherRule
import com.igloo.blindpenguincoder.core.storage.InMemoryPreferencesDataStore
import com.igloo.blindpenguincoder.core.storage.PlaybackPreferencesStore
import com.igloo.blindpenguincoder.playback.model.HLS_VIDEO_CODEC_HEVC
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val preferences = PlaybackPreferencesStore(InMemoryPreferencesDataStore())
    private val deviceCodecs = MutableStateFlow<String?>(HLS_VIDEO_CODEC_HEVC)
    private var checkDone = CompletableDeferred(Unit)
    private val model by lazy {
        SettingsViewModel(
            preferences,
            deviceHlsVideoCodecs = flow {
                checkDone.await()
                emitAll(deviceCodecs)
            },
        ).also { model -> main.closeAfter { model.viewModelScope.cancel() } }
    }

    private val shown get() = model.uiState.value.hevcCopy

    private fun showScreen() = model.uiState.launchIn(model.viewModelScope)

    @Test
    fun `nothing is claimed before the device has been checked`() = runTest {
        checkDone = CompletableDeferred()
        showScreen()
        assertNull(shown)

        checkDone.complete(Unit)

        assertEquals(HevcCopySetting.On, shown)
    }

    @Test
    fun `a press is stored and shown`() = runTest {
        showScreen()

        model.setHevcCopyEnabled(false)

        assertEquals(HevcCopySetting.Off, shown)
        assertFalse(preferences.hevcCopyEnabled.first())
    }

    @Test
    fun `a screen that loses 4K HDR makes the setting unavailable without forgetting the choice`() = runTest {
        showScreen()
        model.setHevcCopyEnabled(false)

        deviceCodecs.value = null
        assertEquals(HevcCopySetting.Unavailable, shown)

        deviceCodecs.value = HLS_VIDEO_CODEC_HEVC
        assertEquals(HevcCopySetting.Off, shown)
    }

    @Test
    fun `a press ahead of the check on return is dropped where the new screen fails it`() = runTest {
        showScreen().cancel()
        deviceCodecs.value = null
        checkDone = CompletableDeferred()
        showScreen()
        assertEquals(HevcCopySetting.On, shown)

        model.setHevcCopyEnabled(false)
        checkDone.complete(Unit)

        assertEquals(HevcCopySetting.Unavailable, shown)
        assertTrue(preferences.hevcCopyEnabled.first())
    }
}
