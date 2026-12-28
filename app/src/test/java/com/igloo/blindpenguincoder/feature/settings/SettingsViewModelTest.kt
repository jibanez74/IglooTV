package com.igloo.blindpenguincoder.feature.settings

import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.MainDispatcherRule
import com.igloo.blindpenguincoder.core.storage.InMemoryPreferencesDataStore
import com.igloo.blindpenguincoder.core.storage.PlaybackPreferencesStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class SettingsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val preferences = PlaybackPreferencesStore(InMemoryPreferencesDataStore())
    private var deviceCanCopy = true
    private val model by lazy {
        SettingsViewModel(preferences, deviceCanCopyHevc = { deviceCanCopy }, dispatcher = Dispatchers.Main)
            .also { model -> main.closeAfter { model.viewModelScope.cancel() } }
    }

    private val shown get() = model.uiState.value.hevcCopy

    @Test
    fun `nothing is claimed before the device has been checked`() = runTest {
        assertNull(shown)

        model.refresh()

        assertEquals(HevcCopySetting.On, shown)
    }

    @Test
    fun `a press is stored and shown`() = runTest {
        model.refresh()

        model.setHevcCopyEnabled(false)

        assertEquals(HevcCopySetting.Off, shown)
        assertEquals(false, preferences.hevcCopyEnabled.first())
    }

    @Test
    fun `a screen that loses 4K HDR makes the setting unavailable without forgetting the choice`() = runTest {
        model.refresh()
        model.setHevcCopyEnabled(false)

        deviceCanCopy = false
        model.refresh()
        assertEquals(HevcCopySetting.Unavailable, shown)

        deviceCanCopy = true
        model.refresh()
        assertEquals(HevcCopySetting.Off, shown)
    }
}
