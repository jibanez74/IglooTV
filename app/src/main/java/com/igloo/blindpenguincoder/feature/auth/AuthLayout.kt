package com.igloo.blindpenguincoder.feature.auth

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.iglooSafeArea
import com.igloo.blindpenguincoder.core.design.rememberAmbientProgress
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.core.ui.IglooBrandMark
import com.igloo.blindpenguincoder.core.ui.IglooInlineError
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.iglooAuroraBackdrop
import com.igloo.blindpenguincoder.core.ui.rememberRefocusAfterSwap
import com.igloo.blindpenguincoder.core.ui.rememberSpokenAccessibilityEnabled
import com.igloo.blindpenguincoder.core.ui.requestFocusAnnounced
import com.igloo.blindpenguincoder.core.ui.requestFocusSafely
import com.igloo.blindpenguincoder.feature.shared.readingStopRing
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class AuthCanvas {
    Split,

    Stacked,
}

/**
 * Outlasts TalkBack for TV's answer to a window's first focus, which is late when a text field opens
 * the keyboard at the same moment: 0.7 to 3 s on a busy emulator.
 */
internal const val HEADLINE_STOP_WAIT_MS = 3_000L

/** Outlasts TalkBack's answer on a screen without a keyboard: 92 ms after the first focus on a SHIELD. */
internal const val FIRST_FOCUS_ANSWER_WAIT_MS = 400L

/**
 * How an auth screen opens (§11.1): on its own first control, spoken, with the identity block as a
 * reading stop only after that. TalkBack for TV answers a window's first focus by sending its own
 * to the first target in the tree, which the block would be.
 */
@Stable
internal class AuthArrival(val spokenAccessibilityEnabled: Boolean) {
    val headline = FocusRequester()

    /** Where the identity block hands focus back to. */
    var anchor = FocusRequester.Default

    var headlineIsStop by mutableStateOf(false)
        private set

    private var hasLanded = false

    /** Whether focus is where the user put it, and not where a landing or a lost control left it. */
    private var userMoved by mutableStateOf(false)

    /** Whether the next control to get focus gets it by itself. */
    private var dropped = false

    private val staysWithUser get() = hasLanded && userMoved

    /** Around the surface: focus leaves the group only if the control that had it went or was disabled. */
    val surfaceFocus = Modifier.onFocusChanged { if (!it.hasFocus) expectFocusToMove() }.focusGroup()

    /** Directly around the controls: a scroll container is a focus group too and hides their moves. */
    val controlFocus = Modifier.onFocusChanged {
        if (it.hasFocus) {
            userMoved = !dropped
            dropped = false
        }
    }

    /** Counts the times [landAgainWithout] asks for a new landing, as a key for the screen's effect. */
    var returns by mutableIntStateOf(0)
        private set

    /** For a screen that drops focus on its way to [land]: dropped focus goes to the first target. */
    fun withdrawHeadline() {
        headlineIsStop = false
    }

    /** For a press that may leave its control enabled, and still asks the screen to move focus. */
    fun expectFocusToMove() {
        userMoved = false
        dropped = true
    }

    /**
     * Suspends until the identity block has joined; [onFocused] runs as soon as focus has moved.
     * Only a [newTarget] waits to be heard. The first landing overrules focus that moves meanwhile:
     * TalkBack's own first focus looks like a user's. It can also come just after the landing, which
     * then takes focus back, once. A later landing leaves focus where the user put it.
     */
    suspend fun land(target: FocusRequester, newTarget: Boolean = !hasLanded, onFocused: () -> Unit = {}) {
        anchor = target
        if (!staysWithUser) withdrawHeadline()
        val isFirst = !hasLanded
        var takesFocus = false
        target.requestFocusAnnounced(spokenAccessibilityEnabled && newTarget) {
            takesFocus = !staysWithUser
            takesFocus
        }
        if (takesFocus) {
            userMoved = false
            dropped = false
        }
        hasLanded = true
        onFocused()
        if (spokenAccessibilityEnabled) {
            coroutineScope {
                if (isFirst) launch { takeBackFromFirstFocus(target) }
                delay(HEADLINE_STOP_WAIT_MS)
            }
            headlineIsStop = true
        }
    }

    private suspend fun takeBackFromFirstFocus(target: FocusRequester) {
        withTimeoutOrNull(FIRST_FOCUS_ANSWER_WAIT_MS) { snapshotFlow { userMoved }.first { it } } ?: return
        // The control can be disabled by now, and then the move was the user's.
        if (target.requestFocusSafely()) userMoved = false
    }

    /** For a retry button that an answer takes away: if focus goes with it, the screen lands again. */
    @Composable
    fun landAgainWithout(button: Boolean): Modifier {
        val onFocus = rememberRefocusAfterSwap(button, screenReader = false) { returns++ }
        return Modifier.onFocusChanged { onFocus(it.isFocused) }
    }
}

@Composable
internal fun rememberAuthArrival(
    spokenAccessibilityEnabled: Boolean = rememberSpokenAccessibilityEnabled(),
): AuthArrival = remember(spokenAccessibilityEnabled) { AuthArrival(spokenAccessibilityEnabled) }

/**
 * In [AuthCanvas.Split] both columns are traversal groups, or TalkBack's geometric sort
 * interleaves the identity block with the form rows that share its y position (§12).
 * Focus opens on a control, so the pane title is what says which screen this is. [busy] is for a
 * form that disables every control: the identity block would take the focus they lose, and talk
 * over the status.
 */
@Composable
internal fun AuthSurface(
    title: String,
    subtitle: String,
    arrival: AuthArrival,
    modifier: Modifier = Modifier,
    canvas: AuthCanvas = AuthCanvas.Split,
    busy: Boolean = false,
    mark: @Composable () -> Unit = { AuthBrandMark() },
    headlineModifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val ambient = rememberAmbientProgress()

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(arrival.surfaceFocus)
            .iglooAuroraBackdrop(ambient)
            .semantics { paneTitle = title }
            .testTag("auth_surface"),
    ) {
        when (canvas) {
            AuthCanvas.Split -> Row(
                // Overscan safe area (§2.5); spacing.xl is narrower and shrinks at Compact.
                modifier = Modifier
                    .fillMaxSize()
                    .iglooSafeArea(),
                horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.xxl),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AuthHeadline(
                    title = title,
                    subtitle = subtitle,
                    stacked = true,
                    mark = mark,
                    modifier = Modifier.weight(1f).then(headlineModifier).then(
                        headlineStop(title, subtitle, arrival, busy) { right = arrival.anchor },
                    ),
                )
                AuthFormColumn(arrival = arrival, modifier = Modifier.weight(1f), content = content)
            }

            AuthCanvas.Stacked -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .iglooSafeArea()
                    .verticalScroll(rememberScrollState())
                    .testTag("auth_form")
                    .then(arrival.controlFocus),
                verticalArrangement = Arrangement.spacedBy(
                    space = IglooTheme.spacing.lg,
                    alignment = Alignment.CenterVertically,
                ),
            ) {
                AuthHeadline(
                    title = title,
                    subtitle = subtitle,
                    stacked = false,
                    mark = mark,
                    modifier = Modifier.fillMaxWidth().then(headlineModifier).then(
                        headlineStop(title, subtitle, arrival, busy) {
                            right = arrival.anchor
                            down = arrival.anchor
                        },
                    ),
                )
                content()
            }
        }
    }
}

@Composable
private fun headlineStop(
    title: String,
    subtitle: String,
    arrival: AuthArrival,
    busy: Boolean,
    edges: FocusProperties.() -> Unit,
): Modifier {
    if (!arrival.spokenAccessibilityEnabled) return Modifier
    val stop = if (arrival.headlineIsStop && !busy) {
        Modifier
            .authReadingStop(arrival.headline, edges = edges)
            .clearAndSetSemantics {
                contentDescription = "$title. $subtitle"
                heading()
            }
    } else {
        // As text it would hold a screen reader's cursor and not the focus.
        Modifier.clearAndSetSemantics {}
    }
    // The ring's inset is there before the stop is, so its joining moves nothing.
    return stop.padding(IglooTheme.spacing.md)
}

/**
 * §12's reading stop, with its own edges: a screen reader's cursor can land on any labelled node,
 * and one that cannot take focus leaves Select pressing the control the cursor has just left. No
 * resting hairline, so the canvas stays bare until focus arrives.
 */
@Composable
internal fun Modifier.authReadingStop(
    requester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit = {},
    edges: FocusProperties.() -> Unit,
): Modifier {
    var focused by remember { mutableStateOf(false) }
    return readingStopRing(focused, IglooTheme.radius.xl, overMedia = false, restBorder = false)
        .focusRequester(requester)
        .focusProperties {
            left = FocusRequester.Cancel
            right = FocusRequester.Cancel
            up = FocusRequester.Cancel
            down = FocusRequester.Cancel
            edges()
        }
        .onFocusChanged {
            focused = it.isFocused
            onFocusChanged(it.isFocused)
        }
        .focusable()
}

/** In [AuthCanvas.Stacked] the mark sits beside the words: above them it costs ~80dp of height. */
@Composable
private fun AuthHeadline(
    title: String,
    subtitle: String,
    stacked: Boolean,
    mark: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    val words: @Composable () -> Unit = {
        IglooText(
            text = title,
            style = if (stacked) IglooTheme.typography.titleLarge else IglooTheme.typography.titleMedium,
            color = colors.foreground,
            modifier = Modifier.semantics { heading() },
        )
        IglooText(
            text = subtitle,
            style = IglooTheme.typography.bodyMedium,
            color = colors.mutedForeground,
        )
    }
    if (stacked) {
        Column(
            modifier = Modifier.semantics { isTraversalGroup = true }.then(modifier),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
        ) {
            mark()
            words()
        }
    } else {
        Row(
            modifier = Modifier.semantics { isTraversalGroup = true }.then(modifier),
            horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            mark()
            Column { words() }
        }
    }
}

@Composable
private fun AuthFormColumn(
    arrival: AuthArrival,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        // The scroll is for the degraded states of §11.1 (inline error, larger UiScale or font).
        modifier = modifier
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .semantics { isTraversalGroup = true }
            .testTag("auth_form")
            .then(arrival.controlFocus),
        verticalArrangement = Arrangement.spacedBy(
            space = IglooTheme.spacing.lg,
            alignment = Alignment.CenterVertically,
        ),
    ) {
        content()
    }
}

@Composable
internal fun RestoreErrorRetry(error: AppError?, arrival: AuthArrival, onRetry: () -> Unit) {
    val focusReturn = arrival.landAgainWithout(button = error != null)
    if (error == null) return
    IglooInlineError(
        message = error.toDisplayMessage(),
        actionText = "Retry",
        actionSemanticLabel = "Retry connecting to server",
        onAction = onRetry,
        actionModifier = focusReturn,
    )
}

/**
 * Spoken politely: the button is disabled and unfocused for the whole request, so without this
 * TalkBack says nothing.
 */
@Composable
internal fun AuthBusyText(text: String) {
    IglooText(
        text = text,
        style = IglooTheme.typography.bodyMedium,
        color = IglooTheme.colors.mutedForeground,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
internal fun AuthBrandMark() {
    IglooBrandMark(size = 64.dp.scaled(), textStyle = IglooTheme.typography.titleLarge)
}
