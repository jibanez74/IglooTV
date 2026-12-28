package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.semantics.requestFocus
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Compose announces focus only on nodes in its last accessibility snapshot (on screen), so under a
 * screen reader a move into an off-screen section reveals it, awaits a snapshot, then focuses it.
 */
internal class AnnouncedSectionMove<K : Any>(
    private val scope: CoroutineScope,
    private val scrollable: ScrollableState,
    private val screenReader: () -> Boolean,
    private val focusedSection: () -> K?,
    private val neighbourOf: (key: K, forward: Boolean) -> K?,
    private val isOnScreen: (key: K) -> Boolean,
    /** Shows part of the section — its leading part when moving forward, trailing when back. */
    private val reveal: suspend (key: K, forward: Boolean) -> Unit,
    private val settle: suspend (key: K) -> Unit,
    private val requesterFor: (key: K) -> FocusRequester?,
    private val onArrived: () -> Unit,
) {
    private var inFlight: Job? = null
    val isInFlight: Boolean get() = inFlight?.isActive == true

    /** True when the press was taken over (or swallowed as a repeat mid-move). */
    fun onPreviewKey(event: KeyEvent): Boolean {
        if (!screenReader() || event.type != KeyEventType.KeyDown) return false
        val forward = when (event.key) {
            Key.DirectionDown -> true
            Key.DirectionUp -> false
            else -> return false
        }
        if (isInFlight) return true
        val origin = focusedSection() ?: return false
        val target = neighbourOf(origin, forward) ?: return false
        if (isOnScreen(target)) return false
        depart { travel(origin, target, forward, revealFirst = true, ANNOUNCED_LINE_WAIT_MS) }
        return true
    }

    /**
     * The target's nodes may be new this frame, so the snapshot wait runs even when on screen.
     * [fromEdge]: TalkBack has just moved to an edge target, and ignores a focus change right
     * after its own move. The section may show a sliver of padding, so it is always revealed.
     */
    fun handOff(target: K, forward: Boolean, fromEdge: Boolean = false) {
        if (!screenReader()) {
            requesterFor(target)?.requestFocusSafely()
            return
        }
        val origin = focusedSection()
        inFlight?.cancel()
        val revealFirst = fromEdge || !isOnScreen(target)
        val waitMs = if (fromEdge) ANNOUNCED_FOCUS_WAIT_MS else ANNOUNCED_LINE_WAIT_MS
        depart { travel(origin, target, forward, revealFirst, waitMs) }
    }

    private fun depart(move: suspend () -> Unit) {
        inFlight = scope.launch { move() }.also { job -> job.invokeOnCompletion { onArrived() } }
    }

    private suspend fun travel(origin: K?, target: K, forward: Boolean, revealFirst: Boolean, waitMs: Long) {
        if (revealFirst) reveal(target, forward)
        awaitAccessibilitySnapshot(waitMs)
        val now = focusedSection()
        if (now != origin && now != target) return
        val requester = requesterFor(target) ?: return
        scrollable.scroll(MutatePriority.PreventUserInput) {
            requester.requestFocusSafely()
            delay(ANNOUNCED_LINE_WAIT_MS)
        }
        settle(target)
    }
}

internal class AnnouncedSection(val key: Any, val onChanged: () -> Unit) {
    val entry = FocusRequester()
    val bringIntoView = BringIntoViewRequester()
    var coordinates: LayoutCoordinates? = null
    var hasFocus by mutableStateOf(false)
}

@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.announcedSection(section: AnnouncedSection): Modifier = this
    .bringIntoViewRequester(section.bringIntoView)
    .onGloballyPositioned {
        section.coordinates = it
        section.onChanged()
    }
    .onFocusChanged {
        section.hasFocus = it.hasFocus
        section.onChanged()
    }

/** [modifier] goes on the column *before* its `verticalScroll`: sees the viewport, every press. */
internal class AnnouncedSectionColumn(
    scope: CoroutineScope,
    scrollState: ScrollState,
    val screenReader: () -> Boolean,
    private val order: () -> List<Any>,
    private val requesterFor: (key: Any) -> FocusRequester?,
) {
    private val sections = mutableMapOf<Any, AnnouncedSection>()
    private var viewport: LayoutCoordinates? = null

    /** The nearest section each way that may show too little for TalkBack to land in. */
    private var above by mutableStateOf<Any?>(null)
    private var below by mutableStateOf<Any?>(null)

    fun beyond(forward: Boolean): Any? = (if (forward) below else above).takeIf { it in order() }

    fun section(key: Any): AnnouncedSection = sections.getOrPut(key) { AnnouncedSection(key, ::updateBeyond) }

    private fun present(key: Any): AnnouncedSection? = if (key in order()) section(key) else null

    private val move = AnnouncedSectionMove<Any>(
        scope = scope,
        scrollable = scrollState,
        screenReader = screenReader,
        focusedSection = { order().firstOrNull { section(it).hasFocus } },
        neighbourOf = { key, forward ->
            val keys = order()
            val index = keys.indexOf(key)
            if (index < 0) null else keys.getOrNull(index + if (forward) 1 else -1)
        },
        isOnScreen = { key ->
            val bounds = boundsOf(key)
            val visible = viewport?.attachedBounds()
            if (bounds == null || visible == null) {
                true
            } else {
                // A rail's heading leads its cards; the part that takes focus is below it.
                val targetTop = bounds.top + bounds.height * SECTION_HEADING_FRACTION
                targetTop < visible.bottom && bounds.bottom > visible.top
            }
        },
        reveal = { key, forward ->
            val section = present(key)
            val size = section?.coordinates?.size
            if (section != null && size == null) {
                section.bringIntoView.bringIntoView()
            } else if (section != null && size != null) {
                val height = size.height.toFloat()
                val shown = height * SECTION_REVEAL_FRACTION
                val rect = if (forward) {
                    Rect(0f, 0f, size.width.toFloat(), shown)
                } else {
                    Rect(0f, height - shown, size.width.toFloat(), height)
                }
                section.bringIntoView.bringIntoView(rect)
            }
        },
        settle = { key -> present(key)?.bringIntoView?.bringIntoView() },
        requesterFor = { key -> if (present(key) == null) null else requesterFor(key) },
        onArrived = ::updateBeyond,
    )

    val modifier: Modifier = Modifier
        .onGloballyPositioned {
            viewport = it
            updateBeyond()
        }
        .onPreviewKeyEvent(move::onPreviewKey)

    fun handOff(key: Any) {
        val keys = order()
        val origin = keys.indexOfFirst { section(it).hasFocus }
        move.handOff(key, forward = keys.indexOf(key) >= origin)
    }

    fun moveBeyond(forward: Boolean): Boolean {
        if (move.isInFlight) return true
        move.handOff(beyond(forward) ?: return false, forward, fromEdge = true)
        return true
    }

    private fun boundsOf(key: Any): Rect? = present(key)?.coordinates?.attachedBounds()

    private fun updateBeyond() {
        // An edge target that left under TalkBack's cursor would send it to a node of its choosing.
        if (!screenReader() || move.isInFlight) return
        val visible = viewport?.attachedBounds() ?: return
        val keys = order()
        val focused = keys.indexOfFirst { section(it).hasFocus }
        // Never the focused section: from a row inside it, its own entry would be a step back.
        above = keys.take(if (focused < 0) keys.size else focused).lastOrNull { key ->
            boundsOf(key)?.let { it.bottom - it.height * SECTION_REVEAL_FRACTION <= visible.top } == true
        }
        below = keys.drop(focused + 1).firstOrNull { key ->
            boundsOf(key)?.let { it.top + it.height * SECTION_REVEAL_FRACTION >= visible.bottom } == true
        }
    }
}

/**
 * For a column one section can fill. TalkBack for TV takes a remote's arrows and searches only the
 * nodes on screen (§6.3), so while a screen reader runs a section past either edge has undrawn
 * neighbours there that lead to it, spoken as [edgeLabel]. They add no d-pad stop. The scroller
 * in [content] takes the modifier it is given instead of [AnnouncedSectionColumn.modifier].
 */
@Composable
internal fun SectionEdgeTargets(
    column: AnnouncedSectionColumn,
    edgeLabel: String,
    contentInset: PaddingValues,
    content: @Composable (Modifier) -> Unit,
) {
    val screenReader = column.screenReader()
    // In front: Compose stretches a card cut by the viewport by half a touch target, and a node
    // under another one is not in the tree.
    val edge = Modifier.zIndex(1f).insetHorizontally(contentInset)
    Column(Modifier.fillMaxSize()) {
        if (screenReader) EdgeTargets(column, forward = false, edgeLabel, edge)
        content(
            Modifier.weight(1f).then(column.modifier).semantics {
                // From a heading or a rail's first card TalkBack would scroll a page by itself,
                // past a section or out from under its own cursor. Only the edge targets make it
                // safe to say that there is nothing to scroll.
                if (screenReader) verticalScrollAxisRange = ScrollAxisRange({ 0f }, { 0f })
            },
        )
        if (screenReader) EdgeTargets(column, forward = true, edgeLabel, edge)
    }
}

@Composable
private fun EdgeTargets(column: AnnouncedSectionColumn, forward: Boolean, label: String, modifier: Modifier) {
    Row(modifier.fillMaxWidth().height(1.dp)) {
        val target = column.beyond(forward) ?: return@Row
        // New nodes per section: once a move is over, TalkBack must not still be on its target.
        key(target) {
            // Several, because TalkBack weighs the distance between centres: from a card at the
            // side, a tab above the column would beat one wide target.
            repeat(EDGE_TARGETS) {
                Box(
                    Modifier.weight(1f).fillMaxHeight().semantics {
                        contentDescription = label
                        focused = false
                        requestFocus { column.moveBeyond(forward) }
                    },
                )
            }
        }
    }
}

@Composable
internal fun rememberAnnouncedSectionColumn(
    scrollState: ScrollState,
    screenReader: Boolean,
    order: List<Any>,
    requesterFor: (AnnouncedSectionColumn, Any) -> FocusRequester?,
): AnnouncedSectionColumn {
    val scope = rememberCoroutineScope()
    val currentOrder by rememberUpdatedState(order)
    val currentScreenReader by rememberUpdatedState(screenReader)
    val currentRequesterFor by rememberUpdatedState(requesterFor)
    return remember {
        lateinit var column: AnnouncedSectionColumn
        column = AnnouncedSectionColumn(
            scope = scope,
            scrollState = scrollState,
            screenReader = { currentScreenReader },
            order = { currentOrder },
            requesterFor = { key -> currentRequesterFor(column, key) },
        )
        column
    }
}

/** Unclipped: a section scrolled out of the column must still report where it is. */
private fun LayoutCoordinates.attachedBounds(): Rect? =
    if (isAttached) Rect(positionInRoot(), size.toSize()) else null

/** How much of a section is heading and gap before its focus target, as a fraction of it. */
private const val SECTION_HEADING_FRACTION = 0.3f

private const val EDGE_TARGETS = 8

/** How much of the next section a screen-reader move shows before focusing into it. */
private const val SECTION_REVEAL_FRACTION = 0.6f
