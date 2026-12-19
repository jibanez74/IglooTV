package com.igloo.blindpenguincoder.feature.home

import android.app.Activity
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestNavigationShell
import com.igloo.blindpenguincoder.assertNavigationNodes
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.UiScale
import com.igloo.blindpenguincoder.core.navigation.IglooDestination
import com.igloo.blindpenguincoder.core.ui.ANNOUNCED_FOCUS_WAIT_MS
import com.igloo.blindpenguincoder.findActivity
import com.igloo.blindpenguincoder.openDestination
import com.igloo.blindpenguincoder.pressBack
import com.igloo.blindpenguincoder.testHomeShows
import com.igloo.blindpenguincoder.testAuthUser
import com.igloo.blindpenguincoder.testHero
import com.igloo.blindpenguincoder.testHomeMovies
import com.igloo.blindpenguincoder.testHomeState
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

// AnimationScaleRule makes `iglooTween` snap, so the two rail widths are frame-stable.
@RunWith(AndroidJUnit4::class)
class NavigationRailBehaviorTest {

    // Explicit order: lower is outermost, so animations are off before the compose rule sets up.
    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    // Captured inside the theme so a density-corrected emulator still yields the widths the
    // shell actually laid out with, rather than hardcoded Standard values.
    private var collapsedWidth: Dp = Dp.Unspecified
    private var expandedWidth: Dp = Dp.Unspecified
    private var hostActivity: Activity? = null

    // Under a screen reader [settleEntryFocus] advances past the announced first-focus wait.
    private fun setShellContent(
        initialSignOut: SignOutUiState = SignOutUiState(),
        spokenAccessibilityEnabled: Boolean = false,
        settleEntryFocus: Boolean = true,
        uiScale: UiScale = UiScale.Standard,
    ) {
        composeRule.setContent {
            val context = LocalContext.current
            SideEffect { hostActivity = context.findActivity() }
            IglooTheme(uiScale = uiScale) {
                collapsedWidth = IglooTheme.layout.navRailCollapsedWidth
                expandedWidth = IglooTheme.layout.navRailExpandedWidth
                TestNavigationShell(
                    initialSignOut = initialSignOut,
                    // Poster-less and backdrop-less, so the placeholders render with no network.
                    home = testHomeState(
                        hero = HomeHeroState.Loaded(listOf(testHero)),
                        latestMovies = testHomeMovies,
                        latestShows = testHomeShows,
                    ),
                    spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                )
            }
        }
        composeRule.waitForIdle()
        if (spokenAccessibilityEnabled && settleEntryFocus) {
            composeRule.mainClock.advanceTimeBy(ANNOUNCE_WAIT_MS)
            composeRule.waitForIdle()
        }
    }

    // §11.3.1
    private fun contentStartCard() = composeRule.onNodeWithTag("home_hero")

    // The placeholder is one cleared node, so it is addressed by its description, not its text.
    private fun placeholderStartCard() = composeRule.onNodeWithContentDescription(
        "Settings. ${IglooDestination.Settings.supportingText}",
    )

    private fun openSettings() {
        composeRule.openDestination(IglooDestination.Settings)
    }

    private fun rail() = composeRule.onNodeWithTag("navigation_rail")

    private fun walkRail(from: IglooDestination, to: IglooDestination, past: Int = 0) {
        val rows = IglooDestination.entries.indexOf(to) - IglooDestination.entries.indexOf(from)
        val key = if (rows > 0) Key.DirectionDown else Key.DirectionUp
        repeat(abs(rows) + past) { rail().performKeyInput { pressKey(key) } }
    }

    private fun railRow(label: String) = composeRule.onNodeWithContentDescription(label)

    private val accountRows = listOf("Signed in as ${testAuthUser.name}", "Switch profile", "Sign out")
    private val hidden = SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility)
    private val heard = SemanticsMatcher.keyNotDefined(SemanticsProperties.HideFromAccessibility)

    private fun press(key: Key) = rail().performKeyInput { pressKey(key) }

    private fun assertSelection(destination: IglooDestination) {
        composeRule.onAllNodes(isSelected() and hasAnyAncestor(hasTestTag("navigation_rail")))
            .assertCountEquals(1)
        railRow(destination.label).assert(isSelected())
    }

    @Test
    fun compactRailBoundaries() = checkBoundaries(UiScale.Compact)

    @Test
    fun standardRailBoundaries() = checkBoundaries(UiScale.Standard)

    @Test
    fun largeRailBoundaries() = checkBoundaries(UiScale.Large)

    private fun checkBoundaries(scale: UiScale) {
        setShellContent(uiScale = scale)
        contentStartCard().performKeyInput { pressKey(Key.DirectionLeft) }
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        val rows = IglooDestination.entries.map { it.label } + listOf("Switch profile", "Sign out")
        rows.forEach { label ->
            press(Key.DirectionLeft)
            railRow(label).assertIsFocused().assertIsDisplayed()
            assertSelection(IglooDestination.Home)
            press(Key.DirectionDown)
        }
        railRow("Sign out").assertIsFocused()
        press(Key.DirectionUp)
        railRow("Switch profile").assertIsFocused()
        press(Key.DirectionRight)
        contentStartCard().assertIsFocused()
        railRow("Home").assertIsDisplayed()
    }

    @Test
    fun activateEveryDestinationWithTheRemote() {
        setShellContent()
        var current = IglooDestination.Home
        for (destination in IglooDestination.entries) {
            composeRule.pressBack()
            railRow(current.label).assertIsFocused()
            walkRail(current, destination)
            railRow(destination.label).assertIsFocused()
            assertSelection(current)
            press(Key.DirectionCenter)
            assertSelection(destination)
            railRow(destination.label).assertIsDisplayed()
            composeRule.onNode(isFocused()).assert(hasAnyAncestor(hasTestTag("content_pane")))
            composeRule.assertNavigationNodes(destination.label to true)
            current = destination
        }
    }

    @Test
    fun movingOffTheActivatedRowAndBackCancelsTheAnnouncementHandoff() {
        startMoviesHandoff()
        press(Key.DirectionDown)
        press(Key.DirectionUp)
        composeRule.mainClock.advanceTimeBy(ANNOUNCE_WAIT_MS)
        railRow("Movies").assertIsFocused()
        assertSelection(IglooDestination.Movies)
    }

    @Test
    fun rapidSwitchWaitsForTheLastDestination() {
        startMoviesHandoff()
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        composeRule.mainClock.advanceTimeBy(ANNOUNCED_FOCUS_WAIT_MS / 2)
        railRow("TV Shows").assertIsFocused()
        composeRule.mainClock.advanceTimeBy(ANNOUNCE_WAIT_MS)
        composeRule.onNodeWithTag("show_card_1").assertIsFocused()
        assertSelection(IglooDestination.TvShows)
    }

    private fun startMoviesHandoff() {
        setShellContent(spokenAccessibilityEnabled = true)
        contentStartCard().performKeyInput { pressKey(Key.DirectionLeft) }
        walkRail(IglooDestination.Home, IglooDestination.Movies)
        press(Key.DirectionCenter)
        composeRule.mainClock.advanceTimeBy(ANNOUNCED_FOCUS_WAIT_MS / 2)
        railRow("Movies").assertIsFocused()
    }

    @Test
    fun talkBackRightFromAnAccountRowExposesOnlyThePaneEntryThenRestoresTheHero() {
        setShellContent(spokenAccessibilityEnabled = true)
        contentStartCard().performKeyInput { pressKey(Key.DirectionLeft) }
        walkRail(IglooDestination.Home, IglooDestination.Settings, past = 2)
        railRow("Sign out").assertIsFocused()
        contentStartCard().assertDoesNotExist()

        railRow("Home content").performSemanticsAction(SemanticsActions.RequestFocus)
        contentStartCard().assertExists().assertIsNotFocused()
        composeRule.mainClock.advanceTimeBy(ANNOUNCE_WAIT_MS)
        contentStartCard().assertIsFocused()
        railRow("Home content").assertDoesNotExist()
    }

    @Test
    fun cancellingSignOutPreservesBackEntry() {
        setShellContent()
        composeRule.pressBack()
        cancelFromRail()
        composeRule.pressBack()
        val host = checkNotNull(hostActivity)
        assertTrue(host.isFinishing || host.isDestroyed)
    }

    @Test
    fun cancellingSignOutPreservesLeftEntry() {
        setShellContent()
        contentStartCard().performKeyInput { pressKey(Key.DirectionLeft) }
        cancelFromRail()
        composeRule.pressBack()
        contentStartCard().assertIsFocused()
    }

    private fun cancelFromRail() {
        walkRail(IglooDestination.Home, IglooDestination.Settings, past = 2)
        railRow("Sign out").assertIsFocused()
        press(Key.DirectionCenter)
        railRow("Cancel").assertIsFocused()
        composeRule.assertNavigationNodes("Cancel" to false, "Confirm sign out" to false)
        composeRule.pressBack()
        railRow("Sign out").assertIsFocused()
    }

    @Test
    fun railRestsCollapsedAndExpandsWhileDpadFocusIsInside() {
        setShellContent()

        contentStartCard().assertIsFocused()
        rail().assertWidthIsEqualTo(collapsedWidth)

        contentStartCard().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()
        rail().assertWidthIsEqualTo(expandedWidth)

        composeRule.onNodeWithContentDescription("Home")
            .performKeyInput { pressKey(Key.DirectionRight) }
        contentStartCard().assertIsFocused()
        rail().assertWidthIsEqualTo(collapsedWidth)
    }

    @Test
    fun backFromContentOpensRailOnCurrentDestination() {
        setShellContent()

        openSettings()
        placeholderStartCard().assertIsFocused()

        composeRule.pressBack()

        composeRule.onNodeWithContentDescription("Settings").assertIsFocused()
        rail().assertWidthIsEqualTo(expandedWidth)
    }

    @Test
    fun backFromRailEnteredByDpadReturnsToContent() {
        setShellContent()

        contentStartCard().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()

        composeRule.pressBack()

        contentStartCard().assertIsFocused()
        rail().assertWidthIsEqualTo(collapsedWidth)
    }

    @Test
    fun backFromRailEnteredByBackExitsTheApp() {
        setShellContent()

        composeRule.pressBack()
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()

        // No BackHandler is enabled in this state, so Back falls through to the activity.
        composeRule.pressBack()

        val activity = checkNotNull(hostActivity)
        assertTrue(
            "Back on a rail opened by Back must exit the app",
            activity.isFinishing || activity.isDestroyed,
        )
    }

    // The anchor is in its first frame, where focus goes unannounced: on a Shield TalkBack parked
    // on the profile avatar instead.
    @Test
    fun underAScreenReaderTheShellsFirstFocusWaitsUntilItCanBeHeard() {
        composeRule.mainClock.autoAdvance = false
        setShellContent(spokenAccessibilityEnabled = true, settleEntryFocus = false)
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }

        contentStartCard().assertExists().assertIsNotFocused()

        composeRule.mainClock.advanceTimeBy(ANNOUNCE_WAIT_MS)
        composeRule.mainClock.autoAdvance = true
        contentStartCard().assertIsFocused()
    }

    @Test
    fun withoutAScreenReaderTheShellsFirstFocusIsImmediate() {
        composeRule.mainClock.autoAdvance = false
        setShellContent(spokenAccessibilityEnabled = false)
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }

        contentStartCard().assertIsFocused()
        composeRule.mainClock.autoAdvance = true
    }

    // TalkBack for TV drops a focus event on a brand-new node, so the pressed row keeps focus
    // until the wait ends.
    @Test
    fun underAScreenReaderACrossBranchPressHandsFocusOverAfterTheWait() {
        setShellContent(spokenAccessibilityEnabled = true)
        contentStartCard().performKeyInput { pressKey(Key.DirectionLeft) }
        walkRail(IglooDestination.Home, IglooDestination.Movies)
        val moviesRow = composeRule.onNodeWithContentDescription("Movies")
        moviesRow.assertIsFocused()

        composeRule.mainClock.autoAdvance = false
        moviesRow.performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithTag("poster_card_1").assertExists()
        moviesRow.assertIsFocused()

        composeRule.mainClock.advanceTimeBy(ANNOUNCE_WAIT_MS)
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("poster_card_1").assertIsFocused()
        rail().assertWidthIsEqualTo(collapsedWidth)
    }

    @Test
    fun aMoveIntoThePaneDuringTheWaitIsNotOverridden() {
        setShellContent(spokenAccessibilityEnabled = true)
        contentStartCard().performKeyInput { pressKey(Key.DirectionLeft) }
        walkRail(IglooDestination.Home, IglooDestination.Movies)
        composeRule.onNodeWithContentDescription("Movies")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        // waitForIdle does not fast-forward the deferred request's delay; the clock has to.
        composeRule.mainClock.advanceTimeBy(ANNOUNCE_WAIT_MS)
        composeRule.onNodeWithTag("poster_card_1").assertIsFocused()
        composeRule.onNodeWithTag("poster_card_1").performKeyInput { pressKey(Key.DirectionLeft) }
        walkRail(IglooDestination.Movies, IglooDestination.Home)
        val homeRow = composeRule.onNodeWithContentDescription("Home")
        homeRow.assertIsFocused()

        composeRule.mainClock.autoAdvance = false
        homeRow.performKeyInput { pressKey(Key.DirectionCenter) }
        repeat(4) { composeRule.mainClock.advanceTimeByFrame() }
        contentStartCard().assertExists()
        homeRow.performKeyInput { pressKey(Key.DirectionRight) }
        contentStartCard().assertIsFocused()
        contentStartCard().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.mainClock.advanceTimeByFrame()
        val chosen = composeRule.onNode(isFocused()).fetchSemanticsNode().id
        contentStartCard().assertIsNotFocused()

        composeRule.mainClock.advanceTimeBy(ANNOUNCE_WAIT_MS)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(chosen, composeRule.onNode(isFocused()).fetchSemanticsNode().id)
    }

    @Test
    fun signOutOpenedDuringTheWaitKeepsFocusInTheDialog() {
        setShellContent(spokenAccessibilityEnabled = true)
        contentStartCard().performKeyInput { pressKey(Key.DirectionLeft) }
        walkRail(IglooDestination.Home, IglooDestination.Movies)

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithContentDescription("Movies")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
        walkRail(IglooDestination.Movies, IglooDestination.Settings, past = 2)
        composeRule.onNodeWithContentDescription("Sign out")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        val cancel = composeRule.onNodeWithContentDescription("Cancel")
        cancel.assertIsFocused()

        composeRule.mainClock.advanceTimeBy(ANNOUNCE_WAIT_MS)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        cancel.assertIsFocused()
        composeRule.onNodeWithTag("poster_card_1").assertDoesNotExist()
    }

    @Test
    fun searchIsReachableFromTheRail() {
        setShellContent()

        composeRule.openDestination(IglooDestination.Search)

        composeRule.onNodeWithTag("search_field").assertIsDisplayed().assertIsFocused()
    }

    // A TV's default bring-into-view parks focus 30% down the column, which scrolled the rail for
    // every row below Home.
    @Test
    fun focusingADestinationWhoseNeighboursAreInViewDoesNotScrollTheRail() {
        setShellContent()
        val search = composeRule.onNodeWithContentDescription("Search")
        val restingTop = search.getUnclippedBoundsInRoot().top

        contentStartCard().performKeyInput { pressKey(Key.DirectionLeft) }
        rail().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithContentDescription("Watch Rooms").assertIsFocused()

        assertEquals(restingTop, search.getUnclippedBoundsInRoot().top)
    }

    // TalkBack for TV only follows focus onto a row already on screen (docs/known-issues.md).
    @Test
    fun theDestinationTheDpadReachesNextIsAlreadyWholeOnScreen() {
        setShellContent()
        contentStartCard().performKeyInput { pressKey(Key.DirectionLeft) }
        val destinations = IglooDestination.entries
        val home = destinations.indexOf(IglooDestination.Home)
        val walk = (home until destinations.lastIndex).map { it to it + 1 } +
            (destinations.lastIndex downTo 1).map { it to it - 1 }

        walk.forEach { (from, to) ->
            composeRule.onNodeWithContentDescription(destinations[from].label).assertIsFocused()
            val next = composeRule.onNodeWithContentDescription(destinations[to].label)
            assertEquals(
                "${destinations[to].label} must be whole on screen before focus leaves ${destinations[from].label}",
                next.getUnclippedBoundsInRoot().height,
                next.getBoundsInRoot().height,
            )
            val key = if (to > from) Key.DirectionDown else Key.DirectionUp
            rail().performKeyInput { pressKey(key) }
        }
        composeRule.onNodeWithContentDescription(destinations.first().label).assertIsFocused()
    }

    // With a physical remote TalkBack moves by geometry; from a card low on Home that reached the
    // row level with it, usually Sign out.
    @Test
    fun theCollapsedRailLetsTalkBackHearOnlyTheCurrentDestination() {
        setShellContent()
        val others = IglooDestination.entries.map { it.label } - "Home" + accountRows

        railRow("Home").assert(heard)
        others.forEach { railRow(it).assert(hidden) }

        contentStartCard().performKeyInput { pressKey(Key.DirectionLeft) }

        (others + "Home").forEach { railRow(it).assert(heard) }
    }

    // At Large the walk to Settings scrolls Home off the top, and Home is the only row TalkBack
    // can reach once collapsed.
    @Test
    fun theCollapsedRailScrollsTheCurrentDestinationBackOnScreen() {
        setShellContent(uiScale = UiScale.Large)

        contentStartCard().performKeyInput { pressKey(Key.DirectionLeft) }
        walkRail(IglooDestination.Home, IglooDestination.Settings)
        composeRule.onNodeWithContentDescription("Settings").assertIsFocused()
        railRow("Home").assertIsNotDisplayed()

        rail().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitForIdle()
        contentStartCard().assertIsFocused()

        railRow("Home").assertIsDisplayed().assert(heard)
    }

    @Test
    fun theCollapsedRailScrollsALowCurrentDestinationBackOnScreen() {
        setShellContent(uiScale = UiScale.Large)
        openSettings()
        placeholderStartCard().assertIsFocused()

        placeholderStartCard().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithContentDescription("Settings").assertIsFocused()
        walkRail(IglooDestination.Settings, IglooDestination.Search)
        composeRule.onNodeWithContentDescription("Search").assertIsFocused()
        railRow("Settings").assertIsNotDisplayed()

        rail().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitForIdle()
        placeholderStartCard().assertIsFocused()

        railRow("Settings").assertIsDisplayed().assert(heard)
    }

    @Test
    fun theRowTalkBackHearsFollowsTheDestination() {
        setShellContent()

        openSettings()
        placeholderStartCard().assertIsFocused()

        railRow("Settings").assert(heard)
        railRow("Home").assert(hidden)
    }

    @Test
    fun accountRowsHandDpadRightToTheContent() {
        setShellContent()

        contentStartCard().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()

        walkRail(IglooDestination.Home, IglooDestination.Settings, past = 2)
        composeRule.onNodeWithContentDescription("Sign out").assertIsFocused()

        composeRule.onNodeWithContentDescription("Sign out")
            .performKeyInput { pressKey(Key.DirectionRight) }
        contentStartCard().assertIsFocused()
        rail().assertWidthIsEqualTo(collapsedWidth)
    }

    @Test
    fun backInsideTheSignOutDialogCancelsItAndRestoresFocus() {
        setShellContent()
        composeRule.onNodeWithContentDescription("Sign out").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Sign out of Igloo?").assertIsDisplayed()

        composeRule.pressBack()

        composeRule.onAllNodesWithText("Sign out of Igloo?").assertCountEquals(0)
        composeRule.onNodeWithContentDescription("Sign out").assertIsFocused()
        assertTrue(
            "Back inside the dialog must not finish the activity",
            checkNotNull(hostActivity).let { !it.isFinishing && !it.isDestroyed },
        )
        rail().assertWidthIsEqualTo(expandedWidth)
    }

    @Test
    fun backWhileSignOutIsPendingClosesTheModalAndRestoresFocus() {
        setShellContent(
            initialSignOut = SignOutUiState(confirming = true, pending = true),
        )
        composeRule.onNodeWithContentDescription("Signing out…").assertIsFocused()

        composeRule.pressBack()

        composeRule.onAllNodesWithText("Sign out of Igloo?").assertCountEquals(0)
        composeRule.onNodeWithContentDescription("Sign out").assertIsFocused()
        rail().assertWidthIsEqualTo(expandedWidth)
    }
}

/** Longer than the helper's wait, so the deferred request has certainly run. */
private const val ANNOUNCE_WAIT_MS = ANNOUNCED_FOCUS_WAIT_MS + 100L
