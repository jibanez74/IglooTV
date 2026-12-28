package com.igloo.blindpenguincoder.feature.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import com.igloo.blindpenguincoder.core.ui.FocusHandoffs
import com.igloo.blindpenguincoder.core.ui.LocalFocusHandoffs
import com.igloo.blindpenguincoder.core.ui.requestFocusAnnounced
import kotlinx.coroutines.delay

interface PaneContent {
    val isPopulated: Boolean

    val isSkeleton: Boolean

    val isCardless: Boolean

    val isEmpty: Boolean
}

/**
 * Tracked outside composition: the coordinator reads it mid-swap, when the outgoing node is
 * disposing and the focus system's own answer is already stale.
 */
class PaneFocusOwnership(private val tabKeys: Set<String>) {
    private val moves = FocusHandoffs()

    internal fun checkpoint(shell: FocusHandoffs?): () -> Boolean {
        val panePending = moves.checkpoint()
        val shellPending = shell?.checkpoint()
        return { panePending() && (shellPending == null || shellPending()) }
    }

    internal val firstItem = FocusRequester()
    internal val cardless = FocusRequester()
    internal val selectedTab = FocusRequester()

    var focusedItemId: Long? = null
    var cardlessFocused: Boolean = false
    private var focusedChromeKey: String? = null

    val screenOwnedFocus: Boolean
        get() = focusedItemId != null || cardlessFocused || focusedChromeKey != null

    /**
     * Derived, not stored: a d-pad move's two focus callbacks arrive in either order, so a second
     * flag got stuck true.
     */
    val tabFocused: Boolean
        get() = focusedChromeKey in tabKeys

    /**
     * TalkBack for TV can let a live region finish before it names the next card, so while a card
     * has focus this returns only after [ITEM_REST_MS] without a move.
     */
    internal suspend fun awaitItemRest() {
        if (focusedItemId == null) return
        do {
            val atRest = moves.checkpoint()
            delay(ITEM_REST_MS)
        } while (!atRest())
    }

    fun onItemFocusChanged(itemId: Long, focused: Boolean) {
        if (focused) {
            moves.invalidate()
            focusedItemId = itemId
            cardlessFocused = false
            focusedChromeKey = null
        } else if (focusedItemId == itemId) {
            focusedItemId = null
        }
    }

    fun onChromeFocusChanged(key: String, focused: Boolean) {
        if (focused) {
            moves.invalidate()
            focusedChromeKey = key
            focusedItemId = null
            cardlessFocused = false
        } else if (focusedChromeKey == key) {
            focusedChromeKey = null
        }
    }

    fun onCardlessFocusChanged(focused: Boolean) {
        cardlessFocused = focused
        if (focused) {
            moves.invalidate()
            focusedItemId = null
            focusedChromeKey = null
        }
    }
}

/** Past the end of a card's own reading. */
internal const val ITEM_REST_MS = 3_000L

private class PaneFocusHandoffMemory<C : PaneContent>(
    var content: C,
    var contentGeneration: Int,
    var silentReconcileGeneration: Int,
)

/**
 * Memory is per [resetKey], so switching tabs is never itself a handoff. Under a [screenReader],
 * every hand-off waits until TalkBack can hear the newly composed node (§6.3).
 */
@Composable
fun <C : PaneContent> PaneFocusHandoffCoordinator(
    resetKey: Any?,
    content: C,
    contentGeneration: Int,
    scrollToTop: suspend () -> Unit,
    firstItemRequester: FocusRequester,
    cardlessHandoffRequester: FocusRequester,
    focusOwnership: PaneFocusOwnership,
    silentReconcileGeneration: Int = 0,
    containsItem: (C, Long) -> Boolean = { _, _ -> true },
    screenReader: Boolean,
) {
    val memory = remember(resetKey) {
        PaneFocusHandoffMemory(content, contentGeneration, silentReconcileGeneration)
    }
    val handoffs = LocalFocusHandoffs.current
    val focusedItemId = focusOwnership.focusedItemId
    val cardlessFocused = focusOwnership.cardlessFocused
    val screenOwnedFocus = focusOwnership.screenOwnedFocus
    val tabFocused = focusOwnership.tabFocused

    LaunchedEffect(resetKey, content, contentGeneration, silentReconcileGeneration) {
        val outgoingContent = memory.content
        val contentReplaced = contentGeneration != memory.contentGeneration
        val reconciledSilently = silentReconcileGeneration != memory.silentReconcileGeneration
        memory.content = content
        memory.contentGeneration = contentGeneration
        memory.silentReconcileGeneration = silentReconcileGeneration
        val pending = focusOwnership.checkpoint(handoffs)
        suspend fun handOff(requester: FocusRequester) {
            if (!pending() || focusOwnership.tabFocused) return
            handoffs?.beginRestore()
            requester.requestFocusAnnounced(screenReader, pending)
        }

        when {
            contentReplaced && screenOwnedFocus -> when {
                content.isPopulated -> {
                    scrollToTop()
                    if (!tabFocused) handOff(firstItemRequester)
                }

                // The focused row is disposing, so the skeleton's anchor takes over until the page
                // lands.
                content.isCardless || content.isSkeleton ->
                    if (!tabFocused) handOff(cardlessHandoffRequester)

                else -> Unit
            }

            reconciledSilently &&
                focusedItemId != null &&
                outgoingContent.isPopulated &&
                !containsItem(content, focusedItemId) -> when {
                content.isPopulated -> handOff(firstItemRequester)
                content.isEmpty -> handOff(cardlessHandoffRequester)
                else -> Unit
            }

            outgoingContent.isSkeleton && cardlessFocused && content.isPopulated -> {
                scrollToTop()
                handOff(firstItemRequester)
            }

            outgoingContent.isSkeleton && cardlessFocused && content.isCardless ->
                handOff(cardlessHandoffRequester)
        }
    }
}
