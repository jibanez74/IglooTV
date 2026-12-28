package com.igloo.blindpenguincoder.feature.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.DETAILS_FADE_START
import com.igloo.blindpenguincoder.core.design.IglooDarkColors
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.LocalIglooColors
import com.igloo.blindpenguincoder.core.design.MEDIA_FALLBACK_TILE
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_SECONDARY
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_SIDE_SCRIM
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_TERTIARY
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_TRACK
import com.igloo.blindpenguincoder.core.design.overMedia
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.ui.ArtworkOrGlyph
import com.igloo.blindpenguincoder.core.ui.BackdropOrBlurredPoster
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.LESS_THAN_A_MINUTE_LEFT
import com.igloo.blindpenguincoder.core.ui.ProgressTrack
import com.igloo.blindpenguincoder.core.ui.RatingBadge
import com.igloo.blindpenguincoder.core.ui.RatingBadgeSpec
import com.igloo.blindpenguincoder.core.ui.SkeletonStub
import com.igloo.blindpenguincoder.core.ui.animatePictureAlpha
import com.igloo.blindpenguincoder.core.ui.clearedSemanticsIf
import com.igloo.blindpenguincoder.core.ui.focusRing
import com.igloo.blindpenguincoder.core.ui.iglooSurface
import com.igloo.blindpenguincoder.core.ui.overMediaPill
import com.igloo.blindpenguincoder.core.ui.pinnedSideways
import com.igloo.blindpenguincoder.core.ui.pinnedToScreen
import com.igloo.blindpenguincoder.core.ui.rememberArtworkState
import com.igloo.blindpenguincoder.core.ui.withRequester

// §11.4.1, §11.4.3, §11.5.1, §11.5.2: the hero every details overlay shares.

/**
 * §3.2, §11.4: on [MissingBackdrop.Canvas] the header is over media only once the image decodes,
 * else white text sits on bare canvas while loading. Not §3.2's home ramp: full-bleed it decays.
 * Over media the header wears the dark palette in both themes, as the art under it does not change.
 */
@Composable
internal fun DetailsHero(
    imageUrl: String?,
    backdropTag: String,
    missingBackdrop: MissingBackdrop = MissingBackdrop.Canvas,
    header: @Composable BoxScope.(overMedia: Boolean) -> Unit,
) {
    val page = IglooTheme.colors
    val art = rememberArtworkState(imageUrl)
    val standIn = missingBackdrop as? MissingBackdrop.Poster
    val poster = rememberArtworkState(standIn?.posterUrl)
    val onTile = standIn != null
    val overMedia = onTile || art.loaded
    val palette = if (overMedia) IglooDarkColors else page
    val showsPicture = art.showsArtwork || poster.showsArtwork
    val backdropAlpha by animatePictureAlpha(art, poster, label = "detailsBackdrop")

    Box(
        modifier = Modifier
            .testTag("details_hero")
            .fillMaxWidth()
            .heightIn(min = HERO_MIN_HEIGHT.scaled())
            .background(if (onTile) MEDIA_FALLBACK_TILE else palette.background),
    ) {
        BackdropOrBlurredPoster(
            backdrop = art,
            poster = poster,
            modifier = Modifier
                .testTag(backdropTag)
                .matchParentSize()
                .graphicsLayer { alpha = backdropAlpha },
        )
        if (showsPicture || onTile) {
            // Alpha-zero stops come from the color itself — Color.Transparent is black at zero
            // and would gray the token fade.
            Box(
                modifier = Modifier
                    // Tests read this tag's presence as "the §3.2 over-media treatment is on".
                    .then(if (overMedia) Modifier.testTag("${backdropTag}_scrim") else Modifier)
                    .matchParentSize()
                    .graphicsLayer { alpha = if (onTile) 1f else backdropAlpha }
                    .background(OVER_MEDIA_SIDE_SCRIM),
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            DETAILS_FADE_START to palette.background.copy(alpha = 0f),
                            1f to palette.background,
                        ),
                    ),
            )
            if (palette.background != page.background) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(IglooTheme.spacing.lg)
                        .background(
                            Brush.verticalGradient(
                                0f to page.background.copy(alpha = 0f),
                                1f to page.background,
                            ),
                        ),
                )
            }
        }
        CompositionLocalProvider(LocalIglooColors provides palette) { header(overMedia) }
    }
}

/** §3.2 */
internal sealed interface MissingBackdrop {
    /** Music pages: the web's music hero is themed text, not text over media. */
    data object Canvas : MissingBackdrop

    data class Poster(val posterUrl: String?) : MissingBackdrop
}

/**
 * Deliberately not staggered: a rise would move the focused button's bounds while the scroll
 * container is bringing it into view.
 */
@Composable
internal fun Modifier.heroHeaderModifier(boxScope: BoxScope): Modifier = with(boxScope) {
    val layout = IglooTheme.layout
    this@heroHeaderModifier
        .align(Alignment.BottomStart)
        .fillMaxWidth()
        .padding(
            start = layout.safeAreaHorizontal,
            end = layout.safeAreaHorizontal,
            top = layout.safeAreaVertical,
            // In light, DetailsHero turns to the page's canvas inside this gap.
            bottom = IglooTheme.spacing.lg,
        )
}

@Composable
internal fun HeroArtwork(
    imageUrl: String?,
    aspect: Float,
    radius: Dp,
    fallbackIcon: ImageVector,
) {
    Box(
        modifier = Modifier
            .testTag("details_hero_artwork")
            .width(IglooTheme.layout.posterWidth)
            .aspectRatio(aspect)
            .iglooSurface(radius = radius, fill = IglooTheme.colors.muted),
        contentAlignment = Alignment.Center,
    ) {
        ArtworkOrGlyph(imageUrl, fallbackIcon)
    }
}

@Composable
internal fun HeroArtworkRow(
    imageUrl: String?,
    aspect: Float,
    radius: Dp,
    fallbackIcon: ImageVector,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.xl),
        verticalAlignment = Alignment.Bottom,
    ) {
        HeroArtwork(imageUrl = imageUrl, aspect = aspect, radius = radius, fallbackIcon = fallbackIcon)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
            content = content,
        )
    }
}

/** Group the prose into one explicit reading stop while a spoken service is active. */
@Composable
internal fun HeroReadingStop(
    enabled: Boolean,
    tag: String,
    overMedia: Boolean,
    requester: FocusRequester,
    downRequester: FocusRequester,
    description: String,
    modifier: Modifier = Modifier,
    alignWithPlay: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (enabled && alignWithPlay) {
        // TalkBack searches from the node's centre. Keep the ring around all the prose,
        // but put the accessibility target above Play, clear of Watch and Like.
        var focused by remember { mutableStateOf(false) }
        Box(modifier.readingStopRing(focused, IglooTheme.radius.lg, overMedia)) {
            Column(
                modifier = Modifier.clearAndSetSemantics {},
                verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
                content = content,
            )
            Spacer(
                Modifier.matchParentSize()
                    .wrapContentWidth(Alignment.Start)
                    .width(IglooTheme.sizes.controlHeight * 2)
                    .readingStopFocus(tag, requester, null, downRequester, { focused = it }, description),
            )
        }
        return
    }
    ReadingStopColumn(
        enabled = enabled,
        tag = tag,
        requester = requester,
        upRequester = null,
        downRequester = downRequester,
        description = description,
        modifier = modifier,
        radius = IglooTheme.radius.lg,
        overMedia = overMedia,
        content = content,
    )
}

@Composable
internal fun HeroTitle(text: String, overMedia: Boolean) {
    IglooText(
        text = text,
        style = IglooTheme.typography.titleLarge.overMedia(overMedia),
        color = if (overMedia) Color.White else IglooTheme.colors.foreground,
        maxLines = 2,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
internal fun HeroGenresLine(text: String, overMedia: Boolean) {
    IglooText(
        text = text,
        style = IglooTheme.typography.label.overMedia(overMedia),
        color = if (overMedia) OVER_MEDIA_TERTIARY else IglooTheme.colors.mutedForeground,
        maxLines = 1,
    )
}

/** The metadata row is one TalkBack stop: a run of two-character chip announcements is noise. */
@Composable
internal fun DetailsHeroInfo(
    title: String,
    tagline: String?,
    ratingBadge: RatingBadgeSpec?,
    chips: List<String>,
    plainLine: String?,
    metadataDescription: String,
    genresLine: String?,
    readingStopDescription: String,
    overMedia: Boolean,
    readingStop: Boolean,
    requester: FocusRequester,
    downRequester: FocusRequester,
    modifier: Modifier = Modifier,
    alignWithPlay: Boolean = false,
) {
    val colors = IglooTheme.colors
    HeroReadingStop(
        enabled = readingStop,
        tag = "details_hero_info",
        overMedia = overMedia,
        requester = requester,
        downRequester = downRequester,
        description = readingStopDescription,
        alignWithPlay = alignWithPlay,
        modifier = modifier,
    ) {
        HeroTitle(title, overMedia)
        if (tagline != null) {
            IglooText(
                text = "“$tagline”",
                style = IglooTheme.typography.bodyLarge
                    .copy(fontStyle = FontStyle.Italic)
                    .overMedia(overMedia),
                color = if (overMedia) OVER_MEDIA_SECONDARY else colors.mutedForeground,
                maxLines = 1,
            )
        }
        HeroMetadataRow(
            ratingBadge = ratingBadge,
            chips = chips,
            plainLine = plainLine,
            overMedia = overMedia,
            modifier = Modifier.clearAndSetSemantics { contentDescription = metadataDescription },
        )
        if (genresLine != null) HeroGenresLine(genresLine, overMedia)
    }
}

@Composable
internal fun HeroMetadataRow(
    ratingBadge: RatingBadgeSpec?,
    chips: List<String>,
    plainLine: String?,
    overMedia: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ratingBadge != null) {
            RatingBadge(
                spec = ratingBadge,
                radius = IglooTheme.radius.pill,
                verticalPadding = IglooTheme.spacing.xs,
            )
        }
        chips.forEach { chip -> DetailChip(text = chip, overMedia = overMedia) }
        if (plainLine != null) {
            IglooText(
                text = plainLine,
                style = IglooTheme.typography.label.overMedia(overMedia),
                color = if (overMedia) OVER_MEDIA_SECONDARY else IglooTheme.colors.mutedForeground,
                maxLines = 1,
                modifier = Modifier.padding(start = IglooTheme.spacing.xs),
            )
        }
    }
}

/** Pinned in every direction but down: the shell is still composed under the overlay. */
@Composable
internal fun HeroSingleActionRow(
    text: String,
    semanticLabel: String,
    onClick: (() -> Unit)?,
    tag: String,
    requester: FocusRequester,
    upRequester: FocusRequester,
    downRequester: FocusRequester?,
    modifier: Modifier = Modifier,
    returnRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    stateDescription: String? = null,
    actionLabel: String? = null,
    belowButton: (@Composable () -> Unit)? = null,
) {
    Row(modifier = modifier) {
        Column(modifier = Modifier.width(IntrinsicSize.Max)) {
            IglooButton(
                text = text,
                onClick = onClick,
                icon = IglooIcons.Play,
                semanticLabel = semanticLabel,
                stateDescription = stateDescription,
                actionLabel = actionLabel,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(tag)
                    .focusRequester(requester)
                    .withRequester(returnRequester)
                    .pinnedSideways(up = upRequester, down = downRequester)
                    .onFocusChanged { if (it.isFocused) onFocused() },
            )
            belowButton?.invoke()
        }
    }
}

/** §3.2 over-media chip literal (theme-blind, a backdrop is behind it); §3.1 tokens otherwise. */
@Composable
internal fun DetailChip(
    text: String,
    overMedia: Boolean,
) {
    val colors = IglooTheme.colors
    IglooText(
        text = text,
        style = IglooTheme.typography.label,
        color = if (overMedia) Color.White.copy(alpha = 0.90f) else colors.foreground,
        maxLines = 1,
        modifier = Modifier
            .overMediaPill(overMedia)
            .padding(horizontal = 12.dp.scaled(), vertical = IglooTheme.spacing.xs),
    )
}

/**
 * §10: the first action slot is the loading screen's one focusable anchor, and stubs reserve
 * every control's footprint, so the loading -> loaded swap does not move focus.
 */
@Composable
internal fun DetailsHeroSkeleton(
    artworkAspect: Float,
    artworkShape: Shape,
    anchorWidth: Dp,
    loadingLabel: String,
    anchorRequester: FocusRequester,
    trailingStubWidths: List<Dp>,
    belowAnchor: @Composable () -> Unit = {},
) {
    val colors = IglooTheme.colors
    val layout = IglooTheme.layout
    val controlShape = RoundedCornerShape(IglooTheme.radius.lg)
    var focused by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = HERO_MIN_HEIGHT.scaled()),
    ) {
        Row(
            modifier = Modifier.heroHeaderModifier(this),
            horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.xl),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(
                modifier = Modifier
                    .width(layout.posterWidth)
                    .aspectRatio(artworkAspect)
                    .background(colors.muted, artworkShape),
            )
            Column(verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md)) {
                SkeletonStub(height = 30.dp, modifier = Modifier.width(320.dp.scaled()))
                SkeletonStub(height = 16.dp, modifier = Modifier.width(220.dp.scaled()))
                Row(horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md)) {
                    Column {
                        Box(
                            modifier = Modifier
                                .width(anchorWidth)
                                .heightIn(min = IglooTheme.sizes.controlHeight)
                                .focusRing(
                                    focused = focused,
                                    radius = IglooTheme.radius.lg,
                                    fill = colors.muted,
                                )
                                .focusRequester(anchorRequester)
                                // The only focusable while loading, with the shell composed below:
                                // without this, Left or Down walks focus onto an invisible card.
                                .pinnedToScreen()
                                .onFocusChanged { focused = it.isFocused }
                                .focusable()
                                .clearAndSetSemantics {
                                    contentDescription = loadingLabel
                                    liveRegion = LiveRegionMode.Polite
                                },
                        )
                        belowAnchor()
                    }
                    trailingStubWidths.forEach { width ->
                        Box(
                            modifier = Modifier
                                .width(width)
                                .heightIn(min = IglooTheme.sizes.controlHeight)
                                .background(colors.muted, controlShape),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Composed even with no [progress] (invisible, silent): a late, removed or retargeted progress
 * must not reflow the bottom-anchored hero. The top gap clears Play's 1.05x focus ring.
 */
@Composable
internal fun ResumeProgress(
    progress: ProgressUi?,
    overMedia: Boolean,
) {
    val colors = IglooTheme.colors
    val visible = progress != null
    Column(
        modifier = Modifier
            .padding(top = IglooTheme.spacing.sm)
            .alpha(if (visible) 1f else 0f)
            .clearedSemanticsIf(!visible),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.xs),
    ) {
        ProgressTrack(
            fraction = progress?.fraction ?: 0f,
            ground = if (overMedia) OVER_MEDIA_TRACK else colors.muted,
            fill = colors.primary,
            modifier = if (visible) Modifier.testTag("details_resume_track") else Modifier,
            rounded = true,
        )
        Box {
            // The longest caption reserves the width so a late progress can't resize Play's column.
            IglooText(
                text = LESS_THAN_A_MINUTE_LEFT,
                style = IglooTheme.typography.label.overMedia(overMedia),
                color = Color.Transparent,
                modifier = Modifier.clearAndSetSemantics {},
                maxLines = 1,
                softWrap = false,
            )
            if (progress != null) {
                IglooText(
                    text = progress.remainingTimeLabel,
                    style = IglooTheme.typography.label.overMedia(overMedia),
                    color = if (overMedia) {
                        OVER_MEDIA_SECONDARY
                    } else {
                        colors.mutedForeground
                    },
                    modifier = Modifier.testTag("details_resume_caption").semantics { hideFromAccessibility() },
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** §8.1: about 60% of the reference viewport's height; a minimum because it holds text. */
private val HERO_MIN_HEIGHT = 320.dp

internal val HERO_ACTION_STUB_WIDTH = 160.dp
