package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import com.igloo.blindpenguincoder.core.design.IglooTheme
import kotlinx.coroutines.flow.drop

/** §9.1. Up and down move focus instead of the cursor; left leaves only when the field is empty. */
@Composable
fun IglooTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    placeholder: String? = null,
    isPassword: Boolean = false,
    errorText: String? = null,
    enabled: Boolean = true,
    labelVisible: Boolean = true,
    leadingIcon: ImageVector? = null,
    focusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    leftFocusRequester: FocusRequester? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
) {
    val colors = IglooTheme.colors
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    // Keep credentials out of saved instance state. The ViewModel owns the field value.
    val state = remember { TextFieldState(value) }
    val onEdit by rememberUpdatedState(onValueChange)
    LaunchedEffect(value) {
        // Preserve selection during typing and don't report voice results or clears as edits.
        if (!state.text.contentEquals(value)) state.setTextAndPlaceCursorAtEnd(value)
        snapshotFlow { state.text.toString() }.drop(1).collect { onEdit(it) }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        if (labelVisible) {
            IglooText(
                text = label,
                style = IglooTheme.typography.label,
                color = colors.mutedForeground,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = IglooTheme.sizes.fieldHeight)
                .focusRing(
                    focused = focused,
                    radius = IglooTheme.radius.lg,
                    fill = colors.muted,
                    hasError = errorText != null,
                    // No focus scale: a scaled layer mis-anchors the IME's cursor rect, and
                    // resampled glyphs are soft on the one control read character by character.
                    scaleOnFocus = false,
                )
                .padding(horizontal = IglooTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
        ) {
            if (leadingIcon != null) {
                IglooGlyph(icon = leadingIcon, tint = colors.mutedForeground)
            }
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                val inputModifier = Modifier
                    .fillMaxWidth()
                    .withRequester(focusRequester)
                    .then(fieldModifier)
                    .focusProperties {
                        upFocusRequester?.let { up = it }
                        downFocusRequester?.let { down = it }
                        leftFocusRequester?.let { left = it }
                    }
                    .onFocusChanged { focused = it.isFocused }
                    // BasicTextField consumes up/down for the cursor, trapping remote focus
                    // when the IME is closed.
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown) {
                            when (event.key) {
                                Key.DirectionDown -> {
                                    focusManager.moveFocus(FocusDirection.Down)
                                    true
                                }
                                Key.DirectionUp -> {
                                    focusManager.moveFocus(FocusDirection.Up)
                                    true
                                }
                                Key.DirectionLeft -> if (state.text.isEmpty() && leftFocusRequester != null) {
                                    focusManager.moveFocus(FocusDirection.Left)
                                    true
                                } else {
                                    false
                                }
                                else -> false
                            }
                        } else {
                            false
                        }
                    }
                    .semantics {
                        contentDescription = label
                        if (errorText != null) error(errorText)
                    }
                val style = IglooTheme.typography.bodyLarge.copy(color = colors.foreground)
                val cursor = SolidColor(colors.primary)
                if (isPassword) {
                    BasicSecureTextField(
                        state = state,
                        modifier = inputModifier,
                        enabled = enabled,
                        textStyle = style,
                        cursorBrush = cursor,
                        keyboardOptions = keyboardOptions,
                        onKeyboardAction = onKeyboardAction,
                        textObfuscationMode = TextObfuscationMode.Hidden,
                    )
                } else {
                    BasicTextField(
                        state = state,
                        modifier = inputModifier,
                        enabled = enabled,
                        textStyle = style,
                        cursorBrush = cursor,
                        keyboardOptions = keyboardOptions,
                        onKeyboardAction = onKeyboardAction,
                        lineLimits = TextFieldLineLimits.SingleLine,
                    )
                }
                if (state.text.isEmpty() && placeholder != null) {
                    IglooText(
                        text = placeholder,
                        style = IglooTheme.typography.bodyLarge,
                        color = colors.mutedForeground.copy(alpha = 0.6f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
