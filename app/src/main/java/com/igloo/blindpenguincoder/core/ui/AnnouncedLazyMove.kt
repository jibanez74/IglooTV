package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A node focused in its first frame is never announced, and TalkBack for TV then moves focus itself
 * on the scroll (§8.3), so under a screen reader an unplaced target line is revealed first.
 */
internal class AnnouncedLazyMove(
    private val scope: CoroutineScope,
    private val scrollable: ScrollableState,
    private val screenReader: () -> Boolean,
    private val focusedIndex: () -> Int,
    private val lastIndex: () -> Int,
    private val isPlaced: (index: Int) -> Boolean,
    /** Signed pixels. */
    private val revealDistance: (forward: Boolean) -> Float,
    /** Signed pixels. */
    private val settleDistance: (forward: Boolean) -> Float,
    private val requesterFor: (index: Int) -> FocusRequester?,
    private val stillOnCourse: (origin: Int, target: Int) -> Boolean,
) {
    private var inFlight: Job? = null

    /** [stride] is the items per line: the column count for a grid, 1 for a row. */
    fun onPreviewKey(event: KeyEvent, forwardKey: Key, backKey: Key, stride: Int): Boolean {
        if (!screenReader() || event.type != KeyEventType.KeyDown) return false
        val forward = when (event.key) {
            forwardKey -> true
            backKey -> false
            else -> return false
        }
        if (inFlight?.isActive == true) return true
        val origin = focusedIndex()
        if (origin < 0) return false
        val lastIndex = lastIndex()
        val targetLine = origin / stride + if (forward) 1 else -1
        if (targetLine < 0 || targetLine > lastIndex / stride) return false
        // A shorter last line has no card in this column; its last card is the nearest.
        val target = (origin + if (forward) stride else -stride).coerceAtMost(lastIndex)
        if (isPlaced(target)) return false
        inFlight = scope.launch {
            scrollable.scrollBy(revealDistance(forward))
            awaitAccessibilitySnapshot(ANNOUNCED_LINE_WAIT_MS)
            if (!stillOnCourse(origin, target)) return@launch
            // Hold the scroll: bring-into-view would take the origin line off screen before
            // TalkBack for TV handles the focus event, and it would pick a card of its own.
            scrollable.scroll(MutatePriority.PreventUserInput) {
                requesterFor(target)?.requestFocusSafely()
                delay(ANNOUNCED_LINE_WAIT_MS)
            }
            scrollable.animateScrollBy(settleDistance(forward))
        }
        return true
    }
}
