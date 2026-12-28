package com.igloo.blindpenguincoder.feature.auth

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooInlineError
import com.igloo.blindpenguincoder.core.ui.IglooTextField

@Composable
fun ServerSetupScreen(viewModel: ServerSetupViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val fieldFocus = remember { FocusRequester() }
    val connectFocus = remember { FocusRequester() }
    val arrival = rememberAuthArrival()
    val keyboard = LocalSoftwareKeyboardController.current
    val submit = {
        keyboard?.hide()
        arrival.expectFocusToMove()
        viewModel.connect()
    }

    AuthSurface(
        title = "Connect to your Igloo server",
        subtitle = "Enter the address of your self-hosted Igloo backend.",
        arrival = arrival,
        busy = state.isConnecting,
    ) {
        state.error?.let { message ->
            IglooInlineError(message = message)
        }
        IglooTextField(
            value = state.input,
            onValueChange = viewModel::onInputChange,
            label = "Server address",
            placeholder = "http://192.168.1.5:8080",
            errorText = state.error,
            enabled = !state.isConnecting,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            ),
            onKeyboardAction = { submit() },
            focusRequester = fieldFocus,
            downFocusRequester = connectFocus,
            modifier = Modifier
                .fillMaxWidth(),
        )
        if (state.isConnecting) AuthBusyText("Checking server…")
        IglooButton(
            text = if (state.isConnecting) "Connecting…" else "Connect",
            onClick = submit,
            enabled = !state.isConnecting,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(connectFocus)
                .focusProperties { up = fieldFocus },
            semanticLabel = if (state.isConnecting) "Connecting to server" else "Connect to server",
        )
    }

    // Connecting disables the field and the button, so focus is cleared and a failure would
    // leave the screen unnavigable.
    LaunchedEffect(arrival, state.completedAttempts) {
        arrival.land(fieldFocus) {
            // Must follow the focus, which re-shows the IME. Only after a failure: on arrival the
            // keyboard is exactly what the user wants.
            if (state.error != null) keyboard?.hide()
        }
    }
}
