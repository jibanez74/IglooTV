package com.igloo.blindpenguincoder.feature.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooMotion
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_CONTROL_FILL
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_SECONDARY
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_TERTIARY
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_TRACK
import com.igloo.blindpenguincoder.core.design.iglooSafeArea
import com.igloo.blindpenguincoder.core.design.iglooTween
import com.igloo.blindpenguincoder.core.design.overMedia
import com.igloo.blindpenguincoder.core.design.recessedPrimary
import com.igloo.blindpenguincoder.core.design.recessedPrimaryContent
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.core.ui.IglooGlyph
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooPinnedError
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.ProgressTrack
import com.igloo.blindpenguincoder.core.ui.focusRing
import com.igloo.blindpenguincoder.core.ui.formatSpokenTime
import com.igloo.blindpenguincoder.core.ui.formatTimecode
import com.igloo.blindpenguincoder.core.ui.pinnedSideways
import com.igloo.blindpenguincoder.core.ui.progressFraction
import kotlinx.coroutines.delay

/**
 * The pieces every full-screen player shares (section 11.8): the root, the chrome frame, the
 * over-media transport button, the presentation-only seek strip, the error surface, and the
 * global key map. Each player fills the frame its own way; what they must not do is drift apart
 * on these.
 */

/**
 * An icon-only transport control on the over-media black ground (section 3.2); one cleared
 * TalkBack node whose label is also its action.
 *
 * [primary] is Play/Pause, the one control a player exists for: a larger `primary` circle, as the
 * web's players draw it, so the eye finds it among the seek and skip buttons. It is still a
 * `Primary` among peers, so it recedes while another control of its [PlayerTransportRow] holds
 * focus (section 6.1) — otherwise its solid glacier would outweigh the ring on the control the
 * remote is actually on.
 */
@Composable
internal fun TransportButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
) {
    val colors = IglooTheme.colors
    var focused by remember { mutableStateOf(false) }
    val recessed = primary && !focused && LocalTransportRowFocused.current
    // Toward black, the ground a player's chrome stands on in both themes, not toward the canvas.
    val fill = when {
        !primary -> OVER_MEDIA_CONTROL_FILL
        recessed -> colors.recessedPrimary(ground = Color.Black)
        else -> colors.primary
    }
    val tint = when {
        !primary -> Color.White
        recessed -> colors.recessedPrimaryContent(ground = Color.Black)
        else -> colors.primaryForeground
    }
    Box(
        modifier = modifier
            .size(if (primary) PRIMARY_TRANSPORT_SIZE.scaled() else IglooTheme.sizes.controlHeight)
            .focusRing(
                focused = focused,
                radius = IglooTheme.radius.pill,
                fill = fill,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = null,
                indication = null,
                onClick = onClick,
            )
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                onClick(label = label) {
                    onClick()
                    true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        IglooGlyph(
            icon = icon,
            tint = tint,
            size = if (primary) IglooTheme.icons.lg else IglooTheme.icons.md,
        )
    }
}

/** Play/Pause against the 52dp controls beside it: the web's 56 to 40, kept from shouting. */
private val PRIMARY_TRANSPORT_SIZE = 64.dp

/** Whether focus is somewhere in the transport row; the primary control recedes on a sibling. */
private val LocalTransportRowFocused = compositionLocalOf { false }

/**
 * The progress strip and timecodes: presentation plus one cleared, non-focusable summary node.
 * Seeking is done with Left/Right on the transport, so the bar itself carries no action, and it
 * has no live region — a timer narrating every tick is section 12 noise.
 */
@Composable
internal fun PlayerSeekBar(
    currentTimeSec: Double,
    durationSec: Double,
    seekTrackTag: String,
) {
    val colors = IglooTheme.colors
    val fraction = progressFraction(currentTimeSec, durationSec)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription =
                    "${formatSpokenTime(currentTimeSec)} of ${formatSpokenTime(durationSec)}"
            },
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        ProgressTrack(
            fraction = fraction,
            ground = OVER_MEDIA_TRACK,
            fill = colors.primary,
            modifier = Modifier.testTag(seekTrackTag),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IglooText(
                text = formatTimecode(currentTimeSec),
                style = IglooTheme.typography.label.overMedia(true),
                color = Color.White,
            )
            IglooText(
                text = formatTimecode(durationSec),
                style = IglooTheme.typography.label.overMedia(true),
                color = OVER_MEDIA_TERTIARY,
            )
        }
    }
}

/**
 * The chrome's top bar: the scrim that keeps white legible over media, the Back button, and the
 * media's title over an optional [subtitle]. Left/right/up are pinned — Back is the row's only
 * control and the top of the vertical route — while [downRequester] is the screen's, because
 * what sits under Back differs (the transport, a reading stop, or a progress-retry action).
 */
@Composable
internal fun PlayerTopBar(
    title: String,
    backRequester: FocusRequester,
    downRequester: FocusRequester,
    backTag: String,
    onBack: () -> Unit,
    onFocused: () -> Unit = {},
    closeLabel: String = "Close player",
    subtitle: String? = null,
    /** At the bar's far end, beside the title: a watch room's presence badge. */
    titleAccessory: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .playerTopScrim()
            .iglooSafeArea(),
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IglooButton(
            text = "Back",
            icon = IglooIcons.ArrowBack,
            onClick = onBack,
            variant = IglooButtonVariant.Ghost,
            semanticLabel = closeLabel,
            overMedia = true,
            modifier = Modifier
                .focusRequester(backRequester)
                .onFocusChanged { if (it.isFocused) onFocused() }
                .pinnedSideways(down = downRequester)
                .testTag(backTag),
        )
        // With an accessory the title takes what is left and the accessory keeps its size.
        Column(modifier = if (titleAccessory != null) Modifier.weight(1f) else Modifier) {
            IglooText(
                text = title,
                style = IglooTheme.typography.titleMedium.overMedia(true),
                color = Color.White,
                maxLines = 1,
            )
            if (subtitle != null) {
                IglooText(
                    text = subtitle,
                    style = IglooTheme.typography.label.overMedia(true),
                    color = OVER_MEDIA_SECONDARY,
                    maxLines = 1,
                )
            }
        }
        titleAccessory?.invoke()
    }
}

/** The top bar's scrim: black at the edge, clear where the media shows through. */
private fun Modifier.playerTopScrim(): Modifier = background(
    Brush.verticalGradient(
        0f to Color.Black.copy(alpha = SCRIM_STRENGTH),
        1f to Color.Black.copy(alpha = 0f),
    ),
)

/** The transport block's scrim: the mirror of [playerTopScrim]. */
private fun Modifier.playerBottomScrim(): Modifier = background(
    Brush.verticalGradient(
        0f to Color.Black.copy(alpha = 0f),
        1f to Color.Black.copy(alpha = SCRIM_STRENGTH),
    ),
)

/** Every player's root: black, full-screen, the global key map, and its pane. */
internal fun Modifier.playerRoot(
    paneTitle: String,
    tag: String,
    onKey: (KeyEvent) -> Boolean,
): Modifier = this
    .fillMaxSize()
    .background(Color.Black)
    .onPreviewKeyEvent(onKey)
    .semantics {
        this.paneTitle = paneTitle
        isTraversalGroup = true
    }
    .testTag(tag)

/**
 * Every player's chrome: the [topBar], a weighted [middle] over the picture, and the [bottom]
 * block on its scrim inside the safe area. With [visible] the chrome fades rather than leaving
 * composition, so dismissal never detaches the focused control or reshuffles TalkBack traversal;
 * null keeps it always shown.
 */
@Composable
internal fun PlayerChromeFrame(
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    visible: Boolean? = null,
    middleModifier: Modifier = Modifier,
    middleAlignment: Alignment = Alignment.TopStart,
    bottomModifier: Modifier = Modifier,
    middle: @Composable BoxScope.() -> Unit,
    bottom: @Composable ColumnScope.() -> Unit,
) {
    val fade = if (visible != null) {
        // Under reduced motion iglooTween snaps.
        val alpha by animateFloatAsState(
            targetValue = if (visible) 1f else 0f,
            animationSpec = iglooTween(IglooMotion.STANDARD_MS),
            label = "playerChrome",
        )
        Modifier.graphicsLayer { this.alpha = alpha }
    } else {
        Modifier
    }
    Column(modifier = modifier.fillMaxSize().then(fade)) {
        topBar()
        // The full width, so a hold message's centring is the picture's, not the left edge's.
        Box(
            modifier = Modifier.weight(1f).fillMaxWidth().then(middleModifier),
            contentAlignment = middleAlignment,
            content = middle,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(bottomModifier)
                .playerBottomScrim()
                .iglooSafeArea(),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
            content = bottom,
        )
    }
}

/** What a video player says in the middle of the picture while it has nothing to show. */
@Composable
internal fun BoxScope.PlayerHoldMessage(text: String, tag: String) {
    IglooText(
        text = text,
        style = IglooTheme.typography.bodyLarge.overMedia(true),
        color = OVER_MEDIA_SECONDARY,
        modifier = Modifier
            .align(Alignment.Center)
            .testTag(tag),
    )
}

/** The centred row every player lays its transport controls out in. */
@Composable
internal fun PlayerTransportRow(content: @Composable RowScope.() -> Unit) {
    var rowHasFocus by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { rowHasFocus = it.hasFocus },
        horizontalArrangement = Arrangement.spacedBy(
            IglooTheme.spacing.lg,
            Alignment.CenterHorizontally,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalTransportRowFocused provides rowHasFocus) { content() }
    }
}

/**
 * Rewind, Play/Pause and Forward, the run of transport every player shares, tagged
 * `<tagPrefix>rewind`, `<tagPrefix>play_pause` and `<tagPrefix>forward`. Each wears
 * [transportFocus] toward [upRequester]; [isFirst] and [isLast] say whether the run's outer
 * edges are the row's.
 */
@Composable
internal fun SeekTransportButtons(
    tagPrefix: String,
    playing: Boolean,
    playPauseRequester: FocusRequester,
    upRequester: FocusRequester,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Double) -> Unit,
    isFirst: Boolean = true,
    isLast: Boolean = true,
    onFocused: () -> Unit = {},
) {
    TransportButton(
        icon = IglooIcons.Rewind,
        label = "Rewind 10 seconds",
        onClick = { onSeekBy(-SEEK_STEP_SEC) },
        modifier = Modifier
            .transportFocus(upRequester, isFirst = isFirst, onFocused = onFocused)
            .testTag("${tagPrefix}rewind"),
    )
    TransportButton(
        icon = if (playing) IglooIcons.Pause else IglooIcons.Play,
        label = if (playing) "Pause" else "Play",
        onClick = onTogglePlayPause,
        primary = true,
        modifier = Modifier
            .focusRequester(playPauseRequester)
            .transportFocus(upRequester, onFocused = onFocused)
            .testTag("${tagPrefix}play_pause"),
    )
    TransportButton(
        icon = IglooIcons.FastForward,
        label = "Forward 10 seconds",
        onClick = { onSeekBy(SEEK_STEP_SEC) },
        modifier = Modifier
            .transportFocus(upRequester, isLast = isLast, onFocused = onFocused)
            .testTag("${tagPrefix}forward"),
    )
}

/**
 * One transport control's focus edges. Every control pins down to Cancel and up to [up]; only
 * the row's outer edges cancel sideways, so a control further along the row stays one press
 * away.
 */
internal fun Modifier.transportFocus(
    up: FocusRequester,
    isFirst: Boolean = false,
    isLast: Boolean = false,
    onFocused: () -> Unit = {},
): Modifier = this
    .onFocusChanged { if (it.isFocused) onFocused() }
    .focusProperties {
        if (isFirst) left = FocusRequester.Cancel
        if (isLast) right = FocusRequester.Cancel
        this.up = up
        down = FocusRequester.Cancel
    }

/**
 * The global key map (section 11.8). While the chrome is hidden every handled key is swallowed
 * — the invisible focused control must not activate — and reveals the chrome; media transport
 * keys act regardless of chrome state. Everything else falls through to the focused control.
 *
 * [upNextFocused] is the one visible control the hidden chrome leaves standing: the Up Next card.
 * With it focused, Center falls through to the card instead of toggling playback, Left and Right
 * are pinned (the card is not a place to seek from), and Up and Down reveal the chrome as usual.
 */
internal fun handlePlayerKey(
    event: KeyEvent,
    chromeVisible: Boolean,
    controlsDisabled: Boolean,
    showChrome: () -> Unit,
    play: () -> Unit,
    pause: () -> Unit,
    togglePlayPause: () -> Unit,
    seekBy: (Double) -> Unit,
    focusPlayPause: () -> Unit,
    upNextFocused: Boolean = false,
): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    val mediaAction: (() -> Unit)? = when (event.key) {
        Key.MediaPlayPause -> togglePlayPause
        Key.MediaPlay -> play
        Key.MediaPause -> pause
        Key.MediaRewind, Key.MediaSkipBackward -> { { seekBy(-SEEK_STEP_SEC) } }
        Key.MediaFastForward, Key.MediaSkipForward -> { { seekBy(SEEK_STEP_SEC) } }
        else -> null
    }
    // Swallowed without acting: a transport key that fell through here would reach the active
    // MediaSession and drive playback underneath the modal or error surface. D-pad and Enter
    // still fall through to the modal's focused control.
    if (controlsDisabled) return mediaAction != null
    val action = mediaAction ?: if (chromeVisible) {
        null
    } else if (upNextFocused) {
        when (event.key) {
            Key.DirectionLeft, Key.DirectionRight -> return true
            Key.DirectionUp, Key.DirectionDown -> focusPlayPause
            else -> return false
        }
    } else {
        when (event.key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> togglePlayPause
            Key.DirectionLeft -> { { seekBy(-SEEK_STEP_SEC) } }
            Key.DirectionRight -> { { seekBy(SEEK_STEP_SEC) } }
            Key.DirectionUp, Key.DirectionDown -> focusPlayPause
            else -> return false
        }
    }
    if (action != null) {
        // Revealed first so Up and Down focus into chrome that is showing; for the rest the
        // order is the same frame either way.
        showChrome()
        action()
        return true
    }

    // Chrome visible: the key falls through to the focused control, but still counts as
    // interaction so the auto-hide clock restarts.
    showChrome()
    return false
}

/**
 * A terminal playback failure. The action is Retry, except for a revoked session: that cannot
 * be retried into working — the host is already revalidating — so Close is the only honest
 * action it has. [mediaNoun] names what failed in the fallback sentence and the Retry label.
 */
@Composable
internal fun PlayerFailureSurface(
    message: String?,
    unauthorized: Boolean,
    mediaNoun: String,
    actionRequester: FocusRequester,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    IglooPinnedError(
        message = message ?: "The $mediaNoun could not be played.",
        actionText = if (unauthorized) "Close" else "Retry",
        actionSemanticLabel = if (unauthorized) "Close player" else "Retry playing $mediaNoun",
        actionRequester = actionRequester,
        onAction = if (unauthorized) onClose else onRetry,
    )
}

/** The Activity behind a composition's context; every player's ON_STOP asks it about config changes. */
internal tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

/**
 * The chrome's visibility and its auto-hide clock (section 11.8): the chrome may rest hidden
 * only over a moving picture, so it hides after [CHROME_HIDE_MS] without an interaction while
 * the screen says it can, and surfaces whenever the screen says it must.
 */
@Stable
internal class ChromeAutoHide {
    var visible by mutableStateOf(true)

    /** Bumped by any key press or chrome focus move; each bump restarts the clock. */
    var interactions by mutableIntStateOf(0)
        private set

    fun interact() {
        interactions++
    }

    fun show() {
        visible = true
        interact()
    }
}

@Composable
internal fun rememberChromeAutoHide(canHide: Boolean, mustShow: Boolean): ChromeAutoHide {
    val chrome = remember { ChromeAutoHide() }
    LaunchedEffect(mustShow) { if (mustShow) chrome.visible = true }
    LaunchedEffect(chrome.visible, chrome.interactions, canHide) {
        if (chrome.visible && canHide) {
            delay(CHROME_HIDE_MS)
            chrome.visible = false
        }
    }
    return chrome
}

internal const val SEEK_STEP_SEC = 10.0
internal const val CHROME_HIDE_MS = 4_000L
internal const val SCRIM_STRENGTH = 0.70f
