package com.igloo.blindpenguincoder.core.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics

internal fun Modifier.clearedSemanticsIf(cleared: Boolean): Modifier =
    if (cleared) clearAndSetSemantics { } else this

/** Its descendants stay reachable. */
internal fun Modifier.hiddenFromAccessibilityIf(hidden: Boolean): Modifier =
    if (hidden) semantics { hideFromAccessibility() } else this
