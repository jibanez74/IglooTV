package com.igloo.blindpenguincoder.feature.shared

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooInlineError
import com.igloo.blindpenguincoder.core.ui.pinnedSideways

/** Polite: the surface around it keeps working and nothing waits on it. */
@Composable
internal fun ProgressSyncRetry(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    retryModifier: Modifier = Modifier,
) {
    IglooInlineError(
        message = message,
        actionText = "Retry",
        actionSemanticLabel = "Retry saving playback progress",
        onAction = onRetry,
        actionModifier = retryModifier,
        liveRegionMode = LiveRegionMode.Polite,
        modifier = modifier.width(IglooTheme.layout.dialogWidth),
    )
}

@Composable
internal fun DetailsProgressSyncRetry(
    message: String,
    onRetry: () -> Unit,
    requester: FocusRequester,
    upRequester: FocusRequester?,
    downRequester: FocusRequester?,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    tagPrefix: String = "details_",
) {
    ProgressSyncRetry(
        message = message,
        onRetry = onRetry,
        retryModifier = Modifier
            .focusRequester(requester)
            .pinnedSideways(up = upRequester, down = downRequester)
            .onFocusChanged { onFocusChanged(it.isFocused) }
            .testTag("${tagPrefix}progress_retry"),
        modifier = modifier.testTag("${tagPrefix}progress_error"),
    )
}
