package com.igloo.blindpenguincoder.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.staticCompositionLocalOf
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
    try {
        requestFocus()
    } catch (_: IllegalStateException) {
        false
    }

/**
 * A disappearing anchor may leave focus empty. Only a new owner or a cover invalidates a pending
 * handoff, even if the user returns to the original row before the announcement finishes.
 */
internal class FocusHandoffs(private val onRestoreStart: () -> Unit = {}) {
    private var generation = 0L
    var covered = false
        set(value) {
            if (value && !field) invalidate()
            field = value
        }

    fun beginRestore() {
        if (!covered) onRestoreStart()
    }

    fun invalidate() {
        generation++
    }

    fun checkpoint(): () -> Boolean {
        val start = generation
        return { start == generation && !covered }
    }
}

internal val LocalFocusHandoffs = staticCompositionLocalOf<FocusHandoffs?> { null }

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
 * focused node disposing drops focus. Another owner can supersede it during the wait.
 */
@Composable
internal fun rememberRefocusAfterSwap(
    key: Any?,
    screenReader: Boolean = rememberSpokenAccessibilityEnabled(),
    refocus: () -> Unit,
): (Boolean) -> Unit {
    val ownsFocus = remember { mutableStateOf(false) }
    val handoffs = LocalFocusHandoffs.current
    val ownedFocusAtSwap = remember(key) { ownsFocus.value }
    LaunchedEffect(key) {
        if (!ownedFocusAtSwap) return@LaunchedEffect
        handoffs?.beginRestore()
        val pending = handoffs?.checkpoint()
        if (screenReader) awaitAccessibilitySnapshot(ANNOUNCED_FOCUS_WAIT_MS)
        if (pending == null || pending()) refocus()
    }
    return remember(handoffs) {
        { focused ->
            if (focused && !ownsFocus.value) handoffs?.invalidate()
            ownsFocus.value = focused
        }
    }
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
