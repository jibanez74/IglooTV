package com.igloo.blindpenguincoder.feature.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.core.ui.IglooInlineError
import com.igloo.blindpenguincoder.core.ui.IglooNotice
import com.igloo.blindpenguincoder.core.ui.IglooQrCode
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.focusRing
import com.igloo.blindpenguincoder.core.ui.rememberSpokenAccessibilityEnabled

@Composable
fun QuickConnectScreen(
    viewModel: QuickConnectViewModel,
    serverOrigin: String,
    restoreError: AppError?,
    canCancel: Boolean,
    onRetryRestore: () -> Unit,
    onSwitchToPassword: () -> Unit,
    onLeave: () -> Unit,
    notice: String? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LifecycleStartEffect(Unit) {
        viewModel.start()
        onStopOrDispose { viewModel.stop() }
    }

    QuickConnectContent(
        phase = state.phase,
        serverOrigin = serverOrigin,
        restoreError = restoreError,
        canCancel = canCancel,
        onRetryRestore = onRetryRestore,
        onRetryPairing = viewModel::retry,
        onSwitchToPassword = onSwitchToPassword,
        onLeave = onLeave,
        notice = notice,
    )
}

/** Without its view model, so the §11.1.3 vertical budget can be measured at a fixed phase. */
@Composable
internal fun QuickConnectContent(
    phase: QuickConnectPhase,
    serverOrigin: String,
    restoreError: AppError?,
    canCancel: Boolean,
    onRetryRestore: () -> Unit,
    onRetryPairing: () -> Unit,
    onSwitchToPassword: () -> Unit,
    onLeave: () -> Unit,
    notice: String? = null,
    spokenAccessibilityEnabled: Boolean = rememberSpokenAccessibilityEnabled(),
) {
    val switchFocus = remember { FocusRequester() }
    val changeServerFocus = remember { FocusRequester() }
    val lastCharacterFocus = remember { FocusRequester() }
    val arrival = rememberAuthArrival(spokenAccessibilityEnabled)
    var retries by remember { mutableIntStateOf(0) }
    val approvalUrl = remember(serverOrigin) { buildQuickConnectApprovalUrl(serverOrigin) }

    AuthSurface(
        title = "Sign in to Igloo",
        subtitle = serverOrigin,
        arrival = arrival,
        canvas = AuthCanvas.Stacked,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.xl),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
            ) {
                RestoreErrorRetry(restoreError, onRetryRestore)
                if (phase is QuickConnectPhase.Failed) {
                    IglooInlineError(
                        message = phase.message,
                        actionText = "Try again",
                        actionSemanticLabel = "Request a new pairing code",
                        // The press takes this button away with the focus on it.
                        onAction = {
                            arrival.withdrawHeadline()
                            retries++
                            onRetryPairing()
                        },
                    )
                }
                if (notice != null) {
                    IglooNotice(text = notice)
                }
                PairingCode(
                    phase = phase,
                    arrival = arrival,
                    leftBoundaryFocus = arrival.headline.takeIf { arrival.headlineIsStop },
                    rightBoundaryFocus = switchFocus,
                    lastCharacterFocus = lastCharacterFocus,
                )
                IglooText(
                    text = "Scan the QR code to open Account settings. Sign in through your " +
                        "browser if asked, then enter the six-character TV code.",
                    style = IglooTheme.typography.bodyMedium,
                    color = IglooTheme.colors.mutedForeground,
                )
            }
            ApprovalDestination(
                approvalUrl = approvalUrl,
                modifier = Modifier.width(IglooTheme.layout.wideCardWidth),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
        ) {
            IglooButton(
                text = "Use email & password instead",
                onClick = onSwitchToPassword,
                variant = IglooButtonVariant.Ghost,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(switchFocus)
                    .focusProperties {
                        if (spokenAccessibilityEnabled && phase is QuickConnectPhase.CodeReady) {
                            left = lastCharacterFocus
                            up = lastCharacterFocus
                            previous = lastCharacterFocus
                            down = changeServerFocus
                            next = changeServerFocus
                        }
                        right = changeServerFocus
                    },
                semanticLabel = "Use email and password instead",
            )
            IglooButton(
                text = leaveActionText(canCancel),
                onClick = onLeave,
                variant = IglooButtonVariant.Ghost,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(changeServerFocus)
                    .focusProperties {
                        left = switchFocus
                        if (spokenAccessibilityEnabled && phase is QuickConnectPhase.CodeReady) {
                            up = switchFocus
                            previous = switchFocus
                            right = FocusRequester.Cancel
                            down = FocusRequester.Cancel
                            next = FocusRequester.Cancel
                        }
                    },
                semanticLabel = leaveActionSemanticLabel(canCancel),
            )
        }
    }

    // Keyed on whether the code characters exist, not on the phase: re-firing on a phase flip
    // with spoken accessibility off would drag the user off their button mid-approval.
    val accessibleCodeShown = spokenAccessibilityEnabled && phase is QuickConnectPhase.CodeReady
    LaunchedEffect(arrival, accessibleCodeShown, retries, restoreError != null) {
        if (!accessibleCodeShown) arrival.land(switchFocus)
    }
}

@Composable
private fun ApprovalDestination(
    approvalUrl: String,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        IglooQrCode(
            value = approvalUrl,
            modifier = Modifier.size(216.dp.scaled()),
        )
        IglooText(
            text = "Approval URL",
            style = IglooTheme.typography.label,
            color = colors.cardForeground,
            modifier = Modifier.fillMaxWidth(),
        )
        IglooText(
            text = wrapApprovalUrlForDisplay(approvalUrl),
            style = IglooTheme.typography.bodyMedium,
            color = colors.mutedForeground,
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics { text = AnnotatedString(approvalUrl) },
        )
    }
}

@Composable
internal fun PairingCode(
    phase: QuickConnectPhase,
    arrival: AuthArrival,
    leftBoundaryFocus: FocusRequester? = null,
    rightBoundaryFocus: FocusRequester? = null,
    lastCharacterFocus: FocusRequester? = null,
) {
    val colors = IglooTheme.colors
    val spokenAccessibilityEnabled = arrival.spokenAccessibilityEnabled
    var hasPresentedAccessibleCode by remember { mutableStateOf(false) }

    LaunchedEffect(spokenAccessibilityEnabled) {
        if (!spokenAccessibilityEnabled) {
            hasPresentedAccessibleCode = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 110.dp.scaled())
            .clip(RoundedCornerShape(IglooTheme.radius.lg))
            .background(colors.muted),
        contentAlignment = Alignment.Center,
    ) {
        when (phase) {
            is QuickConnectPhase.CodeReady -> if (spokenAccessibilityEnabled) {
                AccessiblePairingCode(
                    code = phase.code,
                    arrival = arrival,
                    isReplacement = hasPresentedAccessibleCode,
                    onPresented = { hasPresentedAccessibleCode = true },
                    leftBoundaryFocus = leftBoundaryFocus,
                    rightBoundaryFocus = rightBoundaryFocus,
                    lastCharacterFocus = lastCharacterFocus,
                )
            } else {
                IglooText(
                    text = phase.code,
                    style = IglooTheme.typography.displayCode,
                    color = colors.cardForeground,
                    modifier = Modifier.semantics {
                        contentDescription =
                            "Pairing code: " + phase.code.toCharArray().joinToString(" ")
                        liveRegion = LiveRegionMode.Polite
                    },
                )
            }
            QuickConnectPhase.SigningIn -> IglooText(
                text = "Signing you in…",
                style = IglooTheme.typography.titleLarge,
                color = colors.cardForeground,
                modifier = Modifier.semantics {
                    contentDescription = "Code approved. Signing you in."
                    liveRegion = LiveRegionMode.Polite
                },
            )
            else -> IglooText(
                text = "· · · · · ·",
                style = IglooTheme.typography.displayCode,
                color = colors.mutedForeground,
                modifier = Modifier.semantics {
                    contentDescription = "Requesting pairing code"
                },
            )
        }
    }
}

@Composable
private fun AccessiblePairingCode(
    code: String,
    arrival: AuthArrival,
    isReplacement: Boolean,
    onPresented: () -> Unit,
    leftBoundaryFocus: FocusRequester?,
    rightBoundaryFocus: FocusRequester?,
    lastCharacterFocus: FocusRequester?,
) {
    val colors = IglooTheme.colors
    val focusManager = LocalFocusManager.current
    // From the style: IglooTypography scales letterSpacing, so a copy would lose tracking parity.
    val characterSpacing = with(LocalDensity.current) {
        IglooTheme.typography.displayCode.letterSpacing.toDp()
    }
    val focusRequesters = remember(code.length, lastCharacterFocus) {
        List(code.length) { index ->
            if (index == code.lastIndex && lastCharacterFocus != null) lastCharacterFocus
            else FocusRequester()
        }
    }
    var firstCharacterDescription by remember { mutableStateOf<String?>(null) }
    var arrivalFocusReceived by remember { mutableStateOf(false) }
    var focusedIndex by remember(code.length) { mutableStateOf<Int?>(null) }

    LaunchedEffect(code) {
        if (code.isEmpty()) return@LaunchedEffect
        val firstCharacter = pairingCharacterDescription(code, 0)
        onPresented()
        // Re-anchoring on every rotation is deliberate (PairingCodeAccessibilityTest): the code
        // being read has just stopped being valid.
        firstCharacterDescription = if (isReplacement) {
            "Pairing code changed. Focus moved to the first character. $firstCharacter"
        } else {
            "Pairing code ready. Focus moved to the first character. " +
                "Use Right or Down to move forward, Left or Up to move back. $firstCharacter"
        }
        arrivalFocusReceived = false

        arrival.withdrawHeadline()
        withFrameNanos { }
        focusManager.clearFocus(force = true)
        // VoiceView needs the character in Compose's accessibility snapshot before it can
        // follow input focus. A single frame can leave its cursor on the whole window.
        arrival.land(focusRequesters.first())
    }

    Row(
        modifier = Modifier
            .testTag("pairing_code_group")
            .semantics { isTraversalGroup = true },
        horizontalArrangement = Arrangement.spacedBy(characterSpacing),
    ) {
        code.forEachIndexed { index, character ->
            IglooText(
                text = character.toString(),
                style = IglooTheme.typography.displayCode.copy(letterSpacing = 0.sp),
                color = colors.cardForeground,
                modifier = Modifier
                    .focusRequester(focusRequesters[index])
                    .onFocusChanged { focusState ->
                        // By index rather than a flag: stepping between two characters unfocuses
                        // and focuses in either order, which must not read as leaving the group.
                        if (focusState.isFocused) {
                            focusedIndex = index
                        } else if (focusedIndex == index) {
                            focusedIndex = null
                        }
                        if (index != 0) return@onFocusChanged
                        if (focusState.isFocused) {
                            arrivalFocusReceived = true
                        } else if (arrivalFocusReceived) {
                            firstCharacterDescription = null
                            arrivalFocusReceived = false
                        }
                    }
                    .focusRing(
                        focused = focusedIndex == index,
                        radius = IglooTheme.radius.md,
                    )
                    .padding(IglooTheme.spacing.xs)
                    .focusProperties {
                        val before = focusRequesters.getOrNull(index - 1)
                            ?: leftBoundaryFocus ?: FocusRequester.Cancel
                        val after = focusRequesters.getOrNull(index + 1)
                            ?: rightBoundaryFocus ?: FocusRequester.Cancel
                        left = before
                        up = before
                        previous = before
                        right = after
                        down = after
                        next = after
                    }
                    .focusable()
                    .testTag("pairing_code_character_$index")
                    .semantics {
                        contentDescription = if (index == 0) {
                            firstCharacterDescription ?: pairingCharacterDescription(code, index)
                        } else {
                            pairingCharacterDescription(code, index)
                        }
                        traversalIndex = index.toFloat()
                    },
            )
        }
    }
}

/** Positions distinguish repeated characters; spelling words distinguish similar letter sounds. */
internal fun pairingCharacterDescription(code: String, index: Int): String {
    val character = code[index].uppercaseChar()
    val value = when (character) {
        in 'A'..'Z' -> "Letter $character, as in ${PAIRING_LETTER_WORDS[character - 'A']}."
        in '0'..'9' -> "Digit ${PAIRING_DIGIT_WORDS[character - '0']}."
        else -> "$character."
    }
    return "Character ${index + 1} of ${code.length}. $value"
}

private val PAIRING_LETTER_WORDS = listOf(
    "Alpha", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot", "Golf", "Hotel", "India",
    "Juliett", "Kilo", "Lima", "Mike", "November", "Oscar", "Papa", "Quebec", "Romeo",
    "Sierra", "Tango", "Uniform", "Victor", "Whiskey", "X-ray", "Yankee", "Zulu",
)
private val PAIRING_DIGIT_WORDS = listOf(
    "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
)
