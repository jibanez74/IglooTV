package com.igloo.blindpenguincoder.feature.home

import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestIglooApp
import com.igloo.blindpenguincoder.assertPlatformTree
import com.igloo.blindpenguincoder.clickActionLabelled
import com.igloo.blindpenguincoder.core.ui.ANNOUNCED_FOCUS_WAIT_MS
import com.igloo.blindpenguincoder.pressBack
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testContinueHero
import com.igloo.blindpenguincoder.testHomeShows
import com.igloo.blindpenguincoder.testHero
import com.igloo.blindpenguincoder.testHomeMovies
import com.igloo.blindpenguincoder.testHomeState
import com.igloo.blindpenguincoder.testShowHero
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §11.3.1
@RunWith(AndroidJUnit4::class)
class HomeHeroFocusTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var heroState by mutableStateOf<HomeHeroState>(HomeHeroState.Loading)
    private val opened = mutableListOf<Long>()
    private val showsOpened = mutableListOf<Long>()
    private val resumed = mutableListOf<Long>()

    private val bothPages = HomeHeroState.Loaded(listOf(testHero, testShowHero))

    private val moviePageDescription = "Recently added movie, 1 of 2. Heat. " +
        "Rated 8.2 out of 10, R, 1995, 2 hours and 50 minutes. " +
        "Obsessive master thief Neil McCauley leads a top-notch crew."
    private val showPageDescription = "Recently added TV show, 2 of 2. Severance. " +
        "Rated 8.4 out of 10, TV-MA, 2022, 2 seasons. " +
        "Mark leads a team of office workers whose memories have been split."

    private fun setShellContent(
        initialHero: HomeHeroState,
        screenReader: Boolean = false,
    ) {
        heroState = initialHero
        opened.clear()
        showsOpened.clear()
        resumed.clear()
        composeRule.setIglooContent {
            TestIglooApp(
                home = testHomeState(
                    hero = heroState,
                    latestMovies = testHomeMovies,
                    latestShows = testHomeShows,
                ),
                onMovieSelected = { id -> opened += id },
                onShowSelected = { id -> showsOpened += id },
                onResumeEpisode = { id -> resumed += id },
                spokenAccessibilityEnabled = screenReader,
            )
        }
        // §6.3: under a screen reader the shell's first focus waits to be heard.
        if (screenReader) composeRule.mainClock.advanceTimeBy(ANNOUNCED_FOCUS_WAIT_MS + 100)
        composeRule.waitForIdle()
    }

    private fun hero() = composeRule.onNodeWithTag("home_hero")
    private fun press(key: Key) = hero().performKeyInput { pressKey(key) }
    // A live region made TalkBack re-read the hero on every focus change (measured on a Shield).
    private fun assertNoLiveRegion() =
        hero().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))

    @Test
    fun initialFocusLandsOnTheHeroSkeleton() {
        setShellContent(HomeHeroState.Loading)

        hero().assertIsFocused().assertContentDescriptionEquals("Loading featured titles")
        assertNoLiveRegion()
    }

    @Test
    fun theLoadedHeroIsTheSkeletonsOwnNodeSoFocusNeverMoves() {
        setShellContent(HomeHeroState.Loading)
        val skeletonNode = hero().assertIsFocused().fetchSemanticsNode().id

        heroState = bothPages
        composeRule.waitForIdle()

        // Same node: TalkBack hears a change to the node it is on, not a handoff it would miss.
        hero().assertIsFocused().assertContentDescriptionEquals(moviePageDescription)
        assertEquals(skeletonNode, hero().fetchSemanticsNode().id)
        assertNoLiveRegion()
    }

    // The platform tree, as TalkBack gets it: Compose leaves out a node another fully covers, so
    // stacked page targets once passed every semantics check.
    @Test
    fun thePlatformTreeHoldsOneFocusedHeroNodeOnEitherPage() {
        setShellContent(bothPages)
        assertHeroNodesInPlatformTree(listOf(moviePageDescription to true))

        press(Key.DirectionRight)

        assertHeroNodesInPlatformTree(listOf(showPageDescription to true))
    }

    private fun assertHeroNodesInPlatformTree(expected: List<Pair<String, Boolean>>) =
        composeRule.assertPlatformTree(expected, PLATFORM_TREE_TIMEOUT_MS, ::collectHeroNodes)

    private fun collectHeroNodes(node: AccessibilityNodeInfo, into: MutableList<Pair<String, Boolean>>) {
        node.contentDescription?.toString()?.takeIf { it.startsWith("Recently added") }
            ?.let { into += it to node.isFocused }
        for (i in 0 until node.childCount) node.getChild(i)?.let { collectHeroNodes(it, into) }
    }

    @Test
    fun aHeroThatHidesHandsFocusToTheFirstRail() {
        setShellContent(HomeHeroState.Loading)
        hero().assertIsFocused()

        heroState = HomeHeroState.Hidden
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("continue_card_1").assertIsFocused()
    }

    @Test
    fun focusNotOnTheHeroIsNotStolenWhenItLoads() {
        setShellContent(HomeHeroState.Loading)
        press(Key.DirectionLeft)
        composeRule.onNodeWithContentDescription("Home").assertIsFocused()

        heroState = bothPages
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Home").assertIsFocused()
    }

    @Test
    fun aHeroThatComesBackDoesNotStealFocusFromTheRails() {
        // The hero owned focus before it hid, so whatever remembers that must not still be armed
        // when it returns: by then the user has moved on and the rail owns focus for real.
        setShellContent(HomeHeroState.Loading)
        hero().assertIsFocused()

        heroState = HomeHeroState.Hidden
        composeRule.waitForIdle()
        val firstCard = composeRule.onNodeWithTag("continue_card_1")
        firstCard.assertIsFocused()
        firstCard.performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("continue_card_2").assertIsFocused()

        heroState = bothPages
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("continue_card_2").assertIsFocused()
    }

    @Test
    fun dpadLeftFromTheFirstPageOpensTheSpine() {
        setShellContent(bothPages)

        press(Key.DirectionLeft)

        composeRule.onNodeWithContentDescription("Home").assertIsFocused()
    }

    @Test
    fun dpadRightTurnsToTheShowPageInPlaceAndLeftTurnsBack() {
        setShellContent(bothPages)
        val node = hero().assertIsFocused().fetchSemanticsNode().id

        press(Key.DirectionRight)

        hero().assertIsFocused().assertContentDescriptionEquals(showPageDescription)
        assertEquals(node, hero().fetchSemanticsNode().id)

        press(Key.DirectionLeft)

        hero().assertIsFocused().assertContentDescriptionEquals(moviePageDescription)
    }

    @Test
    fun dpadRightFromTheLastPageStaysPut() {
        setShellContent(bothPages)
        press(Key.DirectionRight)

        press(Key.DirectionRight)

        hero().assertIsFocused().assertContentDescriptionEquals(showPageDescription)
    }

    @Test
    fun dpadLeftFromTheSecondPageTurnsBackRatherThanLeaving() {
        setShellContent(bothPages)
        press(Key.DirectionRight)

        press(Key.DirectionLeft)
        hero().assertIsFocused()
        press(Key.DirectionLeft)

        composeRule.onNodeWithContentDescription("Home").assertIsFocused()
    }

    @Test
    fun aLonePageCancelsRight() {
        setShellContent(HomeHeroState.Loaded(listOf(testHero)))

        press(Key.DirectionRight)

        hero().assertIsFocused()
    }

    @Test
    fun dpadDownFromEitherPageLandsInTheContinueRail() {
        setShellContent(bothPages)

        press(Key.DirectionDown)
        composeRule.onNodeWithTag("continue_card_1").assertIsFocused()

        composeRule.onNodeWithTag("continue_card_1").performKeyInput { pressKey(Key.DirectionUp) }
        press(Key.DirectionRight)
        press(Key.DirectionDown)
        composeRule.onNodeWithTag("continue_card_1").assertIsFocused()
    }

    @Test
    fun upFromTheRailReturnsToThePageTheUserLeft() {
        setShellContent(bothPages)
        press(Key.DirectionRight)
        press(Key.DirectionDown)

        composeRule.onNodeWithTag("continue_card_1").performKeyInput { pressKey(Key.DirectionUp) }

        hero().assertIsFocused().assertContentDescriptionEquals(showPageDescription)
    }

    @Test
    fun theSpineReturnsToThePageTheUserLeft() {
        setShellContent(bothPages)
        press(Key.DirectionRight)

        composeRule.pressBack()
        val home = composeRule.onNodeWithContentDescription("Home").assertIsFocused()
        home.performKeyInput { pressKey(Key.DirectionRight) }

        hero().assertIsFocused().assertContentDescriptionEquals(showPageDescription)
    }

    @Test
    fun eachPageAnnouncesItsFeatureAndPlaceAsOneNode() {
        setShellContent(bothPages)

        hero().assertContentDescriptionEquals(moviePageDescription).assertHasClickAction()
        composeRule.onAllNodesWithText("Heat").assertCountEquals(0)

        press(Key.DirectionRight)

        hero().assertContentDescriptionEquals(showPageDescription).assertHasClickAction()
        composeRule.onAllNodesWithText("Severance").assertCountEquals(0)
    }

    @Test
    fun selectOpensWhicheverPageIsShowing() {
        setShellContent(bothPages)
        press(Key.DirectionRight)

        press(Key.DirectionCenter)
        assertEquals(listOf(testShowHero.id), showsOpened)
        assertEquals(emptyList<Long>(), opened)

        press(Key.DirectionLeft)
        press(Key.Enter)
        assertEquals(listOf(testHero.id), opened)
        assertEquals(listOf(testShowHero.id), showsOpened)
    }

    // §11.3.1
    @Test
    fun theLeadPageAnnouncesWhatIsInProgressAndNamesItsPressResume() {
        setShellContent(HomeHeroState.Loaded(listOf(testContinueHero, testHero, testShowHero)))

        hero()
            .assertContentDescriptionEquals(
                "Continue watching, 1 of 3. Slow Horses. " +
                    "S1 E3, Bad Tradecraft, 45 minutes remaining. " +
                    "River Cartwright follows a lead he was told to drop.",
            )
            .assert(clickActionLabelled("Resume Slow Horses S1 E3"))
        assertNoLiveRegion()

        press(Key.DirectionRight)
        hero().assert(clickActionLabelled("Open Heat"))
    }

    @Test
    fun selectOnTheLeadPageResumesItsEpisodeAndOpensNothing() {
        setShellContent(HomeHeroState.Loaded(listOf(testContinueHero, testHero, testShowHero)))

        press(Key.DirectionCenter)
        assertEquals(listOf(testContinueHero.id), resumed)
        assertEquals(emptyList<Long>(), opened)

        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        assertEquals(listOf(testHero.id), opened)
        assertEquals(listOf(testContinueHero.id), resumed)
    }

    @Test
    fun aLeadPageThatLeavesUnderFocusHandsTheHeroToTheNextPage() {
        setShellContent(HomeHeroState.Loaded(listOf(testContinueHero, testHero, testShowHero)))
        hero().assertIsFocused()

        heroState = bothPages
        composeRule.waitForIdle()

        hero().assertIsFocused().assertContentDescriptionEquals(moviePageDescription)
    }

    @Test
    fun aLeadPageArrivingInFrontLeavesTheUserOnThePageTheyTurnedTo() {
        setShellContent(bothPages)
        press(Key.DirectionRight)

        heroState = HomeHeroState.Loaded(listOf(testContinueHero, testHero, testShowHero))
        composeRule.waitForIdle()

        hero().assertIsFocused().assertContentDescriptionEquals(
            showPageDescription.replace("2 of 2", "3 of 3"),
        )
    }

    @Test
    fun aHeroLeftOnItsFirstPageShowsTheLeadPageWhenOneArrives() {
        setShellContent(bothPages)
        hero().assertContentDescriptionEquals(moviePageDescription)

        heroState = HomeHeroState.Loaded(listOf(testContinueHero, testHero, testShowHero))
        composeRule.waitForIdle()

        hero().assertIsFocused().assert(clickActionLabelled("Resume Slow Horses S1 E3"))
    }

    @Test
    fun turningBackToTheFirstPageLetsANewLeadPageTakeIt() {
        setShellContent(bothPages)
        press(Key.DirectionRight)
        press(Key.DirectionLeft)
        hero().assertContentDescriptionEquals(moviePageDescription)

        heroState = HomeHeroState.Loaded(listOf(testContinueHero, testHero, testShowHero))
        composeRule.waitForIdle()

        hero().assert(clickActionLabelled("Resume Slow Horses S1 E3"))
    }

    @Test
    fun aLonePageHasNoPlaceToGiveAndNoDots() {
        setShellContent(HomeHeroState.Loaded(listOf(testShowHero)))

        hero().assertContentDescriptionEquals(
            "Recently added TV show. Severance. " +
                "Rated 8.4 out of 10, TV-MA, 2022, 2 seasons. " +
                "Mark leads a team of office workers whose memories have been split.",
        )
        composeRule.onAllNodesWithTag("home_hero_dot_active", useUnmergedTree = true)
            .assertCountEquals(0)
        composeRule.onAllNodesWithTag("home_hero_dot", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun theActiveDotFollowsThePageOnScreen() {
        setShellContent(bothPages)
        fun activeDotIsRightOfTheOther(): Boolean {
            val active = composeRule.onNodeWithTag("home_hero_dot_active", useUnmergedTree = true)
                .fetchSemanticsNode()
            val other = composeRule.onNodeWithTag("home_hero_dot", useUnmergedTree = true)
                .fetchSemanticsNode()
            return active.boundsInRoot.left > other.boundsInRoot.left
        }
        assertTrue("the first page's dot leads", !activeDotIsRightOfTheOther())

        press(Key.DirectionRight)

        assertTrue("the second page's dot leads", activeDotIsRightOfTheOther())
    }

    // TalkBack for TV sends ACTION_FOCUS to the node beside its cursor; no arrow reaches the app.
    @Test
    fun aScreenReaderTurnsThePagesByFocusingTheNodeEitherSide() {
        setShellContent(HomeHeroState.Loaded(listOf(testContinueHero, testHero, testShowHero)), screenReader = true)
        composeRule.onNodeWithTag("home_hero_previous").assertDoesNotExist()
        val column = hero().assertIsFocused().fetchSemanticsNode().boundsInRoot
        val next = composeRule.onNodeWithTag("home_hero_next")
        assertEquals(column.right, next.fetchSemanticsNode().boundsInRoot.left, 1f)
        val nextId = next.fetchSemanticsNode().id

        next.requestFocus()

        // The same node grows into the hero, so TalkBack's cursor stays on what it just read.
        hero().assertIsFocused().assertContentDescriptionContains("movie, 2 of 3. Heat", substring = true)
        assertEquals(nextId, hero().fetchSemanticsNode().id)
        assertEquals(column, hero().fetchSemanticsNode().boundsInRoot)

        composeRule.onNodeWithTag("home_hero_next").requestFocus()
        hero().assertIsFocused().assertContentDescriptionContains("TV show, 3 of 3. Severance", substring = true)
        composeRule.onNodeWithTag("home_hero_next").assertDoesNotExist()

        composeRule.onNodeWithTag("home_hero_previous").requestFocus()
        hero().assertIsFocused().assertContentDescriptionContains("movie, 2 of 3. Heat", substring = true)
    }

    @Test
    fun theNeighbouringPagesAreThereOnlyFromTheHeroAndOnlyForAScreenReader() {
        setShellContent(bothPages, screenReader = true)
        composeRule.onNodeWithTag("home_hero_next").assertExists()

        press(Key.DirectionDown)

        composeRule.onNodeWithTag("continue_card_1").assertIsFocused()
        composeRule.onNodeWithTag("home_hero_next").assertDoesNotExist()
    }

    // The d-pad's Down from the hero is wired to the remembered card; TalkBack's is geometry.
    @Test
    fun fromTheHeroAScreenReaderFindsOnlyTheRememberedCard() {
        setShellContent(bothPages, screenReader = true)
        press(Key.DirectionDown)
        composeRule.onNodeWithTag("continue_card_1").performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithTag("continue_card_2").assertIsFocused()
        assertContinueNodesInPlatformTree(3)

        composeRule.onNodeWithTag("continue_card_2").performKeyInput { pressKey(Key.DirectionUp) }

        hero().assertIsFocused()
        assertContinueNodesInPlatformTree(1)
        composeRule.assertPlatformTree(listOf(true)) { root, into ->
            root.collect { if ("Arrival, 2016" in it) into += true }
        }
    }

    // At Large a rail can fill the screen, and TalkBack finds only nodes on it.
    @Test
    fun aRailBelowTheScreenHasANodeOnItForAScreenReader() {
        setShellContent(bothPages, screenReader = true)
        press(Key.DirectionDown)

        composeRule.onAllNodesWithContentDescription("More on Home").onLast().requestFocus()
        composeRule.mainClock.advanceTimeBy(2 * ANNOUNCED_FOCUS_WAIT_MS)

        composeRule.onNodeWithTag("rail_scroll_Recently Added Movies").onChildren().filterToOne(isFocused()).assertExists()
    }

    /** The heading has the rail's name alone; it must never be one of the nodes. */
    private fun assertContinueNodesInPlatformTree(count: Int) =
        composeRule.assertPlatformTree(List(count) { true }) { root, into ->
            root.collect { spoken ->
                if (spoken == "Continue Watching") into += false
                if (spoken.endsWith("remaining")) into += true
            }
        }

    private fun AccessibilityNodeInfo.collect(visit: (String) -> Unit) {
        // UiAutomation may list the nodes a screen reader skips as well.
        if (isImportantForAccessibility) (contentDescription ?: text)?.toString()?.let(visit)
        for (i in 0 until childCount) getChild(i)?.collect(visit)
    }

    private companion object {
        const val PLATFORM_TREE_TIMEOUT_MS = 5_000L
    }
}
