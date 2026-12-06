package com.igloo.blindpenguincoder.feature.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooPinnedError
import com.igloo.blindpenguincoder.core.ui.clearedSemanticsIf
import com.igloo.blindpenguincoder.core.ui.rememberRefocusAfterSwap
import com.igloo.blindpenguincoder.core.ui.requestFocusSafely

/**
 * A details overlay's frame (section 11.4.1): the entry anchor, re-landed on a state swap only
 * when the screen owned focus, then the skeleton, the pinned error or the [content].
 *
 * While [covered] — a menu or dialog is up — the body leaves the semantics tree with
 * clearAndSetSemantics, not hideFromAccessibility: a hidden node stays in the tree and TalkBack
 * for TV leaves accessibility focus parked on it, so the reader goes silent until Back. The tags
 * and the pane title stay outside the clear. [overlays] are composed over the body.
 */
@Composable
internal fun <T> DetailsScreenFrame(
    state: DetailsState<T>,
    paneTitle: String,
    tag: String,
    retrySemanticLabel: String,
    onRetry: () -> Unit,
    spokenAccessibilityEnabled: Boolean,
    modifier: Modifier = Modifier,
    bodyTag: String? = null,
    covered: Boolean = false,
    skeleton: @Composable (entryRequester: FocusRequester) -> Unit,
    overlays: @Composable BoxScope.() -> Unit = {},
    content: @Composable (value: T, entryRequester: FocusRequester) -> Unit,
) {
    val entryRequester = remember { FocusRequester() }
    // Requested safely: a page that is only prose has nothing to anchor without a screen reader.
    LaunchedEffect(Unit) { entryRequester.requestFocusSafely() }
    // Keyed on the state's class: a Loaded republish must not yank focus back.
    val onScreenFocus = rememberRefocusAfterSwap(state::class, spokenAccessibilityEnabled) {
        entryRequester.requestFocusSafely()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(IglooTheme.colors.background)
            .onFocusChanged { onScreenFocus(it.hasFocus) }
            .semantics {
                this.paneTitle = paneTitle
                isTraversalGroup = true
            }
            .testTag(tag),
    ) {
        Box(
            modifier = Modifier
                .then(if (bodyTag != null) Modifier.testTag(bodyTag) else Modifier)
                .clearedSemanticsIf(covered),
        ) {
            when (state) {
                is DetailsState.Loading -> skeleton(entryRequester)

                is DetailsState.Error -> IglooPinnedError(
                    message = state.message,
                    actionText = "Retry",
                    actionSemanticLabel = retrySemanticLabel,
                    actionRequester = entryRequester,
                    onAction = onRetry,
                )

                is DetailsState.Loaded -> content(state.value, entryRequester)
            }
        }
        overlays()
    }
}
