package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

internal fun Modifier.clearedSemanticsIf(cleared: Boolean): Modifier =
    if (cleared) clearAndSetSemantics { } else this

/** Its descendants stay reachable. */
internal fun Modifier.hiddenFromAccessibilityIf(hidden: Boolean): Modifier =
    if (hidden) semantics { hideFromAccessibility() } else this

/**
 * §6.3. For the [last] item of a row, first in its modifier chain. TalkBack for TV ignores a pinned
 * edge and answers Right with any node that reaches farther right, such as a card in the next row.
 * The item's accessibility bounds therefore run on to the end of the screen, where its row clips
 * them; its size, drawing and d-pad focus do not change. In a test, `performScrollTo` never returns
 * on such an item, which is wider than its row: use `requestFocus`.
 */
internal fun Modifier.endsRowForAccessibilityIf(last: Boolean): Modifier =
    if (last) {
        this.layout { measurable, constraints ->
            val beyond = VIEWPORT_WIDTH.roundToPx()
            val placeable = measurable.measure(constraints.offset(horizontal = beyond))
            layout(placeable.width - beyond, placeable.height) { placeable.placeRelative(0, 0) }
        }
            // The outermost merging node is the one whose size becomes the bounds.
            .semantics(mergeDescendants = true) {}
            .padding(end = VIEWPORT_WIDTH)
    } else {
        this
    }

/** §2.1: every TV reports this width, so a row's last item always reaches the edge. */
private val VIEWPORT_WIDTH = 960.dp
