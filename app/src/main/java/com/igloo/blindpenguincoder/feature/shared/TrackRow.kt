package com.igloo.blindpenguincoder.feature.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.ui.ArtworkOrGlyph
import com.igloo.blindpenguincoder.core.ui.IglooIconButton
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooMenu
import com.igloo.blindpenguincoder.core.ui.IglooMenuItem
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.SkeletonStub
import com.igloo.blindpenguincoder.core.ui.focusRing
import com.igloo.blindpenguincoder.core.ui.hiddenFromAccessibilityIf
import com.igloo.blindpenguincoder.core.ui.iglooSurface
import com.igloo.blindpenguincoder.core.ui.requestFocusSafely

enum class TrackRowColumn { Play, Like, More }

@Stable
class TrackRowRequesters {
    val play = FocusRequester()
    val like = FocusRequester()
    val more = FocusRequester()

    operator fun get(column: TrackRowColumn): FocusRequester = when (column) {
        TrackRowColumn.Play -> play
        TrackRowColumn.Like -> like
        TrackRowColumn.More -> more
    }
}

/**
 * A null [up] or [down] leaves that direction to the spatial search, which a lazy list wants:
 * the next row's requester may not be attached yet.
 */
@Stable
class TrackRowFocus(
    val requesters: TrackRowRequesters,
    val up: (TrackRowColumn) -> FocusRequester?,
    val down: (TrackRowColumn) -> FocusRequester?,
    val left: FocusRequester,
    val riders: (TrackRowColumn) -> List<FocusRequester>,
)

/** Every edge wired outright: a spatial search could reach the shell underneath. */
@Composable
fun rememberPlainColumnTrackRowFocus(
    requesters: List<TrackRowRequesters>,
    index: Int,
    upRequester: FocusRequester?,
    downRequester: FocusRequester,
    playReturnRow: Int?,
    playReturnRequester: FocusRequester,
): TrackRowFocus = remember(requesters, index, upRequester, downRequester, playReturnRow) {
    TrackRowFocus(
        requesters = requesters[index],
        up = { column -> requesters.getOrNull(index - 1)?.get(column) ?: upRequester ?: FocusRequester.Cancel },
        down = { column -> requesters.getOrNull(index + 1)?.get(column) ?: downRequester },
        left = FocusRequester.Cancel,
        riders = { column ->
            listOfNotNull(playReturnRequester.takeIf { column == TrackRowColumn.Play && playReturnRow == index })
        },
    )
}

/**
 * §11.5. [liked] null keeps Like a focus target with no action (the inert-control rule); More
 * stays composed but inert when it has nowhere to go, since every row shares the column geometry.
 */
@Composable
fun TrackRow(
    track: TrackRowUi,
    liked: Boolean?,
    likePending: Boolean,
    focus: TrackRowFocus,
    onPlay: () -> Unit,
    onToggleLike: () -> Unit,
    onOpenMore: (Rect) -> Unit,
    modifier: Modifier = Modifier,
    canOpenAlbum: Boolean = true,
    canOpenArtist: Boolean = true,
    onColumnFocused: (TrackRowColumn) -> Unit = {},
) {
    val openMore = onOpenMore.takeIf { track.hasMoreActions(canOpenAlbum, canOpenArtist) }
    val colors = IglooTheme.colors
    var rowHasFocus by remember { mutableStateOf(false) }
    var moreBounds by remember { mutableStateOf(Rect.Zero) }
    val ground = if (rowHasFocus) colors.muted.copy(alpha = 0.50f) else Color.Transparent

    Row(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { rowHasFocus = it.hasFocus }
            .background(ground, RoundedCornerShape(IglooTheme.radius.lg))
            .padding(horizontal = IglooTheme.spacing.sm, vertical = IglooTheme.spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (track.indexText != null) {
            IglooText(
                text = track.indexText,
                style = IglooTheme.typography.label,
                color = colors.mutedForeground,
                maxLines = 1,
                modifier = Modifier
                    .widthIn(min = TRACK_INDEX_MIN_WIDTH.scaled())
                    .clearAndSetSemantics { },
            )
        }
        IglooIconButton(
            icon = IglooIcons.Play,
            semanticLabel = track.spokenInfo,
            onClick = onPlay,
            actionLabel = "Play",
            stateDescription = "Liked".takeIf { liked == true },
            modifier = Modifier
                .testTag("track_play_${track.id}")
                .trackColumn(
                    column = TrackRowColumn.Play,
                    focus = focus,
                    left = focus.left,
                    right = focus.requesters.like,
                    onColumnFocused = onColumnFocused,
                ),
        )
        if (track.indexText == null) {
            Box(
                modifier = Modifier
                    .size(TRACK_COVER_SIZE.scaled())
                    .iglooSurface(IglooTheme.radius.md, colors.muted)
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) {
                ArtworkOrGlyph(imageUrl = track.coverUrl, fallbackIcon = IglooIcons.Music)
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .clearAndSetSemantics { },
        ) {
            IglooText(
                text = track.title,
                style = IglooTheme.typography.bodyMedium,
                color = colors.foreground,
                maxLines = 1,
            )
            if (track.subtitle != null) {
                IglooText(
                    text = track.subtitle,
                    style = IglooTheme.typography.label,
                    color = colors.mutedForeground,
                    maxLines = 1,
                )
            }
        }
        if (track.durationText.isNotEmpty()) {
            IglooText(
                text = track.durationText,
                style = IglooTheme.typography.label,
                color = colors.mutedForeground,
                maxLines = 1,
                modifier = Modifier.clearAndSetSemantics { },
            )
        }
        IglooIconButton(
            icon = if (liked == true) IglooIcons.HeartFilled else IglooIcons.Heart,
            semanticLabel = "Like",
            onClick = onToggleLike.takeIf { liked != null },
            // §10: the glyph already shows the optimistic value, so pending only changes its
            // weight.
            iconTint = when {
                likePending -> colors.mutedForeground
                liked == true -> colors.primary
                else -> null
            },
            stateDescription = when {
                liked == null -> "Like status unavailable"
                likePending -> if (liked) "Liked, saving" else "Not liked, saving"
                liked -> "Liked"
                else -> "Not liked"
            },
            actionLabel = if (liked == true) "Unlike ${track.title}" else "Like ${track.title}",
            modifier = Modifier
                .testTag("track_like_${track.id}")
                .trackColumn(
                    column = TrackRowColumn.Like,
                    focus = focus,
                    left = focus.requesters.play,
                    right = focus.requesters.more,
                    onColumnFocused = onColumnFocused,
                ),
        )
        IglooIconButton(
            icon = IglooIcons.MoreVertical,
            semanticLabel = if (openMore != null) {
                "More actions for ${track.title}"
            } else {
                "More actions for ${track.title}. None available."
            },
            onClick = openMore?.let { open -> { open(moreBounds) } },
            actionLabel = "More actions for ${track.title}",
            modifier = Modifier
                .testTag("track_more_${track.id}")
                .onGloballyPositioned { moreBounds = it.boundsInRoot() }
                .trackColumn(
                    column = TrackRowColumn.More,
                    focus = focus,
                    left = focus.requesters.like,
                    right = FocusRequester.Cancel,
                    onColumnFocused = onColumnFocused,
                ),
        )
    }
}

private fun Modifier.trackColumn(
    column: TrackRowColumn,
    focus: TrackRowFocus,
    left: FocusRequester,
    right: FocusRequester,
    onColumnFocused: (TrackRowColumn) -> Unit,
): Modifier {
    var chain: Modifier = focusRequester(focus.requesters[column])
    focus.riders(column).forEach { rider -> chain = chain.focusRequester(rider) }
    return chain
        .focusProperties {
            this.right = right
            this.left = left
            focus.up(column)?.let { this.up = it }
            focus.down(column)?.let { this.down = it }
        }
        .onFocusChanged { if (it.isFocused) onColumnFocused(column) }
}

/** §10: the real row's geometry, cover included, so content arriving under focus moves nothing. */
@Composable
fun TrackRowSkeleton(
    modifier: Modifier = Modifier,
    anchorModifier: Modifier? = null,
) {
    val colors = IglooTheme.colors
    val controlShape = RoundedCornerShape(IglooTheme.radius.lg)
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .hiddenFromAccessibilityIf(anchorModifier == null)
            .padding(horizontal = IglooTheme.spacing.sm, vertical = IglooTheme.spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(IglooTheme.sizes.controlHeight)
                .then(
                    if (anchorModifier != null) {
                        anchorModifier
                            .focusRing(focused = focused, radius = IglooTheme.radius.lg, fill = colors.muted)
                            .onFocusChanged { focused = it.isFocused }
                            .focusable()
                            .semantics {
                                contentDescription = "Loading tracks"
                                liveRegion = LiveRegionMode.Polite
                            }
                    } else {
                        Modifier.background(colors.muted, controlShape)
                    },
                ),
        )
        Box(
            modifier = Modifier
                .size(TRACK_COVER_SIZE.scaled())
                .background(colors.muted, RoundedCornerShape(IglooTheme.radius.md)),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.xs),
        ) {
            SkeletonStub(height = 14.dp, modifier = Modifier.fillMaxWidth(0.45f))
            SkeletonStub(height = 10.dp, modifier = Modifier.fillMaxWidth(0.3f))
        }
        SkeletonStub(height = 10.dp, modifier = Modifier.width(36.dp.scaled()))
        repeat(2) {
            Box(
                modifier = Modifier
                    .size(IglooTheme.sizes.controlHeight)
                    .background(colors.muted, controlShape),
            )
        }
    }
}

/**
 * The host's Back handlers need no gating on this menu: it is composed after them, so its handler
 * is the one the dispatcher reaches first while it is up.
 */
@Composable
fun TrackRowMenu(
    track: TrackRowUi,
    anchorBounds: Rect,
    onGoToAlbum: ((Long) -> Unit)?,
    onGoToArtist: ((Long) -> Unit)?,
    onDismiss: () -> Unit,
) {
    val items = buildList {
        val albumId = track.albumId
        if (albumId != null && onGoToAlbum != null) {
            add(IglooMenuItem("Go to album", onSelect = { onGoToAlbum(albumId); onDismiss() }))
        }
        val musicianId = track.musicianId
        if (musicianId != null && onGoToArtist != null) {
            add(IglooMenuItem("Go to artist", onSelect = { onGoToArtist(musicianId); onDismiss() }))
        }
    }
    IglooMenu(
        title = "More actions",
        items = items,
        anchorBounds = anchorBounds,
        onDismiss = onDismiss,
    )
}

/** [returnRequester] rides the opening row's More control, so dismissal lands back on it (§9.3). */
@Stable
class TrackMenuState internal constructor(val returnRequester: FocusRequester) {
    internal var current by mutableStateOf<Pair<TrackRowUi, Rect>?>(null)
        private set

    val isOpen: Boolean get() = current != null

    val openFor: Long? get() = current?.first?.id

    fun open(track: TrackRowUi, bounds: Rect) {
        current = track to bounds
    }

    internal fun dismiss() {
        current = null
        returnRequester.requestFocusSafely()
    }
}

// The shell needs to isolate its sibling rail for the lifetime of a pane's menu.
internal val LocalPaneTrackMenu = staticCompositionLocalOf<TrackMenuState?> { null }

@Composable
fun rememberTrackMenu(key: Any?): TrackMenuState {
    val returnRequester = remember { FocusRequester() }
    return remember(key) { TrackMenuState(returnRequester) }
}

/** Compose it as the pane's last child, over the body. */
@Composable
fun TrackMenuLayer(
    menu: TrackMenuState,
    onGoToAlbum: ((Long) -> Unit)?,
    onGoToArtist: ((Long) -> Unit)?,
) {
    menu.current?.let { (track, bounds) ->
        TrackRowMenu(
            track = track,
            anchorBounds = bounds,
            onGoToAlbum = onGoToAlbum,
            onGoToArtist = onGoToArtist,
            onDismiss = menu::dismiss,
        )
    }
}

private fun TrackRowUi.hasMoreActions(canOpenAlbum: Boolean, canOpenArtist: Boolean): Boolean =
    (albumId != null && canOpenAlbum) || (musicianId != null && canOpenArtist)

/** Wide enough for a two-digit index without the titles ragged-lefting between rows. */
private val TRACK_INDEX_MIN_WIDTH = 28.dp

/** Inside the row's two text lines and under its controls' height, so no row grows for it. */
private val TRACK_COVER_SIZE = 44.dp
