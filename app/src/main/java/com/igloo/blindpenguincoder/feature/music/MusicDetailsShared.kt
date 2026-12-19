package com.igloo.blindpenguincoder.feature.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequester.Companion.Cancel
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_SECONDARY
import com.igloo.blindpenguincoder.core.design.overMedia
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooNotice
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.SectionHeading
import com.igloo.blindpenguincoder.core.ui.requestFocusSafely
import com.igloo.blindpenguincoder.core.ui.withRequester
import com.igloo.blindpenguincoder.feature.shared.DetailsHero
import com.igloo.blindpenguincoder.feature.shared.DetailsHeroSkeleton
import com.igloo.blindpenguincoder.feature.shared.DetailsScreenFrame
import com.igloo.blindpenguincoder.feature.shared.DetailsScrollColumn
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.HeroArtworkRow
import com.igloo.blindpenguincoder.feature.shared.HeroGenresLine
import com.igloo.blindpenguincoder.feature.shared.HeroMetadataRow
import com.igloo.blindpenguincoder.feature.shared.HeroReadingStop
import com.igloo.blindpenguincoder.feature.shared.HeroTitle
import com.igloo.blindpenguincoder.feature.shared.TrackRow
import com.igloo.blindpenguincoder.feature.shared.TrackRowMenu
import com.igloo.blindpenguincoder.feature.shared.TrackRowRequesters
import com.igloo.blindpenguincoder.feature.shared.TrackRowUi
import com.igloo.blindpenguincoder.feature.shared.detailsSections
import com.igloo.blindpenguincoder.feature.shared.heroHeaderModifier
import com.igloo.blindpenguincoder.feature.shared.rememberPlainColumnTrackRowFocus

internal enum class MusicPage(val tag: String, val fallbackTitle: String) {
    Album("album", "Album details"),
    Musician("musician", "Artist details"),
}

// [trackRows] must match the order [content] composes them, so a menu opened by index finds its
// track and returns focus to its More.
@Composable
internal fun <T> MusicDetailsScaffold(
    state: DetailsState<T>,
    page: MusicPage,
    title: String?,
    trackRows: List<TrackRowUi>,
    onRetry: () -> Unit,
    onGoToAlbum: ((Long) -> Unit)?,
    onGoToArtist: ((Long) -> Unit)?,
    spokenAccessibilityEnabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (
        loaded: T,
        entryRequester: FocusRequester,
        trackRequesters: List<TrackRowRequesters>,
        onOpenMore: (Int, Rect) -> Unit,
    ) -> Unit,
) {
    val tag = "${page.tag}_details"
    val label = page.fallbackTitle.lowercase()
    var trackMenu by remember(state::class) { mutableStateOf<Pair<Int, Rect>?>(null) }
    val trackRequesters = remember(trackRows.size) { List(trackRows.size) { TrackRowRequesters() } }

    DetailsScreenFrame(
        state = state,
        paneTitle = title ?: page.fallbackTitle,
        tag = tag,
        bodyTag = "${tag}_body",
        covered = trackMenu != null,
        retrySemanticLabel = "Retry loading $label",
        onRetry = onRetry,
        spokenAccessibilityEnabled = spokenAccessibilityEnabled,
        modifier = modifier,
        skeleton = { anchor ->
            val album = page == MusicPage.Album
            DetailsHeroSkeleton(
                artworkAspect = IglooTheme.layout.albumAspect,
                artworkShape = if (album) RoundedCornerShape(IglooTheme.radius.lg) else CircleShape,
                anchorWidth = if (album) 168.dp.scaled() else 150.dp.scaled(),
                loadingLabel = "Loading $label",
                anchorRequester = anchor,
                trailingStubWidths = listOf(128.dp.scaled()),
            )
        },
        // Restore focus in the callback, not an effect (§9.3).
        overlays = {
            trackMenu?.let { (index, bounds) ->
                trackRows.getOrNull(index)?.let { track ->
                    TrackRowMenu(
                        track = track,
                        anchorBounds = bounds,
                        onGoToAlbum = onGoToAlbum,
                        onGoToArtist = onGoToArtist,
                        onDismiss = {
                            trackMenu = null
                            trackRequesters.getOrNull(index)?.more?.requestFocusSafely()
                        },
                    )
                }
            }
        },
    ) { loaded, entryRequester ->
        content(loaded, entryRequester, trackRequesters) { index, bounds -> trackMenu = index to bounds }
    }
}

// The header is not staggered (§7.2): it holds entry focus and a rise would move its bounds.
@Composable
internal fun MusicDetailsBody(
    notice: String?,
    noticeTag: String,
    hero: @Composable () -> Unit,
    sections: @Composable ColumnScope.() -> Unit,
) {
    val layout = IglooTheme.layout

    DetailsScrollColumn(scrollState = rememberScrollState(), hero = hero) {
        if (notice != null) {
            IglooNotice(
                text = notice,
                modifier = Modifier
                    .padding(horizontal = layout.safeAreaHorizontal)
                    .padding(bottom = IglooTheme.spacing.lg)
                    .testTag(noticeTag),
            )
        }
        Column(
            modifier = Modifier.detailsSections(),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.lg),
            content = sections,
        )
    }
}

// §11.4.1: under a screen reader the summary stop owns the entry anchor.
@Stable
internal class MusicHeroFocus(
    val summaryFirst: Boolean,
    val hasActions: Boolean,
    entryRequester: FocusRequester,
    launchSite: MutableState<PlayLaunchSite>,
) {
    val heroInfo = if (summaryFirst) entryRequester else FocusRequester()
    val primary = if (summaryFirst) FocusRequester() else entryRequester
    val shuffle = FocusRequester()
    var lastFocusedAction by mutableStateOf(primary.takeIf { hasActions })
    var launchSite by launchSite

    val upFromBelow: FocusRequester?
        get() = when {
            hasActions -> lastFocusedAction
            summaryFirst -> heroInfo
            else -> null
        }
}

@Composable
internal fun rememberMusicHeroFocus(
    entryRequester: FocusRequester,
    summaryFirst: Boolean,
    hasActions: Boolean,
): MusicHeroFocus {
    val launchSite = rememberPlayLaunchSite()
    return remember(entryRequester, summaryFirst, hasActions) {
        MusicHeroFocus(summaryFirst, hasActions, entryRequester, launchSite)
    }
}

// §11.5.1
@Composable
internal fun MusicDetailsHeader(
    page: MusicPage,
    title: String,
    artworkUrl: String?,
    description: String,
    chips: List<String>,
    genresLine: String?,
    focus: MusicHeroFocus,
    playReturnRequester: FocusRequester,
    downRequester: FocusRequester,
    onPrimary: () -> Unit,
    onShuffle: () -> Unit,
    artistName: String? = null,
) {
    val album = page == MusicPage.Album
    DetailsHero(imageUrl = artworkUrl, backdropTag = "${page.tag}_backdrop") { overMedia ->
        HeroArtworkRow(
            imageUrl = artworkUrl,
            aspect = IglooTheme.layout.albumAspect,
            radius = if (album) IglooTheme.radius.lg else IglooTheme.radius.pill,
            fallbackIcon = if (album) IglooIcons.Music else IglooIcons.Person,
            modifier = Modifier.heroHeaderModifier(this),
        ) {
            HeroReadingStop(
                enabled = focus.summaryFirst,
                tag = "${page.tag}_hero_info",
                overMedia = overMedia,
                requester = focus.heroInfo,
                downRequester = if (focus.hasActions) focus.primary else downRequester,
                description = description,
            ) {
                HeroTitle(title, overMedia)
                if (artistName != null) {
                    IglooText(
                        text = artistName,
                        style = IglooTheme.typography.bodyLarge.overMedia(overMedia),
                        color = if (overMedia) OVER_MEDIA_SECONDARY else IglooTheme.colors.mutedForeground,
                        maxLines = 1,
                    )
                }
                HeroMetadataRow(
                    ratingBadge = null,
                    chips = chips,
                    plainLine = null,
                    overMedia = overMedia,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = chips.joinToString(", ") },
                )
                if (genresLine != null) HeroGenresLine(genresLine, overMedia)
            }
            if (focus.hasActions) {
                MusicHeroActionRow(
                    page = page,
                    title = title,
                    focus = focus,
                    overMedia = overMedia,
                    playReturnRequester = playReturnRequester,
                    downRequester = downRequester,
                    onPrimary = onPrimary,
                    onShuffle = onShuffle,
                )
            }
        }
    }
}

// Every edge is pinned: the shell is still composed underneath, so a spatial search could land on
// an unseen card.
@Composable
private fun MusicHeroActionRow(
    page: MusicPage,
    title: String,
    focus: MusicHeroFocus,
    overMedia: Boolean,
    playReturnRequester: FocusRequester,
    downRequester: FocusRequester,
    onPrimary: () -> Unit,
    onShuffle: () -> Unit,
) {
    val album = page == MusicPage.Album
    val rowFocus = Modifier.focusProperties {
        up = if (focus.summaryFirst) focus.heroInfo else Cancel
        down = downRequester
    }
    var rowHasFocus by remember { mutableStateOf(false) }
    var primaryFocused by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.padding(top = IglooTheme.spacing.sm).onFocusChanged { rowHasFocus = it.hasFocus },
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
    ) {
        IglooButton(
            text = if (album) "Play Album" else "Play all",
            onClick = {
                focus.launchSite = PlayLaunchSite.Primary
                onPrimary()
            },
            icon = IglooIcons.Play,
            semanticLabel = if (album) "Play Album" else "Play all tracks by $title",
            recessed = rowHasFocus && !primaryFocused,
            modifier = Modifier
                .testTag(if (album) "album_play" else "musician_play_all")
                .focusRequester(focus.primary)
                .withRequester(playReturnRequester.takeIf { focus.launchSite == PlayLaunchSite.Primary })
                .then(rowFocus)
                .focusProperties {
                    left = Cancel
                    right = focus.shuffle
                }
                .onFocusChanged {
                    primaryFocused = it.isFocused
                    if (it.isFocused) focus.lastFocusedAction = focus.primary
                },
        )
        IglooButton(
            text = "Shuffle",
            onClick = {
                focus.launchSite = PlayLaunchSite.Shuffle
                onShuffle()
            },
            variant = IglooButtonVariant.Ghost,
            icon = IglooIcons.Shuffle,
            overMedia = overMedia,
            semanticLabel = if (album) "Shuffle album" else "Shuffle all tracks by $title",
            modifier = Modifier
                .testTag("${page.tag}_shuffle")
                .focusRequester(focus.shuffle)
                .withRequester(playReturnRequester.takeIf { focus.launchSite == PlayLaunchSite.Shuffle })
                .then(rowFocus)
                .focusProperties { right = Cancel }
                .onFocusChanged { if (it.isFocused) focus.lastFocusedAction = focus.shuffle },
        )
    }
}

// Saved because the player survives recreation and its close must still find the launching node.
internal sealed interface PlayLaunchSite {
    data object Primary : PlayLaunchSite
    data object Shuffle : PlayLaunchSite
    data class Row(val index: Int) : PlayLaunchSite

    companion object {
        val Saver: Saver<PlayLaunchSite, String> = Saver(
            save = { site ->
                when (site) {
                    Primary -> "play"
                    Shuffle -> "shuffle"
                    is Row -> "row:${site.index}"
                }
            },
            restore = { saved ->
                when {
                    saved == "shuffle" -> Shuffle
                    saved.startsWith("row:") -> saved.removePrefix("row:").toIntOrNull()?.let(::Row) ?: Primary
                    else -> Primary
                }
            },
        )
    }
}

@Composable
internal fun rememberPlayLaunchSite(): MutableState<PlayLaunchSite> =
    rememberSaveable(stateSaver = PlayLaunchSite.Saver) { mutableStateOf(PlayLaunchSite.Primary) }

internal fun PlayLaunchSite.rowIn(rows: List<*>): Int? =
    (this as? PlayLaunchSite.Row)?.index?.takeIf { it in rows.indices }

@Composable
internal fun MusicDetailsTrackList(
    heading: String,
    emptyText: String,
    isEmpty: Boolean,
    likes: TrackLikesUiState,
    trackRequesters: List<TrackRowRequesters>,
    upRequester: FocusRequester?,
    downRequester: FocusRequester,
    playReturnRow: Int?,
    playReturnRequester: FocusRequester,
    canOpenAlbum: Boolean,
    canOpenArtist: Boolean,
    onPlayTrack: (Int) -> Unit,
    onToggleLike: (Long) -> Unit,
    onOpenMore: (Int, Rect) -> Unit,
    modifier: Modifier = Modifier,
    rows: @Composable (row: @Composable (index: Int, track: TrackRowUi) -> Unit) -> Unit,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        SectionHeading(heading)
        if (isEmpty) {
            IglooText(
                text = emptyText,
                style = IglooTheme.typography.bodyMedium,
                color = IglooTheme.colors.mutedForeground,
                modifier = Modifier.padding(vertical = IglooTheme.spacing.sm),
            )
        }
        rows { index, track ->
            TrackRow(
                track = track,
                liked = likes.isLiked(track.id),
                likePending = track.id in likes.pendingIds,
                focus = rememberPlainColumnTrackRowFocus(
                    requesters = trackRequesters,
                    index = index,
                    upRequester = upRequester,
                    downRequester = downRequester,
                    playReturnRow = playReturnRow,
                    playReturnRequester = playReturnRequester,
                ),
                onPlay = { onPlayTrack(index) },
                onToggleLike = { onToggleLike(track.id) },
                onOpenMore = { bounds -> onOpenMore(index, bounds) },
                canOpenAlbum = canOpenAlbum,
                canOpenArtist = canOpenArtist,
            )
        }
    }
}
