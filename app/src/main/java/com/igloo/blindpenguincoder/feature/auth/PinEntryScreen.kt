package com.igloo.blindpenguincoder.feature.auth

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.igloo.blindpenguincoder.core.design.IglooMotion
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.focusFill
import com.igloo.blindpenguincoder.core.design.iglooTween
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.ui.ANNOUNCED_FOCUS_WAIT_MS
import com.igloo.blindpenguincoder.core.ui.IglooAvatar
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.core.ui.IglooGlyph
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.focusRing
import com.igloo.blindpenguincoder.core.ui.iglooSurface
import com.igloo.blindpenguincoder.core.ui.rememberSpokenAccessibilityEnabled
import com.igloo.blindpenguincoder.core.ui.requestFocusAnnounced
import com.igloo.blindpenguincoder.data.model.ProfileSummary
import com.igloo.blindpenguincoder.feature.shared.readingStopRing
import com.igloo.blindpenguincoder.images.serverImageUrl
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/** Entered digits never appear on screen or in the accessibility tree. */
@Composable
fun PinEntryScreen(
    viewModel: PinEntryViewModel,
    state: AppAuthState.NeedsPin,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // The gate sits below the picker, so without this Back closes the Activity. Left enabled while
    // verifying: a request in flight is exactly when someone wants out.
    BackHandler(onBack = viewModel::back)

    PinEntryContent(
        profile = state.profile,
        serverOrigin = state.serverAddress.origin,
        uiState = uiState,
        onDigit = viewModel::append,
        onDelete = viewModel::delete,
        onClear = viewModel::clear,
        onBack = viewModel::back,
    )
}

/** Without its view model, so the §11.1.2 budget and the spoken path can be tested at a fixed state. */
@Composable
internal fun PinEntryContent(
    profile: ProfileSummary,
    serverOrigin: String,
    uiState: PinEntryUiState,
    onDigit: (Char) -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    spokenAccessibilityEnabled: Boolean = rememberSpokenAccessibilityEnabled(),
) {
    val keyFocus = remember { List(KEYPAD.size) { FocusRequester() } }
    val backFocus = remember { FocusRequester() }
    val identityFocus = remember { FocusRequester() }
    val statusFocus = remember { FocusRequester() }
    var lastKey by remember { mutableIntStateOf(0) }
    var identityStop by remember { mutableStateOf(false) }
    var identityFocused by remember { mutableStateOf(false) }
    var statusFocused by remember { mutableStateOf(false) }
    // TalkBack reads a live region as it appears and again as focus comes or goes (§6.3), so the
    // progress is quiet at the state the screen opened on, or the one its stop was last focused
    // at, until that state changes.
    var heard by remember { mutableStateOf<PinEntryUiState?>(uiState) }
    val currentState by rememberUpdatedState(uiState)
    LaunchedEffect(uiState) { if (uiState != heard) heard = null }
    val title = "Enter ${profile.name}'s PIN"
    // The ring's inset is there before the stop is, so its joining moves nothing.
    val identityInset = if (spokenAccessibilityEnabled) {
        Modifier.padding(IglooTheme.spacing.md)
    } else {
        Modifier
    }

    AuthSurface(
        title = title,
        subtitle = serverOrigin,
        // Focus opens on a key, so the pane title is what says whose PIN this is (§12).
        // The keys sit on the canvas, so a hardware digit lands whichever control holds focus.
        modifier = Modifier.semantics { paneTitle = title }.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val typed = event.utf16CodePoint.toChar()
            when {
                typed.isDigit() -> {
                    onDigit(typed)
                    true
                }
                event.key == Key.Delete || event.key == Key.Backspace -> {
                    onDelete()
                    true
                }
                else -> false
            }
        },
        mark = { PinProfileMark(profile = profile, serverOrigin = serverOrigin) },
        headlineModifier = if (identityStop) {
            Modifier
                .testTag("pin_identity")
                .pinReadingStop(identityFocus, identityFocused, { identityFocused = it }) {
                    right = keyFocus[lastKey]
                }
                .clearAndSetSemantics {
                    contentDescription = "$title. $serverOrigin"
                    heading()
                }
        } else {
            Modifier
        }.then(identityInset),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
        ) {
            PinStatus(
                uiState = uiState,
                live = uiState != heard,
                modifier = if (spokenAccessibilityEnabled) {
                    Modifier.pinReadingStop(
                        requester = statusFocus,
                        focused = statusFocused,
                        onFocusChanged = {
                            statusFocused = it
                            if (it) heard = currentState
                        },
                    ) {
                        if (identityStop) left = identityFocus
                        down = keyFocus[lastKey]
                    }
                } else {
                    Modifier
                },
            )
            // Intrinsic, so the footer takes the pad's width and never the column's.
            Column(
                modifier = Modifier.width(IntrinsicSize.Max),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
            ) {
                Keypad(
                    enteredCount = uiState.enteredCount,
                    isVerifying = uiState.isVerifying,
                    onKey = { key ->
                        when (key) {
                            is PadKey.Digit -> onDigit(key.digit)
                            PadKey.Delete -> onDelete()
                            PadKey.Clear -> onClear()
                        }
                    },
                    keyFocus = keyFocus,
                    onKeyFocused = { lastKey = it },
                    up = if (spokenAccessibilityEnabled) statusFocus else FocusRequester.Cancel,
                    left = if (identityStop) identityFocus else FocusRequester.Cancel,
                    down = backFocus,
                )
                IglooButton(
                    text = "Back to profiles",
                    onClick = onBack,
                    variant = IglooButtonVariant.Ghost,
                    actionLabel = "go back to the profiles",
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(backFocus)
                        .focusProperties {
                            left = if (identityStop) identityFocus else FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            up = keyFocus[lastKey]
                            down = FocusRequester.Cancel
                        },
                )
            }
        }
    }

    LaunchedEffect(spokenAccessibilityEnabled) {
        identityStop = false
        keyFocus[lastKey].requestFocusAnnounced(spokenAccessibilityEnabled)
        if (spokenAccessibilityEnabled) {
            // TalkBack for TV answers a window's first focus by sending its own to the first
            // target in the tree, which the heading would be: it joins once that has passed.
            delay(ANNOUNCED_FOCUS_WAIT_MS)
            identityStop = true
        }
    }
}

/**
 * §12's reading stop, with its own edges: a screen reader's cursor can land on any labelled node,
 * and one that cannot take focus leaves Select pressing the key the cursor has just left. No
 * resting hairline, so the canvas stays bare until focus arrives.
 */
@Composable
private fun Modifier.pinReadingStop(
    requester: FocusRequester,
    focused: Boolean,
    onFocusChanged: (Boolean) -> Unit,
    edges: FocusProperties.() -> Unit,
): Modifier =
    readingStopRing(focused, IglooTheme.radius.xl, overMedia = false, restBorder = false)
        .focusRequester(requester)
        .focusProperties {
            left = FocusRequester.Cancel
            right = FocusRequester.Cancel
            up = FocusRequester.Cancel
            down = FocusRequester.Cancel
            edges()
        }
        .onFocusChanged { onFocusChanged(it.isFocused) }
        .focusable()

/** The profile's own face, so the screen says whose PIN before anyone reads the heading. */
@Composable
private fun PinProfileMark(profile: ProfileSummary, serverOrigin: String) {
    val colors = IglooTheme.colors
    Box(modifier = Modifier.clearAndSetSemantics { }) {
        IglooAvatar(
            name = profile.name,
            avatarUrl = serverImageUrl(serverOrigin, profile.avatarUrl),
            size = IglooTheme.sizes.avatar,
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = IglooTheme.spacing.xs, y = IglooTheme.spacing.xs)
                .size(36.dp.scaled())
                // Opaque under the §3.1 badge pair, or the avatar shows through the tint.
                .background(colors.background, CircleShape)
                .iglooSurface(
                    radius = IglooTheme.radius.pill,
                    fill = colors.aurora.copy(alpha = 0.16f),
                    border = colors.aurora.copy(alpha = 0.48f),
                ),
            contentAlignment = Alignment.Center,
        ) {
            IglooGlyph(icon = IglooIcons.Lock, tint = colors.aurora)
        }
    }
}

/**
 * The dots and the line under them are one node: the count is useful, the digits are not for
 * sharing. The line's height is reserved, so a rejection never moves the key under focus.
 */
@Composable
private fun PinStatus(
    uiState: PinEntryUiState,
    live: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    val progress = "PIN, ${uiState.enteredCount} of $PIN_LENGTH digits entered"
    val description = when {
        uiState.isVerifying -> "Checking PIN"
        uiState.error != null -> "${uiState.error} $progress"
        else -> progress
    }

    val shake = remember { Animatable(1f) }
    val shakeAmplitude = 10.dp.scaled()
    val shakeSpec = iglooTween<Float>(IglooMotion.PAGE_MS)
    var shaken by remember { mutableIntStateOf(uiState.rejections) }
    LaunchedEffect(uiState.rejections) {
        if (uiState.rejections == shaken) return@LaunchedEffect
        shaken = uiState.rejections
        shake.snapTo(0f)
        shake.animateTo(1f, shakeSpec)
    }

    Column(
        modifier = modifier
            .testTag("pin_status")
            .widthIn(max = 320.dp.scaled())
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = description
                if (live) {
                    liveRegion = if (uiState.error != null) {
                        LiveRegionMode.Assertive
                    } else {
                        LiveRegionMode.Polite
                    }
                }
            }
            .padding(horizontal = IglooTheme.spacing.md, vertical = IglooTheme.spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        Row(
            modifier = Modifier.graphicsLayer {
                // One damped swing per rejection; under reduced motion the tween snaps to rest.
                val t = shake.value
                translationX = shakeAmplitude.toPx() * (1f - t) * sin(t * SHAKE_SWINGS * 2f * PI.toFloat())
            },
            horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
        ) {
            repeat(PIN_LENGTH) { index ->
                PinDot(filled = index < uiState.enteredCount, rejected = uiState.error != null)
            }
        }
        IglooText(
            text = when {
                uiState.isVerifying -> "Checking…"
                else -> uiState.error.orEmpty()
            },
            style = IglooTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center),
            color = if (uiState.error != null) colors.destructive else colors.mutedForeground,
            modifier = Modifier.fillMaxWidth(),
            overflow = TextOverflow.Visible,
        )
    }
}

@Composable
private fun PinDot(filled: Boolean, rejected: Boolean) {
    val colors = IglooTheme.colors
    val fill = animateFloatAsState(
        targetValue = if (filled) 1f else 0f,
        animationSpec = iglooTween(IglooMotion.MICRO_MS),
        label = "pinDotFill",
    )
    val ring = if (rejected) colors.destructive else colors.mutedForeground
    val strokeWidth = 2.dp.scaled()
    Box(
        modifier = Modifier
            .size(18.dp.scaled())
            .drawBehind {
                // Read here so a digit landing invalidates draw only.
                val t = fill.value
                val stroke = strokeWidth.toPx()
                if (t < 1f) {
                    drawCircle(
                        color = ring,
                        radius = (size.minDimension - stroke) / 2f,
                        style = Stroke(stroke),
                    )
                }
                if (t > 0f) drawCircle(color = colors.foreground, radius = size.minDimension / 2f * t)
            },
    )
}

/** Every edge is named: a full grid, so no direction depends on what a search finds. */
@Composable
private fun Keypad(
    enteredCount: Int,
    isVerifying: Boolean,
    onKey: (PadKey) -> Unit,
    keyFocus: List<FocusRequester>,
    onKeyFocused: (Int) -> Unit,
    up: FocusRequester,
    left: FocusRequester,
    down: FocusRequester,
) {
    val gap = PIN_KEY_GAP.scaled()
    val lastRow = KEYPAD.size / KEYPAD_COLUMNS - 1

    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        KEYPAD.chunked(KEYPAD_COLUMNS).forEachIndexed { row, keys ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                keys.forEachIndexed { column, key ->
                    val index = row * KEYPAD_COLUMNS + column
                    val edits = key !is PadKey.Digit
                    PinKey(
                        key = key,
                        // Inert, never unfocusable: a key that dropped out of focus mid-verify
                        // took the ring off the screen with it.
                        inert = isVerifying || (edits && enteredCount == 0),
                        dimmed = edits && enteredCount == 0,
                        onClick = { onKey(key) },
                        modifier = Modifier
                            .focusRequester(keyFocus[index])
                            .onFocusChanged { if (it.isFocused) onKeyFocused(index) }
                            .focusProperties {
                                this.left = if (column == 0) left else keyFocus[index - 1]
                                right = if (column == KEYPAD_COLUMNS - 1) {
                                    FocusRequester.Cancel
                                } else {
                                    keyFocus[index + 1]
                                }
                                this.up = if (row == 0) up else keyFocus[index - KEYPAD_COLUMNS]
                                this.down = if (row == lastRow) down else keyFocus[index + KEYPAD_COLUMNS]
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun PinKey(
    key: PadKey,
    inert: Boolean,
    dimmed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    var focused by remember { mutableStateOf(false) }
    val content = if (dimmed) colors.mutedForeground else colors.foreground
    val size = PIN_KEY_SIZE.scaled()

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = size, minHeight = size)
            .focusRing(
                focused = focused,
                radius = IglooTheme.radius.pill,
                fill = if (focused) colors.focusFill() else colors.muted.copy(alpha = 0.5f),
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = key.label
                role = Role.Button
                if (inert) disabled()
                onClick(label = key.action, action = null)
            },
        contentAlignment = Alignment.Center,
    ) {
        when (key) {
            is PadKey.Digit -> IglooText(
                text = key.label,
                style = IglooTheme.typography.titleMedium,
                color = content,
                maxLines = 1,
            )
            PadKey.Delete -> IglooGlyph(icon = IglooIcons.Backspace, tint = content)
            PadKey.Clear -> IglooText(
                text = "Clear",
                style = IglooTheme.typography.label,
                color = content,
                maxLines = 1,
            )
        }
    }
}

/** [action] completes TalkBack's "Press select to …". */
private sealed interface PadKey {
    val label: String
    val action: String

    data class Digit(val digit: Char) : PadKey {
        override val label: String get() = digit.toString()
        override val action: String get() = "enter $digit"
    }

    data object Delete : PadKey {
        override val label = "Delete last digit"
        override val action = "delete the last digit"
    }

    data object Clear : PadKey {
        override val label = "Clear PIN"
        override val action = "clear the PIN"
    }
}

private const val KEYPAD_COLUMNS = 3
private val KEYPAD: List<PadKey> =
    "123456789".map(PadKey::Digit) + listOf(PadKey.Delete, PadKey.Digit('0'), PadKey.Clear)

/** Four rows of these, the status above and the footer below fit 486dp at `UiScale.Large`. */
private val PIN_KEY_SIZE = 60.dp
private val PIN_KEY_GAP = 12.dp

private const val SHAKE_SWINGS = 3f
