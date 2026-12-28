package com.igloo.blindpenguincoder.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.core.storage.PlaybackPreferencesStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class HevcCopySetting { On, Off, Unavailable }

/** [hevcCopy] is null until the stored choice and the device check are both in. */
data class SettingsUiState(val hevcCopy: HevcCopySetting? = null)

class SettingsViewModel(
    private val preferences: PlaybackPreferencesStore,
    private val deviceHlsVideoCodecs: Flow<String?>,
) : ViewModel() {

    // Shared only while the app is in the foreground, so each return runs the device check again.
    val uiState: StateFlow<SettingsUiState> =
        combine(deviceHlsVideoCodecs, preferences.hevcCopyEnabled) { deviceCodecs, enabled ->
            SettingsUiState(
                hevcCopy = when {
                    deviceCodecs == null -> HevcCopySetting.Unavailable
                    enabled -> HevcCopySetting.On
                    else -> HevcCopySetting.Off
                },
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), SettingsUiState())

    /**
     * Checked once more per press: just back in the foreground, the row still shows the last
     * screen's answer.
     */
    fun setHevcCopyEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (deviceHlsVideoCodecs.first() != null) preferences.saveHevcCopyEnabled(enabled)
        }
    }
}
