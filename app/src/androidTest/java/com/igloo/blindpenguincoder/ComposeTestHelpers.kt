package com.igloo.blindpenguincoder

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.LocalIglooReducedMotion
import com.igloo.blindpenguincoder.core.design.UiScale
import com.igloo.blindpenguincoder.core.design.viewportFactor
import com.igloo.blindpenguincoder.core.navigation.IglooDestination
import com.igloo.blindpenguincoder.feature.shared.ITEM_REST_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

// Compose tests default to touch mode, which prevents D-pad focus on TV controls.
internal val tvTestConfig = ComposeUiTestConfig(inputMode = InputMode.Keyboard)

internal fun ComposeContentTestRule.pressBack() {
    runOnUiThread {
        val host = ActivityLifecycleMonitorRegistry.getInstance()
            .getActivitiesInStage(Stage.RESUMED)
            .single() as ComponentActivity
        host.onBackPressedDispatcher.onBackPressed()
    }
    waitForIdle()
}

internal fun ComposeContentTestRule.setIglooContent(content: @Composable () -> Unit) =
    setContent { IglooTheme(content = content) }

internal tailrec fun Context.findActivity(): Activity = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> error("The compose test host context is not an Activity")
}

@Composable
internal fun AssertReferenceViewport() {
    val widthDp = LocalWindowInfo.current.containerSize.width / LocalDensity.current.density
    assertTrue(
        "test device reports ${widthDp}dp wide; this suite assumes the 960dp reference viewport",
        viewportFactor(widthDp) == 1f,
    )
}

internal fun isHeading() = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

internal fun isPoliteLiveRegion() =
    SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

internal fun SemanticsNodeInteraction.clickActionLabel(): String? =
    fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.label

internal fun clickActionLabelled(label: String) = SemanticsMatcher("click action labelled $label") {
    it.config.getOrNull(SemanticsActions.OnClick)?.label == label
}

/** The rail's rows overflow its column at 540dp, so the row is scrolled into view first. */
internal fun ComposeTestRule.openDestination(destination: IglooDestination) {
    onNodeWithContentDescription(destination.label).performScrollTo().performClick()
    waitForIdle()
}

/** A page at a time for as long as the node offers it: what `ACTION_SCROLL_FORWARD` does. */
internal fun ComposeTestRule.scrollToEndLikeAScreenReader(tag: String) {
    val node = onNodeWithTag(tag)
    val page = node.fetchSemanticsNode().size.height.toFloat()
    fun range() = node.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
    fun canScroll() = range().let { it.value() < it.maxValue() }
    assertTrue("$tag has nothing to scroll", canScroll())
    while (canScroll()) {
        val before = range().value()
        node.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, page) }
        waitForIdle()
        assertTrue("$tag offers a scroll that does not move it", range().value() > before)
    }
}

/** A pane's count that changes while a card has focus is spoken once focus has rested. */
internal fun ComposeTestRule.letFocusRest() {
    waitForIdle()
    mainClock.advanceTimeBy(ITEM_REST_MS)
    waitForIdle()
}

internal fun ComposeTestRule.focusAndPress(tag: String) {
    onNodeWithTag(tag).requestFocus()
    onNodeWithTag(tag)
        .assertIsFocused()
        .performKeyInput { pressKey(Key.DirectionCenter) }
    waitForIdle()
}

internal fun SemanticsNodeInteraction.assertFullyOnscreen(rule: ComposeTestRule): SemanticsNodeInteraction {
    assertIsDisplayed()
    val root = rule.onRoot().getUnclippedBoundsInRoot()
    val bounds = getUnclippedBoundsInRoot()
    assertTrue("Focused control starts above the viewport: $bounds", bounds.top >= root.top)
    assertTrue("Focused control ends below the viewport: $bounds", bounds.bottom <= root.bottom)
    return this
}

/** What TalkBack's geometric search needs to find nothing to the right of a row's last item. */
internal fun SemanticsNodeInteraction.assertAccessibilityBoundsReachTheEnd(rule: ComposeTestRule) {
    val end = rule.onRoot().fetchSemanticsNode().boundsInRoot.right
    val bounds = fetchSemanticsNode().boundsInRoot
    assertTrue("The bounds end before the screen does: $bounds", bounds.right >= end)
}

internal const val VIEWPORT_TAG = "tv-viewport"

// Not `onRoot()`, which is the whole window. IglooTheme sizes from the window, not this box, so
// pair it with [AssertReferenceViewport].
@Composable
internal fun ReferenceViewport(content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = Modifier
            .size(width = 960.dp, height = 540.dp)
            .testTag(VIEWPORT_TAG),
        content = content,
    )
}

// Reduced motion is pinned inside the theme, which would otherwise supply the system value.
@Composable
internal fun ReferenceTvPanel(
    uiScale: UiScale = UiScale.Standard,
    pinReducedMotion: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    IglooTheme(uiScale = uiScale) {
        AssertReferenceViewport()
        CompositionLocalProvider(
            LocalIglooReducedMotion provides (pinReducedMotion || LocalIglooReducedMotion.current),
        ) {
            ReferenceViewport(content)
        }
    }
}

internal fun ComposeTestRule.viewportBounds() =
    onNodeWithTag(VIEWPORT_TAG).fetchSemanticsNode().boundsInRoot

internal fun SemanticsNodeInteraction.assertWithinViewport(
    rule: ComposeTestRule,
    case: String,
    horizontal: Boolean = true,
): SemanticsNodeInteraction {
    assertIsDisplayed()
    val viewport = rule.onNodeWithTag(VIEWPORT_TAG).getUnclippedBoundsInRoot()
    val bounds = getUnclippedBoundsInRoot()
    assertTrue("$case: starts above the viewport: $bounds", bounds.top >= viewport.top)
    assertTrue("$case: ends below the viewport: $bounds", bounds.bottom <= viewport.bottom)
    if (horizontal) {
        assertTrue("$case: starts left of the viewport: $bounds", bounds.left >= viewport.left)
        assertTrue("$case: ends right of the viewport: $bounds", bounds.right <= viewport.right)
    }
    return this
}

internal fun ComposeTestRule.letChromeHide() {
    mainClock.autoAdvance = false
    mainClock.advanceTimeBy(4_500)
    mainClock.autoAdvance = true
    waitForIdle()
}

/** Polls: the platform tree TalkBack reads trails Compose's semantics by an accessibility batch. */
internal fun <T> ComposeTestRule.assertPlatformTree(
    expected: List<T>,
    timeoutMs: Long = 5_000,
    collect: (root: AccessibilityNodeInfo, into: MutableList<T>) -> Unit,
) {
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    val deadline = SystemClock.uptimeMillis() + timeoutMs
    var found: List<T>
    do {
        waitForIdle()
        found = buildList { automation.rootInActiveWindow?.let { collect(it, this) } }
        if (found == expected) return
        Thread.sleep(100)
    } while (SystemClock.uptimeMillis() < deadline)
    assertEquals(expected, found)
}

/** Only visible, actionable navigation and overlay nodes in the platform tree. */
internal fun ComposeTestRule.assertNavigationNodes(vararg expected: Pair<String, Boolean>) {
    val labels = IglooDestination.entries.map { it.label } +
        listOf("Switch profile", "Sign out", "Cancel", "Confirm sign out", "Go to album", "Go to artist")
    fun collect(node: AccessibilityNodeInfo, into: MutableList<Pair<String, Boolean>>) {
        val label = node.contentDescription?.toString()
        // Search has a Movies tab with the same label as the rail button.
        val button = node.className == android.widget.Button::class.java.name
        if (button && node.isVisibleToUser && node.isClickable && label != null && label in labels) {
            // Compose exposes selected on a button through Android's checked state.
            @Suppress("DEPRECATION")
            into += label to node.isChecked
        }
        repeat(node.childCount) { node.getChild(it)?.let { child -> collect(child, into) } }
    }
    assertPlatformTree(expected.toList(), collect = ::collect)
}
