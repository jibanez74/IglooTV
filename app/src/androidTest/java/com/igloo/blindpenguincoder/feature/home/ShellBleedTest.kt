package com.igloo.blindpenguincoder.feature.home

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.ReferenceTvPanel
import com.igloo.blindpenguincoder.TestIglooApp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.navigation.IglooDestination
import com.igloo.blindpenguincoder.openDestination
import com.igloo.blindpenguincoder.testHomeShows
import com.igloo.blindpenguincoder.testHero
import com.igloo.blindpenguincoder.testHomeMovies
import com.igloo.blindpenguincoder.testHomeState
import com.igloo.blindpenguincoder.tvTestConfig
import com.igloo.blindpenguincoder.viewportBounds
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Asserts where things are, which semantics cannot show. Measured against a literal 960x540dp
// box: `onRoot()` is the whole window, taller than a TV panel on some devices.
@RunWith(AndroidJUnit4::class)
class ShellBleedTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var railWidth: Dp = Dp.Unspecified
    private var gutter: Dp = Dp.Unspecified

    private fun setShellContent() {
        composeRule.setContent {
            ReferenceTvPanel {
                railWidth = IglooTheme.layout.navRailCollapsedWidth
                gutter = IglooTheme.spacing.xl
                TestIglooApp(
                    home = testHomeState(
                        hero = HomeHeroState.Loaded(listOf(testHero)),
                        latestMovies = testHomeMovies,
                        latestShows = testHomeShows,
                    ),
                )
            }
        }
        composeRule.waitForIdle()
    }


    @Test
    fun theHeroBackdropReachesEveryPhysicalEdgeItCan() {
        setShellContent()

        val panel = composeRule.viewportBounds()
        val hero = composeRule.onNodeWithTag("home_hero_bleed").fetchSemanticsNode().boundsInRoot

        assertTrue("hero left ${hero.left} should sit on the panel edge ${panel.left}", hero.left == panel.left)
        assertTrue("hero top ${hero.top} should sit on the panel edge ${panel.top}", hero.top == panel.top)
        assertTrue("hero right ${hero.right} should sit on the panel edge ${panel.right}", hero.right == panel.right)
    }

    // The art bleeds, the node does not: TalkBack moves by geometry, so a node at the panel edge
    // left nothing to its left and Left never reached the rail.
    @Test
    fun theHerosOneNodeStartsAtTheContentInsetPastTheRail() {
        setShellContent()

        val hero = composeRule.onNodeWithTag("home_hero").fetchSemanticsNode().boundsInRoot
        val expected = with(composeRule.density) { (railWidth + gutter).toPx() }
        assertTrue(
            "hero node left ${hero.left} should sit at the content inset $expected",
            kotlin.math.abs(hero.left - expected) < 2f,
        )
    }

    @Test
    fun theRailScrollSurfaceSpansThePanelWhileItsCardsStayInset() {
        setShellContent()

        val panel = composeRule.viewportBounds()
        val density = composeRule.density
        val rail = composeRule.onNodeWithTag("rail_scroll_Continue Watching")
            .fetchSemanticsNode().boundsInRoot

        // §8.3: the surface bleeds to the physical edge.
        assertTrue("rail right ${rail.right} should reach the panel edge ${panel.right}", rail.right == panel.right)

        val firstCard = composeRule.onNodeWithTag("continue_card_${testHomeMovies.first().id}")
            .fetchSemanticsNode().boundsInRoot
        val expected = with(density) { (railWidth + gutter).toPx() }
        assertTrue(
            "first card left ${firstCard.left} should sit at the content inset $expected",
            kotlin.math.abs(firstCard.left - expected) < 2f,
        )
    }

    @Test
    fun homeCarriesNoPaneHeaderAndNoDevelopmentBadge() {
        setShellContent()

        composeRule.onAllNodesWithText("Your media center starts here.").assertCountEquals(0)
        composeRule.onAllNodesWithText("Base app").assertCountEquals(0)
    }

    // With the header gone, the pane title is the only thing announcing a destination change.
    @Test
    fun theDestinationChangeIsStillAnnouncedWithoutAHeader() {
        setShellContent()

        composeRule.onNodeWithTag("content_pane")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Home"))

        composeRule.openDestination(IglooDestination.Movies)

        composeRule.onNodeWithTag("content_pane")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Movies"))
    }
}
