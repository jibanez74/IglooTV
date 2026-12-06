package com.igloo.blindpenguincoder.core.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties

/**
 * An overlay's host is composed under it, so an unpinned edge escapes onto the unseen (§11.4.1).
 */
fun Modifier.pinnedSideways(up: FocusRequester? = null, down: FocusRequester? = null): Modifier =
    focusProperties {
        left = FocusRequester.Cancel
        right = FocusRequester.Cancel
        this.up = up ?: FocusRequester.Cancel
        this.down = down ?: FocusRequester.Cancel
    }

fun Modifier.pinnedToScreen(): Modifier = pinnedSideways()
