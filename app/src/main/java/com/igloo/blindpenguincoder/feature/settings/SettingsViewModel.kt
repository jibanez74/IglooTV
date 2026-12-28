package com.igloo.blindpenguincoder.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.core.storage.PlaybackPreferencesStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class HevcCopySetting { On, Off, Unavailable }

/** [hevcCopy] is null until the stored choice and the device check are both in. */
data class SettingsUiState(val hevcCopy: HevcCopySetting? = null)

class SettingsViewModel(
    private val preferences: PlaybackPreferencesStore,
    private val deviceCanCopyHevc: () -> Boolean,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val available = MutableStateFlow<Boolean?>(null)

    val uiState: StateFlow<SettingsUiState> =
        combine(available, preferences.hevcCopyEnabled) { canCopy, enabled ->
            SettingsUiState(
                hevcCopy = when {
                    canCopy == null -> null
                    !canCopy -> HevcCopySetting.Unavailable
                    enabled -> HevcCopySetting.On
                    else -> HevcCopySetting.Off
                },
            )
        }.stateIn(viewModelScope, SharingStarted.Eagerly, SettingsUiState())

    /** Checked again on every return to the app: another screen may be plugged in by then. */
    fun refresh() {
        viewModelScope.launch {
            available.value = withContext(dispatcher) { deviceCanCopyHevc() }
        }
    }

    fun setHevcCopyEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.saveHevcCopyEnabled(enabled) }
    }
}
