package com.igloo.blindpenguincoder.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.data.repository.AuthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val isSubmitting: Boolean = false,
    val error: String? = null,
    /** Keys the focus hand-back after a submission; [error] alone cannot re-fire on a repeat. */
    val completedAttempts: Int = 0,
)

class LoginViewModel(
    private val authRepository: AuthRepository,
    private val sessionManager: SessionManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    /** A token was issued but the user fetch failed; resubmitting resumes it, not a second login. */
    private var awaitingUser = false

    fun onEmailChange(value: String) {
        updateCredentials { it.copy(email = value) }
    }

    fun onPasswordChange(value: String) {
        updateCredentials { it.copy(password = value) }
    }

    fun submit() {
        val current = _uiState.value
        if (current.isSubmitting) return
        if (!awaitingUser && (current.email.isBlank() || current.password.isBlank())) {
            finishAttempt("Enter your email and password.")
            return
        }
        _uiState.update { it.copy(isSubmitting = true, error = null) }
        viewModelScope.launch {
            // Logging in again would mint a second device token for the same user.
            if (!awaitingUser) {
                val login = authRepository.deviceLogin(current.email.trim(), current.password)
                if (login is ApiResult.Failure) {
                    finishAttempt(login.error.toDisplayMessage())
                    return@launch
                }
                awaitingUser = true
                _uiState.update { it.copy(password = "") }
            }
            when (val result = sessionManager.completeSignIn()) {
                SignInResult.Authenticated, SignInResult.PinRequired -> {
                    awaitingUser = false
                    finishAttempt(error = null, clearPassword = true)
                }
                SignInResult.Revoked -> {
                    awaitingUser = false
                    finishAttempt(AppError.Unauthorized.toDisplayMessage())
                }
                is SignInResult.Failed -> finishAttempt(result.error.toDisplayMessage())
            }
        }
    }

    private fun finishAttempt(error: String?, clearPassword: Boolean = false) = _uiState.update {
        it.copy(
            isSubmitting = false,
            error = error,
            password = if (clearPassword) "" else it.password,
            completedAttempts = it.completedAttempts + 1,
        )
    }

    private fun updateCredentials(transform: (LoginUiState) -> LoginUiState) {
        awaitingUser = false
        _uiState.update { transform(it).copy(error = null) }
    }

    fun clearPassword() {
        _uiState.update { it.copy(password = "") }
    }

    fun retryRestore() {
        viewModelScope.launch { sessionManager.restore() }
    }

    fun changeServer() {
        sessionManager.requireServerChange()
    }

    fun cancel() {
        viewModelScope.launch { sessionManager.cancelAddProfile() }
    }
}
