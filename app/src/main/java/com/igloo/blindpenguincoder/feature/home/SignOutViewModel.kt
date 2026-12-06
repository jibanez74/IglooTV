package com.igloo.blindpenguincoder.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.feature.auth.SessionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SignOutUiState(
    val confirming: Boolean = false,
    val pending: Boolean = false,
)

/**
 * §9.3. [SessionManager.logout] runs in application scope, so clearing this ViewModel cannot
 * leave a credential behind.
 */
class SignOutViewModel(
    private val sessionManager: SessionManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SignOutUiState())
    val uiState: StateFlow<SignOutUiState> = _uiState.asStateFlow()

    fun request() {
        if (_uiState.value.pending) return
        _uiState.value = SignOutUiState(confirming = true)
    }

    /**
     * While a revoke is in flight `pending` survives, so [request] can't re-ask; only [confirm]
     * clears it.
     */
    fun dismiss() {
        _uiState.update { SignOutUiState(pending = it.pending) }
    }

    fun confirm() {
        if (!_uiState.value.confirming || _uiState.value.pending) return
        _uiState.update { it.copy(pending = true) }
        viewModelScope.launch {
            try {
                sessionManager.logout()
            } finally {
                // Reset even if the scope is cancelled: this instance can be reused when the same
                // Activity signs back in, and a stale flag would resurrect the dialog.
                _uiState.value = SignOutUiState()
            }
        }
    }
}
