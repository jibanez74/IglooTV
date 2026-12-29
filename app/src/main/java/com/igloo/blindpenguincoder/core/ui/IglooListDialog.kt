package com.igloo.blindpenguincoder.core.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.paneTitle
import com.igloo.blindpenguincoder.core.design.IglooTheme

/**
 * The [IglooConfirmDialog] recipe (§9.3). Every direction but up/down cancels so focus can't fall
 * through the scrim; entry focus moves to row [entryIndex] once a late list lands. Null [buttons]
 * is a lone Done.
 */
@Composable
internal fun IglooListDialog(
    title: String,
    rowCount: Int,
    entryIndex: Int,
    onDismiss: () -> Unit,
    testTag: String,
    paneTitle: String = title,
    doneTestTag: String = "",
    header: @Composable ColumnScope.() -> Unit = {},
    footer: @Composable ColumnScope.() -> Unit = {},
    buttons: (@Composable ColumnScope.(entry: FocusRequester, up: FocusRequester?) -> Unit)? = null,
    rows: @Composable ColumnScope.(rowFocus: Modifier.(index: Int) -> Modifier) -> Unit,
) {
    // The host gates its own Back handlers while this is composed (§9.3).
    BackHandler(onBack = onDismiss)

    val rowRequesters = remember(rowCount) { List(rowCount) { FocusRequester() } }
    val actionRequester = remember { FocusRequester() }
    // Again when the remote takes over from touch: in touch mode clickable rows can't take focus.
    // Rows going away take nothing: the track menu empties in the frame that closes it.
    val inputMode = LocalInputModeManager.current.inputMode
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(inputMode, rowCount > 0) {
        if (inputMode != InputMode.Keyboard) return@LaunchedEffect
        val row = rowRequesters.getOrNull(entryIndex)
        when {
            row != null -> row.requestFocusSafely()
            !entered -> actionRequester.requestFocusSafely()
        }
        entered = true
    }

    val rowFocus: Modifier.(Int) -> Modifier = { index ->
        focusRequester(rowRequesters[index]).pinnedSideways(
            up = rowRequesters.getOrNull(index - 1),
            down = rowRequesters.getOrNull(index + 1) ?: actionRequester,
        )
    }

    IglooDialogCard(title = title, paneTitle = paneTitle, modifier = Modifier.testTag(testTag)) {
        header()

        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.xs),
        ) {
            rows(rowFocus)
        }

        footer()

        val lastRow = rowRequesters.lastOrNull()
        if (buttons != null) {
            buttons(actionRequester, lastRow)
        } else {
            IglooButton(
                text = "Done",
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(actionRequester)
                    .pinnedSideways(up = lastRow)
                    .testTag(doneTestTag),
            )
        }
    }
}
