package com.igloo.blindpenguincoder.feature.watchrooms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequester.Companion.Cancel
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.core.ui.IglooCheckRow
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.ui.IglooText

// §9.3
@Composable
internal fun DialogProse(text: String) {
    IglooText(
        text = text,
        style = IglooTheme.typography.bodyMedium,
        color = IglooTheme.colors.cardForeground,
    )
}

@Composable
internal fun PeopleListStatus(people: IglooRailState<RoomMemberUi>) {
    when (people) {
        IglooRailState.Loading -> DialogProse("Loading people…")
        is IglooRailState.Error -> DialogProse("Couldn't load people: ${people.message}")
        is IglooRailState.Loaded -> if (people.items.isEmpty()) {
            DialogProse("No one else has an account on this server yet.")
        }
    }
}

@Composable
internal fun InviteeRows(
    people: List<RoomMemberUi>,
    selected: Set<Long>,
    onToggle: (userId: Long) -> Unit,
    rowFocus: Modifier.(index: Int) -> Modifier,
    rowTag: (userId: Long) -> String,
) {
    people.forEachIndexed { index, person ->
        val invited = person.id in selected
        IglooCheckRow(
            label = person.name,
            checked = invited,
            onToggle = { onToggle(person.id) },
            actionLabel = if (invited) "Don't invite" else "Invite",
            leading = { RoomMemberAvatar(person) },
            modifier = Modifier
                .rowFocus(index)
                .testTag(rowTag(person.id)),
        )
    }
}

@Composable
internal fun InviteeButtons(
    entry: FocusRequester,
    up: FocusRequester?,
    onCancel: () -> Unit,
    cancelTag: String,
    people: IglooRailState<RoomMemberUi>,
    onRetry: () -> Unit,
    actionText: String,
    onAction: (() -> Unit)?,
    actionState: String?,
    actionTag: String,
) {
    val failed = people is IglooRailState.Error
    DialogButtons(
        entry = entry,
        up = up,
        onCancel = onCancel,
        cancelTag = cancelTag,
        actionText = if (failed) "Retry" else actionText,
        actionLabel = if (failed) "Retry loading people" else actionText,
        onAction = if (failed) onRetry else onAction,
        actionState = actionState.takeUnless { failed },
        actionTag = actionTag,
    )
}

// Cancel takes its own width: the action's label is the longer one and must not truncate.
@Composable
internal fun DialogButtons(
    entry: FocusRequester,
    up: FocusRequester?,
    onCancel: () -> Unit,
    cancelTag: String,
    actionText: String,
    onAction: (() -> Unit)?,
    actionTag: String,
    actionLabel: String = actionText,
    actionState: String? = null,
) {
    val actionRequester = remember { FocusRequester() }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
    ) {
        IglooButton(
            text = "Cancel",
            onClick = onCancel,
            variant = IglooButtonVariant.Ghost,
            modifier = Modifier
                .focusRequester(entry)
                .focusProperties {
                    this.up = up ?: Cancel
                    left = Cancel
                    down = Cancel
                    right = actionRequester
                }
                .testTag(cancelTag),
        )
        IglooButton(
            text = actionText,
            semanticLabel = actionLabel,
            onClick = onAction,
            stateDescription = actionState,
            modifier = Modifier
                .weight(1f)
                .focusRequester(actionRequester)
                .focusProperties {
                    this.up = up ?: Cancel
                    left = entry
                    right = Cancel
                    down = Cancel
                }
                .testTag(actionTag),
        )
    }
}
