package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.offset

internal fun Modifier.clearedSemanticsIf(cleared: Boolean): Modifier =
    if (cleared) clearAndSetSemantics { } else this

/** Its descendants stay reachable. */
internal fun Modifier.hiddenFromAccessibilityIf(hidden: Boolean): Modifier =
    if (hidden) semantics { hideFromAccessibility() } else this

/**
 * §6.3. For the last item of a row, first in its modifier chain. TalkBack for TV ignores a pinned
 * edge and answers Right with any node that reaches farther right, such as a card in the next row.
 * While the item has focus, its accessibility bounds therefore run on past the end of the screen,
 * which clips them; its size, drawing and d-pad focus do not change. Only then, or Up and Down from
 * elsewhere would find the item under or over things it is nowhere near.
 */
@Composable
internal fun Modifier.endsRowForAccessibility(): Modifier {
    var focused by remember { mutableStateOf(false) }
    val beyond = if (focused) LocalWindowInfo.current.containerSize.width else 0
    return this
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints.offset(horizontal = beyond))
            layout(placeable.width - beyond, placeable.height) { placeable.placeRelative(0, 0) }
        }
        // The outermost merging node is the one whose size becomes the bounds.
        .semantics(mergeDescendants = true) {}
        .padding(end = with(LocalDensity.current) { beyond.toDp() })
        .onFocusChanged { focused = it.hasFocus }
}
