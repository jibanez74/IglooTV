package com.igloo.blindpenguincoder.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.igloo.blindpenguincoder.CONFIRM_KEYS
import com.igloo.blindpenguincoder.core.design.IglooEasing
import com.igloo.blindpenguincoder.core.design.IglooMotion
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.MEDIA_FALLBACK_TILE
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_CONTROL_FILL
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_HAIRLINE
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_SECONDARY
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_SIDE_SCRIM
import com.igloo.blindpenguincoder.core.design.iglooTween
import com.igloo.blindpenguincoder.core.design.overMedia
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.ui.ArtworkState
import com.igloo.blindpenguincoder.core.ui.BackdropOrBlurredPoster
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.ProgressTrack
import com.igloo.blindpenguincoder.core.ui.SkeletonStub
import com.igloo.blindpenguincoder.core.ui.animatePictureAlpha
import com.igloo.blindpenguincoder.core.ui.focusRing
import com.igloo.blindpenguincoder.core.ui.insetHorizontally
import com.igloo.blindpenguincoder.core.ui.joinedLine
import com.igloo.blindpenguincoder.core.ui.rememberArtworkState
import com.igloo.blindpenguincoder.core.ui.withRequester
import com.igloo.blindpenguincoder.feature.shared.HeroMetadataRow

/**
 * §11.3.1. One d-pad focus target for every page: Compose drops a fully covered node from the
 * accessibility tree, so stacked per-page targets left TalkBack seeing only the top one.
 */
@Composable
fun HomeHero(
    state: HomeHeroState,
    pageKind: HomeHeroKind?,
    onPageChange: (HomeHeroKind?) -> Unit,
    entryRequester: FocusRequester,
    leftFocusRequester: FocusRequester,
    downFocusRequester: FocusRequester,
    contentInset: PaddingValues,
    screenReader: Boolean,
    onOpenMovie: (Long) -> Unit,
    onOpenShow: (Long) -> Unit,
    onResumeEpisode: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pages: List<HomeHero?> = when (state) {
        is HomeHeroState.Hidden -> return
        is HomeHeroState.Loading -> listOf(null)
        is HomeHeroState.Loaded -> state.pages
    }
    val colors = IglooTheme.colors
    var focused by remember { mutableStateOf(false) }
    val activeIndex =
        pages.indexOfFirst { it != null && it.kind == pageKind }.takeIf { it >= 0 } ?: 0
    val activePage = pages[activeIndex]
    // Keyed by kind, not position, so a page that only moved over keeps its decoded art.
    val art = pages.map { page ->
        key(page?.kind) { rememberArtworkState(page?.backdropUrl) to rememberArtworkState(page?.posterUrl) }
    }
    val transition = updateTransition(targetState = activePage?.kind, label = "heroPage")
    fun open(page: HomeHero) = when {
        page.resumeLabel != null -> onResumeEpisode(page.id)
        page.kind == HomeHeroKind.Show -> onOpenShow(page.id)
        else -> onOpenMovie(page.id)
    }
    // The first page is remembered as null, so a new lead shows at once.
    fun turnTo(index: Int) = onPageChange(pages[index]?.kind.takeIf { index != 0 })
    // Which target is the hero's. It moves only when TalkBack moves focus to a neighbour's.
    var activeSlot by remember { mutableIntStateOf(0) }

    Box(modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.hasFocus }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = HERO_MIN_HEIGHT.scaled())
                // The missing-media tile licenses the scrims and white text from frame one (§3.2).
                .background(
                    if (state is HomeHeroState.Loaded) MEDIA_FALLBACK_TILE else colors.muted,
                )
                .testTag("home_hero_bleed")
                .clearAndSetSemantics { },
        ) {
            pages.forEachIndexed { index, page ->
                if (page != null) {
                    key(page.kind) {
                        HeroArtLayer(
                            backdrop = art[index].first,
                            poster = art[index].second,
                            pageAlpha = transition.artAlpha(page.kind),
                            modifier = Modifier
                                .matchParentSize()
                                .zIndex(if (index == activeIndex) 1f else 0f),
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .zIndex(2f)
                    .background(
                        Brush.verticalGradient(
                            BOTTOM_FADE_START to colors.background.copy(alpha = 0f),
                            1f to colors.background,
                        ),
                    ),
            )

            // All plates compose, so the hero sizes to the tallest and a turn never moves rails.
            pages.forEachIndexed { index, page ->
                key(page?.kind) {
                    val textAlpha = transition.textAlpha(page?.kind)
                    val plateModifier = Modifier
                        .zIndex(3f)
                        .align(Alignment.BottomStart)
                        .graphicsLayer { alpha = textAlpha() }
                    if (page == null) {
                        HeroSkeletonPlate(
                            focused = focused,
                            contentInset = contentInset,
                            modifier = plateModifier,
                        )
                    } else {
                        HeroPlate(
                            hero = page,
                            focused = focused && index == activeIndex,
                            contentInset = contentInset,
                            modifier = plateModifier,
                        )
                    }
                }
            }

            if (pages.size > 1) {
                HeroPageIndicator(
                    count = pages.size,
                    activeIndex = activeIndex,
                    modifier = Modifier
                        .zIndex(3f)
                        .align(Alignment.BottomEnd)
                        .padding(
                            end = contentInset.calculateEndPadding(LocalLayoutDirection.current),
                            bottom = IglooTheme.layout.safeAreaVertical + IglooTheme.spacing.lg,
                        ),
                )
            }
        }

        // TalkBack for TV takes the arrows and moves to the node beside its cursor, so the pages
        // either side need one. Only from the hero: Up from a rail must not land on a neighbour.
        val offsets = if (screenReader && focused) -1..1 else 0..0
        offsets.filter { activeIndex + it in pages.indices }.forEach { offset ->
            val index = activeIndex + offset
            val page = pages[index]
            key(activeSlot + offset) {
                // The text column, not the bleed: a panel-wide node starting at x = 0 left Left
                // nothing to reach.
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .insetHorizontally(contentInset)
                        .wrapContentWidth(Alignment.Start)
                        .offset(
                            x = when (offset) {
                                -1 -> -NEIGHBOUR_WIDTH.scaled()
                                0 -> 0.dp
                                else -> HERO_TEXT_MAX_WIDTH.scaled()
                            },
                        )
                        .width((if (offset == 0) HERO_TEXT_MAX_WIDTH else NEIGHBOUR_WIDTH).scaled())
                        .withRequester(entryRequester.takeIf { offset == 0 })
                        .focusProperties {
                            left = leftFocusRequester
                            right = FocusRequester.Cancel
                            // Hand-wired: spatial search from here picks whichever card wins the
                            // beam heuristic, bypassing the rail's focus memory.
                            down = downFocusRequester
                        }
                        // Outside the focusable, per §6.3's ordering rule.
                        .onFocusChanged {
                            if (it.isFocused && offset != 0) {
                                activeSlot += offset
                                turnTo(index)
                            }
                        }
                        .onKeyEvent { event ->
                            val target = when (event.key) {
                                Key.DirectionRight -> activeIndex + 1
                                Key.DirectionLeft -> activeIndex - 1
                                else -> null
                            }
                            when {
                                target != null && target in pages.indices -> {
                                    if (event.type == KeyEventType.KeyDown) turnTo(target)
                                    true
                                }
                                page != null && event.key in CONFIRM_KEYS -> {
                                    if (event.type == KeyEventType.KeyUp) open(page)
                                    true
                                }
                                else -> false
                            }
                        }
                        // Focusable, not clickable: a skeleton-to-page swap would otherwise drop
                        // focus.
                        .focusable()
                        // Outside the clear: semantics inside it are wiped.
                        .testTag(
                            when (offset) {
                                -1 -> "home_hero_previous"
                                0 -> "home_hero"
                                else -> "home_hero_next"
                            },
                        )
                        .clearAndSetSemantics {
                            contentDescription =
                                page?.let { heroPageDescription(it, index, pages.size) }
                                    ?: LOADING_DESCRIPTION
                            // No live region: TalkBack already speaks a description change under its
                            // cursor, and a live region would re-read on every focus change.
                            if (page != null) {
                                role = Role.Button
                                onClick(label = heroPressLabel(page)) {
                                    open(page)
                                    true
                                }
                            }
                        },
                )
            }
        }
    }
}

/** The full overview: the visual three-line clamp is not an accessibility clamp. */
internal fun heroPageDescription(hero: HomeHero, index: Int, count: Int): String {
    val feature = hero.kind.feature
    return listOfNotNull(
        if (count > 1) "$feature, ${index + 1} of $count" else feature,
        hero.title,
        hero.metadataDescription,
        hero.overview,
    ).joinToString(". ")
}

/** The inactive page's image still loads at zero alpha, so a turn never waits on the network. */
@Composable
private fun HeroArtLayer(
    backdrop: ArtworkState,
    poster: ArtworkState,
    pageAlpha: () -> Float,
    modifier: Modifier = Modifier,
) {
    val decodeAlpha by animatePictureAlpha(backdrop, poster, label = "heroBackdrop")
    Box(modifier = modifier.graphicsLayer { alpha = pageAlpha() }) {
        BackdropOrBlurredPoster(
            backdrop = backdrop,
            poster = poster,
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { alpha = decodeAlpha },
        )
        // §3.2. Both fill with matchParentSize and fade in the stops: inside a verticalScroll a
        // fractional height would measure against an unbounded maximum.
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(OVER_MEDIA_SIDE_SCRIM),
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0.4f to Color.Black.copy(alpha = 0f),
                        1f to Color.Black.copy(alpha = 0.90f),
                    ),
                ),
        )
    }
}

/** The leaving page stays opaque until the dissolve ends, or the fill shows through mid-turn. */
@Composable
private fun Transition<HomeHeroKind?>.artAlpha(kind: HomeHeroKind): () -> Float {
    val alpha = animateFloat(
        transitionSpec = { iglooTween(IglooMotion.PAGE_MS) },
        label = "heroArt$kind",
    ) { active -> if (active == kind) 1f else 0f }
    return { if (isRunning && currentState == kind) 1f else alpha.value }
}

/** Text can't dissolve through text and stay legible, so the outgoing plate leaves first. */
@Composable
private fun Transition<HomeHeroKind?>.textAlpha(kind: HomeHeroKind?): () -> Float {
    val alpha = animateFloat(
        transitionSpec = {
            if (targetState == kind) {
                iglooTween(IglooMotion.MICRO_MS, delayMillis = IglooMotion.MICRO_MS)
            } else {
                iglooTween(IglooMotion.MICRO_MS, easing = IglooEasing.exit)
            }
        },
        label = "heroText$kind",
    ) { active -> if (active == kind) 1f else 0f }
    return { alpha.value }
}

@Composable
private fun HeroPlate(
    hero: HomeHero,
    focused: Boolean,
    contentInset: PaddingValues,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.heroTextPlate(
            focused = focused,
            overMedia = true,
            contentInset = contentInset,
        ),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        HeroEyebrow(kind = hero.kind)
        IglooText(
            text = hero.title,
            style = IglooTheme.typography.display.overMedia(true),
            color = Color.White,
            maxLines = 2,
        )
        HomeHeroMetadataRow(hero)
        if (hero.progressFraction != null) {
            ProgressTrack(
                fraction = hero.progressFraction,
                // Not the poster card's black track: the focused plate's ground is black too.
                ground = OVER_MEDIA_HAIRLINE,
                fill = IglooTheme.colors.primary,
                modifier = Modifier.width(HERO_PROGRESS_WIDTH.scaled()),
                rounded = true,
            )
        }
        if (hero.overview != null) {
            IglooText(
                text = hero.overview,
                style = IglooTheme.typography.bodyMedium.overMedia(true),
                color = Color.White,
                maxLines = 3,
            )
        }
    }
}

/** Aurora is the one accent licensed over media (§3.2); the mark is decoration. */
@Composable
private fun HeroEyebrow(kind: HomeHeroKind) {
    val label = kind.eyebrow
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        Box(
            modifier = Modifier
                .width(EYEBROW_MARK_WIDTH.scaled())
                .height(EYEBROW_MARK_HEIGHT.scaled())
                .background(IglooTheme.colors.aurora, RoundedCornerShape(IglooTheme.radius.pill)),
        )
        IglooText(
            text = label.uppercase(),
            style = IglooTheme.typography.label
                .copy(letterSpacing = EYEBROW_TRACKING)
                .overMedia(true),
            color = OVER_MEDIA_SECONDARY,
            maxLines = 1,
        )
    }
}

@Composable
private fun HomeHeroMetadataRow(hero: HomeHero) {
    val plainLine = joinedLine(listOfNotNull(hero.year, hero.extent), " · ")
    if (hero.ratingBadge == null && hero.certification == null && plainLine == null) return
    HeroMetadataRow(
        ratingBadge = hero.ratingBadge,
        chips = listOfNotNull(hero.certification),
        plainLine = plainLine,
        overMedia = true,
    )
}

/** No semantics: the page target already says "1 of 2". */
@Composable
private fun HeroPageIndicator(
    count: Int,
    activeIndex: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { index ->
            val active = index == activeIndex
            val width by animateDpAsState(
                targetValue = if (active) PAGE_PILL_ACTIVE_WIDTH.scaled() else PAGE_PILL_HEIGHT.scaled(),
                animationSpec = iglooTween(IglooMotion.STANDARD_MS),
                label = "heroPagePill$index",
            )
            val color = if (active) Color.White else Color.White.copy(alpha = 0.40f)
            Box(
                modifier = Modifier
                    .width(width)
                    .height(PAGE_PILL_HEIGHT.scaled())
                    .background(color, RoundedCornerShape(IglooTheme.radius.pill))
                    .testTag(if (active) "home_hero_dot_active" else "home_hero_dot"),
            )
        }
    }
}

/** `scaleOnFocus` stays false: lifting text off its ground is the one motion §7.2 won't buy. */
@Composable
private fun Modifier.heroTextPlate(
    focused: Boolean,
    overMedia: Boolean,
    contentInset: PaddingValues,
): Modifier {
    val ground = if (overMedia) OVER_MEDIA_CONTROL_FILL else IglooTheme.colors.muted
    val fill by animateColorAsState(
        targetValue = if (focused) ground else ground.copy(alpha = 0f),
        animationSpec = iglooTween(IglooMotion.MICRO_MS),
        label = "heroPlateGround",
    )
    return this
        .insetHorizontally(contentInset)
        .padding(bottom = IglooTheme.layout.safeAreaVertical)
        .widthIn(max = HERO_TEXT_MAX_WIDTH.scaled())
        .focusRing(
            focused = focused,
            radius = IglooTheme.radius.lg,
            fill = fill,
            scaleOnFocus = false,
            restBorder = false,
        )
        .padding(IglooTheme.spacing.lg)
}

@Composable
private fun HeroSkeletonPlate(
    focused: Boolean,
    contentInset: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    Column(
        modifier = modifier.heroTextPlate(
            focused = focused,
            overMedia = false,
            contentInset = contentInset,
        ),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        SkeletonStub(height = 14.dp, fill = colors.border, modifier = Modifier.width(160.dp.scaled()))
        SkeletonStub(height = 40.dp, fill = colors.border, modifier = Modifier.width(300.dp.scaled()))
        SkeletonStub(height = 18.dp, fill = colors.border, modifier = Modifier.width(200.dp.scaled()))
    }
}

private const val LOADING_DESCRIPTION = "Loading featured titles"

private const val RECENTLY_ADDED = "Recently added"

private val HomeHeroKind.feature: String
    get() = when (this) {
        HomeHeroKind.Continue -> "Continue watching"
        HomeHeroKind.Movie -> "$RECENTLY_ADDED movie"
        HomeHeroKind.Show -> "$RECENTLY_ADDED TV show"
    }

private val HomeHeroKind.eyebrow: String
    get() = when (this) {
        HomeHeroKind.Continue -> feature
        HomeHeroKind.Movie -> "$RECENTLY_ADDED · movie"
        HomeHeroKind.Show -> "$RECENTLY_ADDED · TV show"
    }

internal fun heroPressLabel(hero: HomeHero): String = hero.resumeLabel ?: "Open ${hero.title}"

/** A minimum, as it holds text (§2.6); 360 of 540dp leaves 180dp of the rail showing (§8.2). */
private val HERO_MIN_HEIGHT = 360.dp

private val HERO_TEXT_MAX_WIDTH = 420.dp

/** Inside the gap between the collapsed rail and the text column. */
private val NEIGHBOUR_WIDTH = 8.dp

private val HERO_PROGRESS_WIDTH = 200.dp

private const val BOTTOM_FADE_START = 0.88f

private val EYEBROW_MARK_WIDTH = 4.dp
private val EYEBROW_MARK_HEIGHT = 16.dp

private val EYEBROW_TRACKING = 1.5.sp

private val PAGE_PILL_HEIGHT = 8.dp
private val PAGE_PILL_ACTIVE_WIDTH = 32.dp
