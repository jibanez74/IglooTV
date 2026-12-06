package com.igloo.blindpenguincoder

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.platform.app.InstrumentationRegistry

// Requires real bounds: a second `ActivityScenario.launch` can leave the previous activity's
// nodes placed but with empty `boundsInWindow`.
fun ComposeTestRule.awaitScreen(title: String) {
    waitUntil(WAIT_TIMEOUT_MILLIS) {
        onAllNodesWithText(title).fetchSemanticsNodes().any { !it.boundsInWindow.isEmpty }
    }
}

// For screens whose banner scrolls the title out of the viewport (§11.1.3).
fun ComposeTestRule.awaitContentDescription(description: String) {
    waitUntil(WAIT_TIMEOUT_MILLIS) {
        onAllNodesWithContentDescription(description)
            .fetchSemanticsNodes()
            .any { !it.boundsInWindow.isEmpty }
    }
}

fun ComposeTestRule.awaitTestTag(tag: String) {
    waitUntil(WAIT_TIMEOUT_MILLIS) {
        onAllNodesWithTag(tag).fetchSemanticsNodes().any { !it.boundsInWindow.isEmpty }
    }
}

// False in any full run: `UiAutomation`, connected by [AnimationScaleRule], suppresses every
// other accessibility service.
fun spokenFeedbackEnabled(): Boolean {
    val manager = InstrumentationRegistry.getInstrumentation()
        .targetContext
        .getSystemService(AccessibilityManager::class.java)
    return manager?.isEnabled == true &&
        manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN)
            .isNotEmpty()
}

private const val WAIT_TIMEOUT_MILLIS = 5_000L
