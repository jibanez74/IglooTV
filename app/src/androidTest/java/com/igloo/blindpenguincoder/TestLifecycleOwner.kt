package com.igloo.blindpenguincoder

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

internal class TestLifecycleOwner : LifecycleOwner {
    val registry = LifecycleRegistry.createUnsafe(this)
    override val lifecycle: Lifecycle get() = registry
}

internal fun TestLifecycleOwner.moveTo(rule: ComposeTestRule, state: Lifecycle.State) {
    rule.runOnUiThread { registry.currentState = state }
    rule.waitForIdle()
}

internal fun TestLifecycleOwner.backgroundAndReturn(rule: ComposeTestRule) {
    moveTo(rule, Lifecycle.State.CREATED)
    moveTo(rule, Lifecycle.State.RESUMED)
}
