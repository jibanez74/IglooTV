package com.igloo.blindpenguincoder.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.delay

internal fun Modifier.withRequester(requester: FocusRequester?): Modifier =
    if (requester != null) focusRequester(requester) else this

/**
 * The anchor can be gone when focus is restored before the nodes underneath recompose; landing
 * elsewhere beats the crash `requestFocus()` would raise (§9.3).
 */
internal fun FocusRequester.requestFocusSafely(): Boolean =
    runCatching { requestFocus() }.isSuccess

/** For an overlay its view model can end, so no dismiss callback restores focus (§9.3). */
@Composable
internal fun OnClosed(open: Boolean, onClosed: () -> Unit) {
    val wasOpen = remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (wasOpen.value && !open) onClosed()
        wasOpen.value = open
    }
}

/**
 * Compose announces focus only on nodes in its previous accessibility snapshot (~100ms batches),
 * and TalkBack for TV drops focus for a while after a pane-title change (150ms lost, 700ms heard).
 */
internal suspend fun FocusRequester.requestFocusAnnounced(
    screenReader: Boolean,
    shouldFocus: () -> Boolean = { true },
) {
    if (screenReader) awaitAccessibilitySnapshot(ANNOUNCED_FOCUS_WAIT_MS)
    if (shouldFocus()) requestFocusSafely()
}

/** Focus moved before a new node's first accessibility snapshot is silently dropped. */
internal suspend fun awaitAccessibilitySnapshot(waitMs: Long) {
    withFrameNanos { }
    delay(waitMs)
}

/** Outlasts both Compose's accessibility batch and TalkBack for TV's pane-change window. */
internal const val ANNOUNCED_FOCUS_WAIT_MS = 700L

/** One accessibility batch with margin; on a Shield TalkBack follows new focus ~70ms later. */
internal const val ANNOUNCED_LINE_WAIT_MS = 250L

/**
 * Re-lands focus after [key] swaps what a subtree shows, if it owned focus going in: without this a
 * focused node disposing drops focus. It can't yield to a press during the wait (stale `hasFocus`).
 */
@Composable
internal fun rememberRefocusAfterSwap(
    key: Any?,
    screenReader: Boolean = rememberSpokenAccessibilityEnabled(),
    refocus: () -> Unit,
): (Boolean) -> Unit {
    val ownsFocus = remember { mutableStateOf(false) }
    val ownedFocusAtSwap = remember(key) { ownsFocus.value }
    LaunchedEffect(key) {
        if (!ownedFocusAtSwap) return@LaunchedEffect
        if (screenReader) awaitAccessibilitySnapshot(ANNOUNCED_FOCUS_WAIT_MS)
        refocus()
    }
    return remember { { focused -> ownsFocus.value = focused } }
}

/** A key a newer build renamed loses its memory. */
internal fun <K : Enum<K>> enumKeyedSaver(entries: List<K>) =
    listSaver<SnapshotStateMap<K, Long>, Any>(
        save = { map -> map.flatMap { (key, id) -> listOf(key.name, id) } },
        restore = { saved ->
            mutableStateMapOf<K, Long>().apply {
                saved.chunked(2).forEach { (name, id) ->
                    entries.firstOrNull { it.name == name }?.let { put(it, id as Long) }
                }
            }
        },
    )
