package com.igloo.blindpenguincoder.feature.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.igloo.blindpenguincoder.core.design.IglooMotion
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.focusFill
import com.igloo.blindpenguincoder.core.design.iglooTween
import com.igloo.blindpenguincoder.core.navigation.IglooDestination
import com.igloo.blindpenguincoder.core.ui.IglooAvatar
import com.igloo.blindpenguincoder.core.ui.IglooBrandMark
import com.igloo.blindpenguincoder.core.ui.IglooGlyph
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.focusRing
import com.igloo.blindpenguincoder.data.model.AuthUser
import com.igloo.blindpenguincoder.images.serverImageUrl
import kotlin.math.roundToInt

/** TalkBack for TV moves by geometry, so collapsed it sees only the current row (§6.3). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NavigationRail(
    user: AuthUser,
    serverOrigin: String,
    expanded: Boolean,
    currentDestination: IglooDestination,
    contentStartRequester: FocusRequester,
    signOutRequester: FocusRequester,
    navigationRequesters: Map<IglooDestination, FocusRequester>,
    onDestinationSelected: (IglooDestination) -> Unit,
    onSwitchProfile: () -> Unit,
    onSignOut: () -> Unit,
    onRowFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    // Labels fade in paint only; the rows never leave composition (§7.2).
    val labelAlpha by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = iglooTween(IglooMotion.MICRO_MS),
        label = "railLabelAlpha",
    )
    val labelFade = Modifier.graphicsLayer { alpha = labelAlpha }
    // Hand-wired: the first card sits closer below the last destination than the footer does.
    val switchProfileFocus = remember { FocusRequester() }
    val destinations = IglooDestination.entries
    val reveal = remember { destinations.associateWith { BringIntoViewRequester() } }
    LaunchedEffect(expanded, currentDestination) {
        if (!expanded) reveal.getValue(currentDestination).bringIntoView()
    }

    Column(
        modifier = modifier
            .semantics { isTraversalGroup = true }
            // §8.1: the pane bleeds under the rail, so the resting ground is a scrim. The opaque
            // expanded fill rides `labelAlpha` so fill and labels never disagree.
            .drawWithCache {
                val gradient = Brush.horizontalGradient(
                    0f to colors.sidebar.copy(alpha = 0.90f),
                    1f to colors.sidebar.copy(alpha = 0f),
                )
                onDrawBehind {
                    drawRect(gradient)
                    if (labelAlpha > 0f) drawRect(colors.sidebar, alpha = labelAlpha)
                }
            }
            .padding(
                start = IglooTheme.layout.safeAreaHorizontal,
                end = IglooTheme.spacing.lg,
                top = IglooTheme.layout.safeAreaVertical,
                bottom = IglooTheme.layout.safeAreaVertical,
            ),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
    ) {
        // Collapsed, the lockup's text is alpha 0 yet would still be announced.
        Row(
            modifier = Modifier.clearAndSetSemantics { },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
        ) {
            IglooBrandMark()
            Column(modifier = labelFade) {
                RailLabel(text = "Igloo", style = IglooTheme.typography.titleMedium, color = colors.foreground)
                RailLabel(text = "TV", style = IglooTheme.typography.label, color = colors.mutedForeground)
            }
        }

        // The TV default bring-into-view parks the focused row 30% down this overflowing column,
        // scrolling the resting rail; LocalBringIntoViewSpec is the only (experimental) hook.
        val destinationGap = IglooTheme.spacing.sm
        val destinationGapPx = with(LocalDensity.current) { destinationGap.toPx() }
        val destinationScrollState = rememberScrollState()
        val destinationScroll = remember(destinationScrollState, destinationGapPx) {
            NeighbourRevealingScroll(destinationScrollState, destinationGapPx)
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides destinationScroll) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(destinationScrollState),
                verticalArrangement = Arrangement.spacedBy(destinationGap),
            ) {
                destinations.forEachIndexed { index, destination ->
                    val selected = destination == currentDestination
                    // Library group boundaries (§11.2).
                    val opensGroup = index > 0 &&
                        destination.inLibrary != destinations[index - 1].inLibrary
                    RailRow(
                        icon = destination.icon,
                        label = destination.label,
                        selected = selected,
                        hiddenFromAccessibility = !expanded && !selected,
                        actionLabel = "Open ${destination.label}",
                        labelColor = if (selected) colors.sidebarPrimary else colors.foreground,
                        iconTint = { _ -> if (selected) colors.sidebarPrimary else colors.foreground },
                        fill = { focused ->
                            when {
                                // Composited: the glow's shadow showed through the translucent
                                // `primary @ 0.18` as a lighter band.
                                selected ->
                                    colors.primary.copy(alpha = 0.18f).compositeOver(colors.sidebar)
                                focused -> colors.focusFill(colors.sidebar)
                                else -> Color.Transparent
                            }
                        },
                        labelFade = labelFade,
                        contentStartRequester = contentStartRequester,
                        onFocused = onRowFocused,
                        gapAboveGroup = destinationGap.takeIf { opensGroup },
                        onClick = { onDestinationSelected(destination) },
                        modifier = Modifier
                            .bringIntoViewRequester(reveal.getValue(destination))
                            .focusRequester(navigationRequesters.getValue(destination))
                            .focusProperties {
                                up = destinations.getOrNull(index - 1)?.let(navigationRequesters::getValue)
                                    ?: FocusRequester.Cancel
                                down = destinations.getOrNull(index + 1)?.let(navigationRequesters::getValue)
                                    ?: switchProfileFocus
                            },
                    )
                }
            }
        }

        // One merged node: the bare name would otherwise be announced at alpha 0.
        Row(
            modifier = Modifier
                .padding(horizontal = IglooTheme.spacing.md)
                .clearAndSetSemantics {
                    contentDescription = "Signed in as ${user.name}"
                    if (!expanded) hideFromAccessibility()
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
        ) {
            IglooAvatar(
                name = user.name,
                avatarUrl = serverImageUrl(serverOrigin, user.avatar),
                size = IglooTheme.icons.lg,
                textStyle = IglooTheme.typography.label,
            )
            RailLabel(
                text = user.name,
                style = IglooTheme.typography.label,
                color = colors.mutedForeground,
                modifier = labelFade,
            )
        }
        RailRow(
            icon = IglooIcons.SwitchProfile,
            label = "Switch profile",
            iconTint = { focused -> if (focused) colors.ring else colors.mutedForeground },
            labelFade = labelFade,
            contentStartRequester = contentStartRequester,
            onFocused = onRowFocused,
            hiddenFromAccessibility = !expanded,
            onClick = onSwitchProfile,
            modifier = Modifier
                .focusRequester(switchProfileFocus)
                .focusProperties {
                    up = navigationRequesters.getValue(destinations.last())
                    down = signOutRequester
                },
        )
        // No ", opens a confirmation" suffix: the dialog's pane title announces it (§11.2).
        RailRow(
            icon = IglooIcons.SignOut,
            label = "Sign out",
            iconTint = { focused -> if (focused) colors.destructive else colors.mutedForeground },
            labelFade = labelFade,
            contentStartRequester = contentStartRequester,
            onFocused = onRowFocused,
            hiddenFromAccessibility = !expanded,
            onClick = onSignOut,
            modifier = Modifier
                .focusRequester(signOutRequester)
                .focusProperties {
                    up = switchProfileFocus
                    down = FocusRequester.Cancel
                },
        )
    }
}

/** [modifier] goes between the focus ring and the focus observers; the order matters. */
// The label's fade, not this composable's modifier; lint's naming rule is about the latter.
@Suppress("ModifierParameter")
@Composable
private fun RailRow(
    icon: ImageVector,
    label: String,
    iconTint: (focused: Boolean) -> Color,
    labelFade: Modifier,
    contentStartRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    actionLabel: String = label,
    labelColor: Color = IglooTheme.colors.foreground,
    fill: (focused: Boolean) -> Color = IglooTheme.colors.let { colors ->
        { focused -> if (focused) colors.focusFill(colors.sidebar) else Color.Transparent }
    },
    selected: Boolean = false,
    hiddenFromAccessibility: Boolean = false,
    /** Takes no room of its own: [NeighbourRevealingScroll] needs rows exactly one pitch apart. */
    gapAboveGroup: Dp? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val separator = IglooTheme.colors.border
    val hairline = IglooTheme.focus.restWidth
    val inset = IglooTheme.spacing.md

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = IglooTheme.sizes.navItemHeight)
            // Ahead of the focus ring, which clips what it draws to the row and scales with it.
            .then(
                if (gapAboveGroup != null) {
                    Modifier.drawBehind {
                        val y = -gapAboveGroup.toPx() / 2f
                        drawLine(
                            color = separator,
                            start = Offset(inset.toPx(), y),
                            end = Offset(size.width - inset.toPx(), y),
                            strokeWidth = hairline.toPx(),
                        )
                    }
                } else {
                    Modifier
                },
            )
            .focusRing(
                focused = focused,
                radius = IglooTheme.radius.lg,
                fill = fill(focused),
            )
            .then(modifier)
            .focusProperties {
                left = FocusRequester.Cancel
                right = contentStartRequester
            }
            .onFocusChanged {
                if (it.isFocused) onFocused()
                focused = it.isFocused
            }
            .clickable(
                interactionSource = null,
                indication = null,
                onClick = onClick,
            )
            .clearAndSetSemantics {
                contentDescription = label
                // Only ever set, never cleared: selected = false would make TalkBack append
                // "not selected" to every other row.
                if (selected) this.selected = true
                if (hiddenFromAccessibility) hideFromAccessibility()
                role = Role.Button
                onClick(label = actionLabel) {
                    onClick()
                    true
                }
            }
            .padding(horizontal = IglooTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
    ) {
        IglooGlyph(icon = icon, tint = iconTint(focused))
        RailLabel(
            text = label,
            style = IglooTheme.typography.label,
            color = labelColor,
            modifier = labelFade,
        )
    }
}

/** TalkBack for TV only follows focus onto nodes already on screen (docs/known-issues.md). */
private class NeighbourRevealingScroll(
    private val scrollState: ScrollState,
    private val gapPx: Float,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val pitch = size + gapPx
        if (size + 2 * pitch > containerSize) {
            return super.calculateScrollDistance(offset, size, containerSize)
        }
        // The focus ring's scale moves the focused row's reported offset but not its size, so
        // the offset is snapped back to the row's slot rather than trusted to the pixel.
        val scrolled = scrollState.value
        val slotTop = ((offset + scrolled) / pitch).roundToInt() * pitch - scrolled
        val leading = slotTop - pitch
        val trailing = slotTop + size + pitch
        return when {
            leading < 0f -> leading
            trailing > containerSize -> trailing - containerSize
            else -> 0f
        }
    }
}

@Composable
private fun RailLabel(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    IglooText(
        text = text,
        style = style,
        color = color,
        modifier = modifier,
        maxLines = 1,
        overflow = TextOverflow.Clip,
        softWrap = false,
    )
}

private val IglooDestination.icon: ImageVector
    get() = when (this) {
        IglooDestination.Search -> IglooIcons.Search
        IglooDestination.Home -> IglooIcons.Home
        IglooDestination.WatchRooms -> IglooIcons.WatchRooms
        IglooDestination.Movies -> IglooIcons.Movies
        IglooDestination.TvShows -> IglooIcons.TvShows
        IglooDestination.Music -> IglooIcons.Music
        IglooDestination.Settings -> IglooIcons.Settings
    }
