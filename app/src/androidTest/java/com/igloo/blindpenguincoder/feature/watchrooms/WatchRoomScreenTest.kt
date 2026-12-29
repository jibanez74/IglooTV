package com.igloo.blindpenguincoder.feature.watchrooms

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestIglooApp
import com.igloo.blindpenguincoder.closedWatchRoomState
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.navigation.IglooDestination
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.feature.movies.PlaybackSelection
import com.igloo.blindpenguincoder.focusAndPress
import com.igloo.blindpenguincoder.inertWatchRoomActions
import com.igloo.blindpenguincoder.isPoliteLiveRegion
import com.igloo.blindpenguincoder.openDestination
import com.igloo.blindpenguincoder.playback.model.RoomPlayhead
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import com.igloo.blindpenguincoder.pressBack
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testPlaybackSettings
import com.igloo.blindpenguincoder.testWatchRoomPage
import com.igloo.blindpenguincoder.testWatchRoomState
import com.igloo.blindpenguincoder.tvTestConfig
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §11.10.1
@RunWith(AndroidJUnit4::class)
class WatchRoomScreenTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var room by mutableStateOf(closedWatchRoomState)
    private val selected = mutableListOf<Long>()
    private var leaves = 0
    private var watches = 0
    private var reopens = 0
    private var closeRequests = 0
    private var closeDismissals = 0
    private var leaveRequests = 0
    private var leaveDismissals = 0
    private var editDismissals = 0
    private val toggled = mutableListOf<Long>()
    private var saves = 0
    private val selectedModes = mutableListOf<PlaybackMode>()
    private var settingsSaves = 0
    private val roomPlayRequests = MutableSharedFlow<VideoPlayRequest>(extraBufferCapacity = 1)

    private fun setContent(opened: WatchRoomUiState = testWatchRoomState()) {
        composeRule.setIglooContent {
            TestIglooApp(
                watchRoom = room,
                watchRoomActions = inertWatchRoomActions.copy(
                    onWatch = { watches += 1 },
                    onReopen = { reopens += 1 },
                    onRequestClose = {
                        closeRequests += 1
                        room = room.copy(confirmingClose = true)
                    },
                    onDismissClose = {
                        closeDismissals += 1
                        room = room.copy(confirmingClose = false)
                    },
                    onRequestLeave = {
                        leaveRequests += 1
                        room = room.copy(confirmingLeave = true)
                    },
                    onDismissLeave = {
                        leaveDismissals += 1
                        room = room.copy(confirmingLeave = false)
                    },
                    onEditInvitees = {
                        room = room.copy(
                            editing = EditInviteesUi(
                                people = IglooRailState.Loaded(
                                    listOf(
                                        RoomMemberUi(id = 2, name = "Maria", avatarUrl = null),
                                        RoomMemberUi(id = 3, name = "Ana", avatarUrl = null),
                                    ),
                                ),
                                selected = setOf(2),
                                initial = setOf(2),
                            ),
                        )
                    },
                    onToggleInvitee = { id ->
                        toggled += id
                        room = room.copy(
                            editing = room.editing?.let {
                                it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id)
                            },
                        )
                    },
                    onSaveInvitees = { saves += 1 },
                    onEditSettings = {
                        room = room.copy(
                            editingSettings = EditRoomSettingsUi(
                                testPlaybackSettings(PlaybackSelection(mode = PlaybackMode.Remux)),
                            ),
                        )
                    },
                    onSelectRoomMode = { selectedModes += it },
                    onSaveSettings = { settingsSaves += 1 },
                    onDismissSettings = { room = room.copy(editingSettings = null) },
                    onDismissEdit = {
                        editDismissals += 1
                        room = room.copy(editing = null)
                    },
                ),
                onRoomSelected = { id ->
                    selected += id
                    room = opened
                },
                onLeaveRoom = {
                    leaves += 1
                    room = closedWatchRoomState
                },
                roomPlayRequests = roomPlayRequests,
            )
        }
        composeRule.openDestination(IglooDestination.WatchRooms)
    }

    private fun openRoom(opened: WatchRoomUiState = testWatchRoomState()) {
        setContent(opened)
        composeRule.focusAndPress("watch_room_card_1")
    }

    @Test
    fun aCardPressOpensItsRoomWithWatchFocused() {
        openRoom()

        assertEquals(listOf(1L), selected)
        composeRule.onNodeWithTag("watch_room_layer").assertExists()
        composeRule.onNodeWithTag("watch_room_watch").assertIsFocused()
        composeRule.onNodeWithText("Paused at 0:00").assertExists()
    }

    @Test
    fun theOwnerHasSettingsEditInviteesAndClose() {
        openRoom()

        composeRule.onNodeWithTag("watch_room_edit").assertHasClickAction()
        composeRule.onNodeWithText("Invitees", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("watch_room_close").assertHasClickAction()
        composeRule.onNodeWithTag("watch_room_leave").assertDoesNotExist()
        composeRule.onNodeWithTag("watch_room_watch").performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("watch_room_settings").assertIsFocused()
        composeRule.onNodeWithTag("watch_room_settings").performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("watch_room_edit").assertIsFocused()
        composeRule.onNodeWithTag("watch_room_edit").performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("watch_room_close").assertIsFocused()
    }

    @Test
    fun aGuestHasWatchAndLeave() {
        openRoom(testWatchRoomState(page = testWatchRoomPage(isOwner = false)))

        composeRule.onNodeWithTag("watch_room_settings").assertDoesNotExist()
        composeRule.onNodeWithTag("watch_room_edit").assertDoesNotExist()
        composeRule.onNodeWithTag("watch_room_close").assertDoesNotExist()
        composeRule.onNodeWithTag("watch_room_watch").performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("watch_room_leave").assertIsFocused().assertHasClickAction()
    }

    @Test
    fun leaveAsksFirstAndBackOnlyDismissesTheQuestion() {
        openRoom(testWatchRoomState(page = testWatchRoomPage(isOwner = false)))

        composeRule.focusAndPress("watch_room_leave")
        assertEquals(1, leaveRequests)
        composeRule.onNodeWithText("Leave this watch room?").assertExists()
        composeRule.onNodeWithText(
            "You'll leave the room for Movie 1 and it drops off your list. Only Maria can invite you back.",
        ).assertExists()
        composeRule.pressBack()

        assertEquals(1, leaveDismissals)
        assertEquals("Back answers the question, not the room", 0, leaves)
        composeRule.onNodeWithTag("watch_room_leave").assertIsFocused()
    }

    @Test
    fun editInviteesChecksTheRoomsInviteesAndSavesOnlyAChange() {
        openRoom()

        composeRule.focusAndPress("watch_room_edit")
        composeRule.onNodeWithTag("edit_invitees_dialog").assertExists()
        composeRule.onNodeWithTag("edit_invitees_person_2").assertIsOn()
        composeRule.onNodeWithTag("edit_invitees_person_3").assertIsOff()
        composeRule.onNodeWithTag("edit_invitees_save")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))

        composeRule.focusAndPress("edit_invitees_person_3")
        assertEquals(listOf(3L), toggled)
        composeRule.onNodeWithTag("edit_invitees_person_3").assertIsOn()
        composeRule.focusAndPress("edit_invitees_save")
        assertEquals(1, saves)

        composeRule.pressBack()
        assertEquals(1, editDismissals)
        assertEquals(0, leaves)
        composeRule.onNodeWithTag("edit_invitees_dialog").assertDoesNotExist()
        composeRule.onNodeWithTag("watch_room_edit").assertIsFocused()
    }

    /** On the page as the dialog closes, it would take TalkBack's cursor from the page. */
    @Test
    fun aNoticeWaitsForTheDialogToCloseAndForTheCursorAfterIt() {
        openRoom()
        composeRule.focusAndPress("watch_room_settings")

        val dialog = room.editingSettings
        composeRule.mainClock.autoAdvance = false
        room = room.copy(editingSettings = null, sync = room.sync.withNotice("Quality changed"))
        composeRule.mainClock.advanceTimeBy(500)
        // Opened again before the notice was heard.
        room = room.copy(editingSettings = dialog)
        composeRule.mainClock.advanceTimeBy(500)
        room = room.copy(editingSettings = null)
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.onNodeWithContentDescription("Quality changed").assertDoesNotExist()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithContentDescription("Quality changed").assertExists()

        room = room.copy(sync = room.sync.withNotice("Maria joined the room"))
        composeRule.mainClock.advanceTimeBy(100)
        composeRule.onNodeWithContentDescription("Maria joined the room").assertExists()
    }

    @Test
    fun onlySaveSendsTheSettingsAndBackReturnsToTheirButton() {
        openRoom()

        composeRule.focusAndPress("watch_room_settings")
        composeRule.onNodeWithTag("playback_mode_remux").assertIsFocused().assertIsSelected()
        composeRule.focusAndPress("playback_mode_1080p_8mbps")
        assertEquals(listOf(PlaybackMode.P1080Mbps8), selectedModes)
        assertEquals("a choice is not a save", 0, settingsSaves)

        composeRule.onNodeWithTag("subtitle_402").requestFocus().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithTag("room_settings_cancel").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("room_settings_save").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(1, settingsSaves)

        composeRule.pressBack()
        composeRule.onNodeWithTag("playback_settings_dialog").assertDoesNotExist()
        composeRule.onNodeWithTag("watch_room_settings").assertIsFocused()
        assertEquals("Back answers the dialog, not the room", 0, leaves)
    }

    @Test
    fun watchWaitsForTheRoomsState() {
        openRoom(testWatchRoomState(playhead = null))

        val watch = composeRule.onNodeWithTag("watch_room_watch")
        watch.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        watch.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Connecting to the room"))
        composeRule.onNodeWithText("Connecting…").assertExists()
    }

    @Test
    fun thePeopleAreOneStopBelowTheActions() {
        openRoom(testWatchRoomState(connected = listOf(1)))

        composeRule.onNodeWithTag("watch_room_watch").performKeyInput { pressKey(Key.DirectionDown) }

        composeRule.onNodeWithTag("watch_room_people")
            .assertIsFocused()
            .assertContentDescriptionEquals(
                "People in this room: Jose (you), host, watching. Maria, away",
            )
    }

    @Test
    fun backLeavesTheRoomAndLandsOnTheCardThatOpenedIt() {
        openRoom()

        composeRule.pressBack()

        assertEquals(1, leaves)
        composeRule.onNodeWithTag("watch_room_layer").assertDoesNotExist()
        composeRule.onNodeWithTag("watch_room_card_1").assertIsFocused()
    }

    @Test
    fun watchOpensThePlayerAndItsBackReturnsToWatch() {
        openRoom(testWatchRoomState(playhead = RoomPlayhead(paused = false, positionSec = 600.0, atMs = 0)))

        composeRule.focusAndPress("watch_room_watch")
        assertEquals(1, watches)
        roomPlayRequests.tryEmit(testWatchRoomPage().playRequest.copy(resumeAtSec = 600.0))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("movie_player").assertExists()
        composeRule.onNodeWithTag("movie_room_presence").assertExists()
        // Still loading, so Back closes rather than hiding the chrome.
        composeRule.pressBack()
        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        composeRule.onNodeWithTag("watch_room_watch").assertIsFocused()
        assertEquals("the room stays open under its player", 0, leaves)
    }

    @Test
    fun aRoomThatGoesAwayTakesItsPlayerAndLandsOnThePane() {
        openRoom(testWatchRoomState(playhead = RoomPlayhead(paused = false, positionSec = 600.0, atMs = 0)))
        composeRule.focusAndPress("watch_room_watch")
        roomPlayRequests.tryEmit(testWatchRoomPage().playRequest)
        composeRule.waitForIdle()

        room = closedWatchRoomState
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        composeRule.onNodeWithTag("watch_room_layer").assertDoesNotExist()
        composeRule.onNodeWithTag("watch_room_card_1").assertIsFocused()
    }

    private fun stopForChangedFile() {
        openRoom(testWatchRoomState(playhead = RoomPlayhead(paused = false, positionSec = 600.0, atMs = 0)))
        composeRule.focusAndPress("watch_room_watch")
        roomPlayRequests.tryEmit(testWatchRoomPage().playRequest)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("movie_player").assertExists()

        room = room.copy(fileChanged = true, notice = ROOM_FILE_CHANGED_NOTICE)
    }

    @Test
    fun aReplacedFileClosesThePlayerOntoTheRoomWhichSaysWhyAndCanBeReopened() {
        stopForChangedFile()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("movie_player").assertDoesNotExist()
        composeRule.onNodeWithText(ROOM_FILE_CHANGED_NOTICE).assertIsDisplayed()
        composeRule.onNodeWithText("Stopped").assertExists()
        composeRule.onNodeWithTag("watch_room_watch")
            .assertIsFocused()
            .assertContentDescriptionEquals("Open the room again")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(1, reopens)
        assertEquals("Watch once, before the change", 1, watches)
        assertEquals(0, leaves)
    }

    /** As after a dialog: there as the player closes, it would take TalkBack's cursor or go unread. */
    @Test
    fun underAScreenReaderTheReplacedFilesNoticeWaitsForTheCursorToFindThePage() {
        room = testWatchRoomState()
        var playerOpen by mutableStateOf(true)
        composeRule.setIglooContent {
            WatchRoomScreen(
                state = room,
                actions = inertWatchRoomActions,
                watchReturnRequester = remember { FocusRequester() },
                playerOpen = playerOpen,
                spokenAccessibilityEnabled = true,
            )
        }
        composeRule.waitForIdle()

        composeRule.mainClock.autoAdvance = false
        room = room.copy(fileChanged = true, notice = ROOM_FILE_CHANGED_NOTICE)
        composeRule.mainClock.advanceTimeBy(2_000)
        composeRule.onNodeWithTag("watch_room_notice").assertDoesNotExist()

        playerOpen = false
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.onNodeWithTag("watch_room_notice").assertDoesNotExist()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag("watch_room_notice").assert(isPoliteLiveRegion())
    }

    @Test
    fun closeAsksFirstAndBackOnlyDismissesTheQuestion() {
        openRoom()

        composeRule.focusAndPress("watch_room_close")
        assertEquals(1, closeRequests)
        composeRule.onNodeWithText("Close this watch room?").assertExists()
        composeRule.pressBack()

        assertEquals(1, closeDismissals)
        assertEquals(0, leaves)
        composeRule.onNodeWithTag("watch_room_close").assertIsFocused()
    }
}
