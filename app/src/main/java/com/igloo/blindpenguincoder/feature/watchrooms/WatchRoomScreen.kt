package com.igloo.blindpenguincoder.feature.watchrooms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequester.Companion.Cancel
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleStartEffect
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_SECONDARY
import com.igloo.blindpenguincoder.core.design.overMedia
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.ui.ANNOUNCED_FOCUS_WAIT_MS
import com.igloo.blindpenguincoder.core.ui.ANNOUNCED_LINE_WAIT_MS
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.core.ui.IglooConfirmDialog
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooNotice
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.OnClosed
import com.igloo.blindpenguincoder.core.ui.PoliteAnnouncement
import com.igloo.blindpenguincoder.core.ui.SectionHeading
import com.igloo.blindpenguincoder.core.ui.formatSpokenTime
import com.igloo.blindpenguincoder.core.ui.formatTimecode
import com.igloo.blindpenguincoder.core.ui.hiddenFromAccessibilityIf
import com.igloo.blindpenguincoder.core.ui.rememberSpokenAccessibilityEnabled
import com.igloo.blindpenguincoder.core.ui.requestFocusSafely
import com.igloo.blindpenguincoder.core.ui.withRequester
import com.igloo.blindpenguincoder.feature.shared.DetailsHero
import com.igloo.blindpenguincoder.feature.shared.DetailsHeroSkeleton
import com.igloo.blindpenguincoder.feature.shared.DetailsScreenFrame
import com.igloo.blindpenguincoder.feature.shared.DetailsScrollColumn
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.HERO_ACTION_STUB_WIDTH
import com.igloo.blindpenguincoder.feature.shared.HeroArtworkRow
import com.igloo.blindpenguincoder.feature.shared.HeroReadingStop
import com.igloo.blindpenguincoder.feature.shared.HeroTitle
import com.igloo.blindpenguincoder.feature.shared.MissingBackdrop
import com.igloo.blindpenguincoder.feature.shared.detailsSections
import com.igloo.blindpenguincoder.feature.shared.heroHeaderModifier
import com.igloo.blindpenguincoder.feature.shared.readingStopTarget
import com.igloo.blindpenguincoder.playback.model.RoomPlayhead
import kotlinx.coroutines.delay

// §11.10.1. The host gates its own Back while [WatchRoomUiState.dialogOpen] (§9.3).
@Composable
fun WatchRoomScreen(
    state: WatchRoomUiState,
    actions: WatchRoomActions,
    watchReturnRequester: FocusRequester,
    modifier: Modifier = Modifier,
    playerOpen: Boolean = false,
    spokenAccessibilityEnabled: Boolean = rememberSpokenAccessibilityEnabled(),
) {
    val closeRequester = remember { FocusRequester() }
    val leaveRequester = remember { FocusRequester() }
    val editRequester = remember { FocusRequester() }
    val settingsRequester = remember { FocusRequester() }
    val page = (state.details as? DetailsState.Loaded)?.value
    // An effect, not the dismiss callback, because the view model ends some dialogs itself (§9.3).
    OnClosed(state.confirmingClose) { closeRequester.requestFocusSafely() }
    OnClosed(state.confirmingLeave) { leaveRequester.requestFocusSafely() }
    OnClosed(state.editing != null) { editRequester.requestFocusSafely() }
    OnClosed(state.editingSettings != null) { settingsRequester.requestFocusSafely() }

    LifecycleStartEffect(actions) {
        actions.onForeground()
        onStopOrDispose { actions.onBackground() }
    }
    DetailsScreenFrame(
        state = state.details,
        paneTitle = page?.title?.let { "$it watch room" } ?: "Watch room",
        tag = "watch_room",
        // §9.3
        covered = state.dialogOpen,
        retrySemanticLabel = "Retry loading watch room",
        onRetry = actions.onRetry,
        spokenAccessibilityEnabled = spokenAccessibilityEnabled,
        modifier = modifier,
        skeleton = { entryRequester ->
            DetailsHeroSkeleton(
                artworkAspect = IglooTheme.layout.posterAspect,
                artworkShape = RoundedCornerShape(IglooTheme.radius.lg),
                anchorWidth = HERO_ACTION_STUB_WIDTH.scaled(),
                loadingLabel = "Loading watch room",
                anchorRequester = entryRequester,
                trailingStubWidths = emptyList(),
            )
        },
        overlays = {
            PoliteAnnouncement(noticeAfterDialog(state.sync.notice, state.dialogOpen)?.text)

            if (state.confirmingClose && page != null) {
                IglooConfirmDialog(
                    title = "Close this watch room?",
                    body = "This closes the room for ${page.title} and sends everyone out of it. " +
                        "It can't be undone.",
                    confirmText = "Close room",
                    dismissText = "Cancel",
                    onConfirm = actions.onConfirmClose,
                    onDismiss = actions.onDismissClose,
                    confirmVariant = IglooButtonVariant.Destructive,
                    pending = state.closing,
                    pendingText = "Closing room…",
                )
            }
            if (state.confirmingLeave && page != null) {
                IglooConfirmDialog(
                    title = "Leave this watch room?",
                    body = "You'll leave the room for ${page.title} and it drops off your list. " +
                        "Only ${page.members.firstOrNull { it.id == page.ownerId }?.name ?: "the host"} " +
                        "can invite you back.",
                    confirmText = "Leave room",
                    dismissText = "Cancel",
                    onConfirm = actions.onConfirmLeave,
                    onDismiss = actions.onDismissLeave,
                    confirmVariant = IglooButtonVariant.Destructive,
                    pending = state.leaving,
                    pendingText = "Leaving room…",
                )
            }
            val editing = state.editing
            if (editing != null && page != null) {
                EditInviteesDialog(title = page.title, editing = editing, actions = actions)
            }
            val editingSettings = state.editingSettings
            if (editingSettings != null) {
                RoomSettingsDialog(editing = editingSettings, actions = actions)
            }
        },
    ) { loaded, entryRequester ->
        RoomContent(
            page = loaded,
            state = state,
            actions = actions,
            entryRequester = entryRequester,
            closeRequester = closeRequester,
            leaveRequester = leaveRequester,
            editRequester = editRequester,
            settingsRequester = settingsRequester,
            watchReturnRequester = watchReturnRequester,
            playerOpen = playerOpen,
            spokenAccessibilityEnabled = spokenAccessibilityEnabled,
        )
    }
}

/**
 * §12. TalkBack puts its cursor on an unseen notice that is there as a dialog closes, so Select then
 * presses nothing, and does not read a visible one. A notice from the dialog's time waits until the
 * cursor has found the page again. So does one from the player's.
 */
@Composable
private fun <T : Any> noticeAfterDialog(notice: T?, dialogOpen: Boolean): T? {
    var settled by remember { mutableStateOf(true) }
    var heard by remember { mutableStateOf<T?>(null) }
    LaunchedEffect(dialogOpen) {
        if (dialogOpen) {
            // One still waiting from the dialog before this one has not been heard.
            if (settled) heard = notice
            settled = false
        } else if (!settled) {
            delay(ANNOUNCED_FOCUS_WAIT_MS + ANNOUNCED_LINE_WAIT_MS)
            settled = true
        }
    }
    return notice.takeIf { settled && !dialogOpen && it != heard }
}

@Composable
private fun RoomContent(
    page: WatchRoomPageUi,
    state: WatchRoomUiState,
    actions: WatchRoomActions,
    entryRequester: FocusRequester,
    closeRequester: FocusRequester,
    leaveRequester: FocusRequester,
    editRequester: FocusRequester,
    settingsRequester: FocusRequester,
    watchReturnRequester: FocusRequester,
    playerOpen: Boolean,
    spokenAccessibilityEnabled: Boolean,
) {
    val stops = spokenAccessibilityEnabled
    val infoStop = remember { FocusRequester() }
    val watchAction = remember { FocusRequester() }
    val peopleRequester = remember { FocusRequester() }
    // §11.4.1: under a screen reader the summary stop is the entry anchor.
    val infoRequester = if (stops) entryRequester else infoStop
    val watchRequester = if (stops) watchAction else entryRequester
    var lastAction by remember { mutableStateOf(watchRequester) }
    val playhead = state.sync.playhead
    val position = rememberRoomPosition(playhead, actions.clock)
    val status = if (state.fileChanged) {
        RoomStatus("Stopped", "Stopped", false)
    } else {
        roomStatus(state.sync.connection, playhead, position)
    }

    DetailsScrollColumn(
        scrollState = rememberScrollState(),
        hero = {
            DetailsHero(
                imageUrl = page.backdropUrl,
                backdropTag = "watch_room_backdrop",
                missingBackdrop = MissingBackdrop.Poster(page.posterUrl),
            ) { overMedia ->
                HeroArtworkRow(
                    imageUrl = page.posterUrl,
                    aspect = IglooTheme.layout.posterAspect,
                    radius = IglooTheme.radius.lg,
                    fallbackIcon = IglooIcons.Movies,
                    modifier = Modifier.heroHeaderModifier(this),
                ) {
                    HeroReadingStop(
                        enabled = stops,
                        tag = "watch_room_info",
                        overMedia = overMedia,
                        requester = infoRequester,
                        downRequester = watchRequester,
                        // Not ticking: a description that changed every second would be read again
                        // and again.
                        description = listOf(page.title, page.hostLine, page.settingsLine, status.spoken)
                            .joinToString(". "),
                    ) {
                        HeroTitle(page.title, overMedia)
                        HeroLine(page.hostLine, overMedia)
                        HeroLine(page.settingsLine, overMedia, maxLines = 2)
                        RoomStatusLine(status, overMedia)
                    }
                    RoomActionRow(
                        page = page,
                        canWatch = playhead != null,
                        fileChanged = state.fileChanged,
                        actions = actions,
                        overMedia = overMedia,
                        watchRequester = watchRequester,
                        closeRequester = closeRequester,
                        leaveRequester = leaveRequester,
                        editRequester = editRequester,
                        settingsRequester = settingsRequester,
                        watchReturnRequester = watchReturnRequester,
                        upRequester = if (stops) infoRequester else Cancel,
                        downRequester = peopleRequester,
                        onActionFocused = { lastAction = it },
                    )
                    val notice = if (stops) {
                        noticeAfterDialog(state.notice, state.dialogOpen || playerOpen)
                    } else {
                        state.notice
                    }
                    if (notice != null) {
                        IglooNotice(text = notice, modifier = Modifier.testTag("watch_room_notice"))
                    }
                }
            }
        },
    ) {
        PeopleSection(
            page = page,
            connectedUserIds = state.sync.connectedUserIds,
            selfId = state.sync.selfId,
            requester = peopleRequester,
            upRequester = lastAction,
            modifier = Modifier
                .detailsSections()
                .padding(horizontal = IglooTheme.layout.safeAreaHorizontal),
        )
    }
}

// Watch is inert until the room's state is known: the player has to know where to open.
@Composable
private fun RoomActionRow(
    page: WatchRoomPageUi,
    canWatch: Boolean,
    fileChanged: Boolean,
    actions: WatchRoomActions,
    overMedia: Boolean,
    watchRequester: FocusRequester,
    closeRequester: FocusRequester,
    leaveRequester: FocusRequester,
    editRequester: FocusRequester,
    settingsRequester: FocusRequester,
    watchReturnRequester: FocusRequester,
    upRequester: FocusRequester,
    downRequester: FocusRequester,
    onActionFocused: (FocusRequester) -> Unit,
) {
    val buttons = buildList {
        add(watchRequester)
        if (page.isOwner) {
            add(settingsRequester)
            add(editRequester)
            add(closeRequester)
        } else {
            add(leaveRequester)
        }
    }
    fun Modifier.inRow(requester: FocusRequester): Modifier {
        val index = buttons.indexOf(requester)
        return focusRequester(requester)
            .focusProperties {
                left = buttons.getOrNull(index - 1) ?: Cancel
                right = buttons.getOrNull(index + 1) ?: Cancel
                up = upRequester
                down = downRequester
            }
            .onFocusChanged { if (it.isFocused) onActionFocused(requester) }
    }
    Row(
        modifier = Modifier.padding(top = IglooTheme.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
    ) {
        // One button for both, so it keeps the focus as it changes.
        IglooButton(
            text = if (fileChanged) "Reopen" else "Watch",
            onClick = if (fileChanged) actions.onReopen else actions.onWatch.takeIf { canWatch },
            icon = IglooIcons.Play,
            semanticLabel = if (fileChanged) "Open the room again" else "Watch ${page.title}",
            stateDescription = if (canWatch || fileChanged) null else "Connecting to the room",
            actionLabel = if (fileChanged) "Open again" else "Watch",
            modifier = Modifier
                .testTag("watch_room_watch")
                .withRequester(watchReturnRequester)
                .inRow(watchRequester),
        )
        if (page.isOwner) {
            IglooButton(
                // The full names of these two do not fit beside the others at the Large scale.
                text = "Settings",
                semanticLabel = "Playback settings",
                actionLabel = "Change the playback settings",
                onClick = actions.onEditSettings,
                variant = IglooButtonVariant.Ghost,
                overMedia = overMedia,
                modifier = Modifier
                    .testTag("watch_room_settings")
                    .inRow(settingsRequester),
            )
            IglooButton(
                text = "Invitees",
                semanticLabel = "Edit invitees",
                onClick = actions.onEditInvitees,
                variant = IglooButtonVariant.Ghost,
                overMedia = overMedia,
                modifier = Modifier
                    .testTag("watch_room_edit")
                    .inRow(editRequester),
            )
            IglooButton(
                text = "Close room",
                onClick = actions.onRequestClose,
                variant = IglooButtonVariant.Destructive,
                modifier = Modifier
                    .testTag("watch_room_close")
                    .inRow(closeRequester),
            )
        } else {
            IglooButton(
                text = "Leave room",
                onClick = actions.onRequestLeave,
                variant = IglooButtonVariant.OutlineDestructive,
                overMedia = overMedia,
                modifier = Modifier
                    .testTag("watch_room_leave")
                    .inRow(leaveRequester),
            )
        }
    }
}

// One focus stop so a d-pad can bring it into view, with nothing to press.
@Composable
private fun PeopleSection(
    page: WatchRoomPageUi,
    connectedUserIds: List<Long>,
    selfId: Long,
    requester: FocusRequester,
    upRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    var focused by remember { mutableStateOf(false) }
    val people = page.members.map { member ->
        RoomPersonUi(
            member = member,
            name = if (member.id == selfId) "${member.name} (you)" else member.name,
            host = member.id == page.ownerId,
            watching = member.id in connectedUserIds,
        )
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm)) {
        SectionHeading(PEOPLE_HEADING, Modifier.hiddenFromAccessibilityIf(rememberSpokenAccessibilityEnabled()))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .readingStopTarget(
                    tag = "watch_room_people",
                    focused = focused,
                    requester = requester,
                    upRequester = upRequester,
                    downRequester = null,
                    onFocusChanged = { focused = it },
                    description = "$PEOPLE_HEADING: " + people.joinToString(". ") { it.spoken },
                )
                .padding(IglooTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
        ) {
            people.forEach { person ->
                Row(
                    modifier = Modifier.testTag("watch_room_member_${person.member.id}"),
                    horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoomMemberAvatar(person.member)
                    IglooText(
                        text = person.name,
                        style = IglooTheme.typography.bodyMedium,
                        color = colors.foreground,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    if (person.host) {
                        IglooText(
                            text = "Host",
                            style = IglooTheme.typography.label,
                            color = colors.mutedForeground,
                            maxLines = 1,
                        )
                    }
                    RoomDot(if (person.watching) colors.primary else colors.muted)
                    IglooText(
                        text = if (person.watching) "Watching" else "Away",
                        style = IglooTheme.typography.label,
                        color = colors.mutedForeground,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private data class RoomPersonUi(
    val member: RoomMemberUi,
    val name: String,
    val host: Boolean,
    val watching: Boolean,
) {
    val spoken: String
        get() = listOfNotNull(name, "host".takeIf { host }, if (watching) "watching" else "away")
            .joinToString(", ")
}

private data class RoomStatus(val text: String, val spoken: String, val playing: Boolean)

private fun roomStatus(connection: RoomConnection, playhead: RoomPlayhead?, positionSec: Double?): RoomStatus =
    when {
        connection == RoomConnection.Reconnecting -> RoomStatus(RECONNECTING_LABEL, "Reconnecting", false)
        playhead == null || positionSec == null -> RoomStatus("Connecting…", "Connecting", false)
        playhead.paused -> RoomStatus(
            "Paused at ${formatTimecode(positionSec)}",
            "Paused at ${formatSpokenTime(positionSec)}",
            false,
        )
        else -> RoomStatus("Playing · ${formatTimecode(positionSec)}", "Playing", true)
    }

@Composable
private fun rememberRoomPosition(playhead: RoomPlayhead?, clock: () -> Long): Double? {
    var now by remember { mutableLongStateOf(clock()) }
    LaunchedEffect(playhead) {
        now = clock()
        while (playhead != null && !playhead.paused) {
            delay(STATUS_TICK_MS)
            now = clock()
        }
    }
    return playhead?.positionAt(now)
}

@Composable
private fun RoomStatusLine(status: RoomStatus, overMedia: Boolean) {
    Row(
        modifier = Modifier.testTag("watch_room_status"),
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (status.playing) RoomDot(IglooTheme.colors.primary)
        HeroLine(status.text, overMedia)
    }
}

@Composable
private fun HeroLine(text: String, overMedia: Boolean, maxLines: Int = 1) {
    IglooText(
        text = text,
        style = IglooTheme.typography.bodyMedium.overMedia(overMedia),
        color = if (overMedia) OVER_MEDIA_SECONDARY else IglooTheme.colors.mutedForeground,
        maxLines = maxLines,
    )
}

private const val PEOPLE_HEADING = "People in this room"
private const val STATUS_TICK_MS = 1_000L
