package com.igloo.blindpenguincoder.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.data.model.ProfileSummary
import com.igloo.blindpenguincoder.data.repository.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProfilePickerUiState(
    val signingInUserId: Long? = null,
    val error: String? = null,
    /** Changes even when the same tile fails twice, to key the focus hand-back. */
    val lastAttemptedUserId: Long? = null,
    val completedAttempts: Int = 0,
)

class ProfilePickerViewModel(
    private val sessionManager: SessionManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfilePickerUiState())
    val uiState: StateFlow<ProfilePickerUiState> = _uiState.asStateFlow()

    /** The tile's PIN badge can be stale, so [SessionManager.signInAs] asks the server instead. */
    fun select(profile: ProfileSummary) {
        if (_uiState.value.signingInUserId != null) return
        _uiState.update { it.copy(signingInUserId = profile.userId, error = null) }
        viewModelScope.launch {
            val result = sessionManager.signInAs(profile)
            _uiState.update {
                it.copy(
                    signingInUserId = null,
                    error = (result as? SignInResult.Failed)?.error?.toDisplayMessage(),
                    lastAttemptedUserId = profile.userId,
                    completedAttempts = it.completedAttempts + 1,
                )
            }
        }
    }

    fun addProfile(profileCount: Int) {
        if (profileCount >= ProfileRepository.MAX_PROFILES) {
            _uiState.update {
                it.copy(
                    error = "This TV holds ${ProfileRepository.MAX_PROFILES} profiles. To add " +
                        "someone else, sign in as one of them and use Sign out.",
                )
            }
            return
        }
        viewModelScope.launch { sessionManager.addProfile() }
    }

    fun changeServer() {
        sessionManager.requireServerChange()
    }

    fun retryRestore() {
        viewModelScope.launch { sessionManager.restore() }
    }

    /** Activity-scoped, so it would otherwise show a failure from an earlier visit. */
    fun reset() {
        _uiState.value = ProfilePickerUiState()
    }
}
