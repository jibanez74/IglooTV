package com.igloo.blindpenguincoder

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

/** A lifecycle a suite drives by hand to simulate the host pausing, stopping and resuming. */
internal class TestLifecycleOwner : LifecycleOwner {
    val registry = LifecycleRegistry.createUnsafe(this)
    override val lifecycle: Lifecycle get() = registry
}

/** Moves the lifecycle on the UI thread, then lets the composition react. */
internal fun TestLifecycleOwner.moveTo(rule: ComposeTestRule, state: Lifecycle.State) {
    rule.runOnUiThread { registry.currentState = state }
    rule.waitForIdle()
}

/** Home and back: the trip that releases a player's engine and rebuilds a paused replacement. */
internal fun TestLifecycleOwner.backgroundAndReturn(rule: ComposeTestRule) {
    moveTo(rule, Lifecycle.State.CREATED)
    moveTo(rule, Lifecycle.State.RESUMED)
}
