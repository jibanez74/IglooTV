package com.igloo.blindpenguincoder.feature.auth

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.core.ui.IglooInlineError
import com.igloo.blindpenguincoder.core.ui.IglooNotice
import com.igloo.blindpenguincoder.core.ui.IglooTextField

@Composable
fun LoginScreen(
    viewModel: LoginViewModel,
    serverOrigin: String,
    restoreError: AppError?,
    canCancel: Boolean,
    onSwitchToQuickConnect: () -> Unit,
    notice: String? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val emailFocus = remember { FocusRequester() }
    val passwordFocus = remember { FocusRequester() }
    val arrival = rememberAuthArrival()
    val keyboard = LocalSoftwareKeyboardController.current
    val submit = {
        keyboard?.hide()
        viewModel.submit()
    }

    AuthSurface(
        title = "Sign in to Igloo",
        subtitle = serverOrigin,
        arrival = arrival,
        busy = state.isSubmitting,
    ) {
        RestoreErrorRetry(restoreError, viewModel::retryRestore)
        state.error?.let { message ->
            IglooInlineError(message = message)
        }
        if (notice != null) {
            IglooNotice(text = notice)
        }
        IglooTextField(
            value = state.email,
            onValueChange = viewModel::onEmailChange,
            label = "Email",
            enabled = !state.isSubmitting,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next,
            ),
            onKeyboardAction = { passwordFocus.requestFocus() },
            focusRequester = emailFocus,
            downFocusRequester = passwordFocus,
            modifier = Modifier.fillMaxWidth(),
        )
        IglooTextField(
            value = state.password,
            onValueChange = viewModel::onPasswordChange,
            label = "Password",
            isPassword = true,
            errorText = state.error,
            enabled = !state.isSubmitting,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            onKeyboardAction = { submit() },
            focusRequester = passwordFocus,
            upFocusRequester = emailFocus,
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.isSubmitting) AuthBusyText("Signing in…")
        IglooButton(
            text = if (state.isSubmitting) "Signing in…" else "Sign in",
            onClick = submit,
            enabled = !state.isSubmitting,
            modifier = Modifier.fillMaxWidth(),
            semanticLabel = if (state.isSubmitting) "Signing in" else "Sign in",
        )
        IglooButton(
            text = "Use pairing code instead",
            onClick = {
                viewModel.clearPassword()
                onSwitchToQuickConnect()
            },
            variant = IglooButtonVariant.Ghost,
            enabled = !state.isSubmitting,
            modifier = Modifier.fillMaxWidth(),
            semanticLabel = "Use pairing code instead",
        )
        IglooButton(
            text = leaveActionText(canCancel),
            onClick = if (canCancel) viewModel::cancel else viewModel::changeServer,
            variant = IglooButtonVariant.Ghost,
            enabled = !state.isSubmitting,
            modifier = Modifier.fillMaxWidth(),
            semanticLabel = leaveActionSemanticLabel(canCancel),
        )
    }

    // Submitting disables every control, so focus is cleared and a failure would leave nothing
    // focused. Keyed on an attempt counter (see ServerSetupUiState.completedAttempts).
    // An answered restore takes its retry button away too.
    LaunchedEffect(arrival, state.completedAttempts, restoreError != null) { arrival.land(emailFocus) }
}
