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

data class PinEntryUiState(
    val enteredCount: Int = 0,
    val isVerifying: Boolean = false,
    val error: String? = null,
    /** Keys the indicator's shake; [error] alone cannot re-fire on a repeated rejection. */
    val rejections: Int = 0,
)

const val PIN_LENGTH = 4

/** The server checks the PIN; it is a convenience gate over a valid device token, not a 2FA. */
class PinEntryViewModel(
    private val authRepository: AuthRepository,
    private val sessionManager: SessionManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PinEntryUiState())
    val uiState: StateFlow<PinEntryUiState> = _uiState.asStateFlow()

    /** Kept out of the UI state so it can never reach a composable or saved state. */
    private var pin = ""

    fun append(digit: Char) {
        if (!digit.isDigit()) return
        val current = _uiState.value
        if (current.isVerifying || current.enteredCount >= PIN_LENGTH) return
        pin += digit
        _uiState.update { it.copy(enteredCount = pin.length, error = null) }
        if (pin.length == PIN_LENGTH) verify()
    }

    fun delete() = replacePin { it.dropLast(1) }

    fun clear() = replacePin { "" }

    private fun replacePin(edit: (String) -> String) {
        if (_uiState.value.isVerifying || pin.isEmpty()) return
        pin = edit(pin)
        _uiState.update { it.copy(enteredCount = pin.length, error = null) }
    }

    fun back() {
        viewModelScope.launch { sessionManager.switchProfile() }
    }

    /** Activity-scoped and keyed by profile, so it would otherwise reopen on "Incorrect PIN." */
    fun reset() {
        pin = ""
        _uiState.value = PinEntryUiState()
    }

    private fun verify() {
        val submitted = pin
        _uiState.update { it.copy(isVerifying = true, error = null) }
        viewModelScope.launch {
            when (val result = authRepository.verifyPin(submitted)) {
                is ApiResult.Success -> if (result.value) finishSignIn() else reject("Incorrect PIN.")
                // A wrong PIN is a 200 with valid=false, so a 401 means the device token is dead.
                is ApiResult.Failure -> if (result.error == AppError.Unauthorized) {
                    sessionManager.onActiveSessionRevoked()
                } else {
                    reject(result.error.toPinDisplayMessage())
                }
            }
        }
    }

    private suspend fun finishSignIn() {
        pin = ""
        when (val result = sessionManager.completeSignIn()) {
            SignInResult.Authenticated, SignInResult.PinRequired -> Unit
            SignInResult.Revoked -> sessionManager.onActiveSessionRevoked()
            is SignInResult.Failed -> reject(result.error.toPinDisplayMessage())
        }
    }

    private fun reject(message: String) {
        pin = ""
        _uiState.update {
            it.copy(
                enteredCount = 0,
                isVerifying = false,
                error = message,
                rejections = it.rejections + 1,
            )
        }
    }
}
