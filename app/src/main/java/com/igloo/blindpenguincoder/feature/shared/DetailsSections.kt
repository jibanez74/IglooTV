package com.igloo.blindpenguincoder.feature.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequester.Companion.Cancel
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooMediaRail
import com.igloo.blindpenguincoder.core.ui.IglooPosterCard
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.SectionHeading
import com.igloo.blindpenguincoder.core.ui.rememberSpokenAccessibilityEnabled

// Past the backdrop's fade, on the token canvas: no §3.2 treatment. TV TalkBack never reaches plain
// text, so under a screen reader the prose sections join the focus chain as reading stops.

@Composable
internal fun OverviewSection(
    overview: String?,
    readingStop: Boolean,
    requester: FocusRequester,
    upRequester: FocusRequester?,
    downRequester: FocusRequester?,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    // Rendered even with nothing to say (web parity).
    val text = overview ?: "No overview available."
    ReadingStopColumn(
        enabled = readingStop,
        tag = "details_overview_stop",
        requester = requester,
        upRequester = upRequester,
        downRequester = downRequester,
        description = "Overview. $text",
        modifier = modifier,
    ) {
        SectionHeading("Overview")
        FadeClampedText(
            text = text,
            // foreground: prose must clear the §12 body contrast target. The visual clamp is not
            // an accessibility clamp; the semantics tree carries the whole string.
            color = if (overview != null) colors.foreground else colors.mutedForeground,
            maxLines = OVERVIEW_MAX_LINES,
            modifier = Modifier.widthIn(max = SECTION_PROSE_MAX_WIDTH.scaled()),
        )
    }
}

/**
 * Fades into the `background` token, so the text must sit on the plain canvas. The alpha-zero stop
 * comes from the color: Color.Transparent is black at zero and would gray the fade.
 */
@Composable
internal fun FadeClampedText(
    text: String,
    color: Color,
    maxLines: Int,
    modifier: Modifier = Modifier,
) {
    val canvas = IglooTheme.colors.background
    var clamped by remember(text) { mutableStateOf(false) }
    val fadeHeight = PROSE_FADE_HEIGHT.scaled()
    IglooText(
        text = text,
        style = IglooTheme.typography.bodyMedium,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Clip,
        onTextLayout = { clamped = it.hasVisualOverflow },
        modifier = modifier.drawWithContent {
            drawContent()
            if (clamped) {
                val fadePx = fadeHeight.toPx()
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to canvas.copy(alpha = 0f),
                        1f to canvas,
                        startY = size.height - fadePx,
                        endY = size.height,
                    ),
                    topLeft = Offset(0f, size.height - fadePx),
                    size = Size(size.width, fadePx),
                )
            }
        },
    )
}

@Composable
internal fun KeyCrewSection(
    crew: List<CrewEntry>,
    readingStop: Boolean,
    requester: FocusRequester,
    upRequester: FocusRequester?,
    downRequester: FocusRequester?,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    ReadingStopColumn(
        enabled = readingStop,
        tag = "details_key_crew_stop",
        requester = requester,
        upRequester = upRequester,
        downRequester = downRequester,
        description = "Key Crew. " + crew.joinToString(". ") { "${it.job}: ${it.name}" },
        modifier = modifier,
    ) {
        SectionHeading("Key Crew")
        crew.chunked(CREW_COLUMNS).forEach { rowEntries ->
            Row(
                // The overview's measure, so adjacent prose sections share one right edge.
                modifier = Modifier
                    .widthIn(max = SECTION_PROSE_MAX_WIDTH.scaled())
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.xl),
            ) {
                rowEntries.forEach { entry ->
                    Column(modifier = Modifier.weight(1f)) {
                        IglooText(
                            text = entry.job,
                            style = IglooTheme.typography.label,
                            color = colors.mutedForeground,
                            maxLines = 1,
                        )
                        IglooText(
                            text = entry.name,
                            style = IglooTheme.typography.bodyMedium,
                            color = colors.foreground,
                            maxLines = 1,
                        )
                    }
                }
                // Pad the last row, so a lone director does not stretch across the pane.
                repeat(CREW_COLUMNS - rowEntries.size) {
                    Column(modifier = Modifier.weight(1f)) {}
                }
            }
        }
    }
}

/**
 * Every direction out is pinned, in every state: the shell is still composed under the overlay,
 * so an unpinned edge lets a spatial search land on a card the user cannot see.
 */
@Composable
internal fun <T> DetailsRailSection(
    title: String,
    state: IglooRailState<T>,
    itemKey: (T) -> Long,
    contentInset: PaddingValues,
    entryRequester: FocusRequester,
    upRequester: FocusRequester?,
    downRequester: FocusRequester?,
    modifier: Modifier = Modifier,
    returnRequester: FocusRequester? = null,
    cardAspect: Float = IglooTheme.layout.posterAspect,
    cardWidth: Dp = IglooTheme.layout.posterWidth,
    screenReader: Boolean = rememberSpokenAccessibilityEnabled(),
    announceSectionTitle: Boolean = false,
    loadingLabel: String = "Loading",
    emptyIcon: ImageVector = IglooIcons.Movies,
    emptyText: String = "Nothing to show",
    onRetry: () -> Unit = {},
    /**
     * Seeds a fresh rail's focus memory, scroll and return card; an unknown id falls back to the
     * first.
     */
    initialFocusedId: Long? = null,
    card: @Composable (item: T, itemModifier: Modifier, cardAspect: Float) -> Unit,
) {
    var lastFocusedId by rememberSaveable { mutableStateOf(initialFocusedId) }
    IglooMediaRail(
        title = title,
        state = state,
        itemKey = itemKey,
        entryRequester = entryRequester,
        leftFocusRequester = Cancel,
        upFocusRequester = upRequester ?: Cancel,
        downFocusRequester = downRequester ?: Cancel,
        lastFocusedKey = lastFocusedId,
        onItemFocused = { lastFocusedId = it },
        modifier = modifier,
        contentInset = contentInset,
        loadingLabel = loadingLabel,
        emptyIcon = emptyIcon,
        emptyText = emptyText,
        onRetry = onRetry,
        returnRequester = returnRequester,
        announceSectionTitle = announceSectionTitle,
        screenReader = screenReader,
        cardAspect = cardAspect,
        cardWidth = cardWidth,
        itemContent = card,
    )
}

@Composable
internal fun CastSection(
    cast: List<CastMemberUi>,
    contentInset: PaddingValues,
    entryRequester: FocusRequester,
    upRequester: FocusRequester?,
    downRequester: FocusRequester?,
    modifier: Modifier = Modifier,
) {
    DetailsRailSection(
        title = "Cast",
        state = IglooRailState.Loaded(cast),
        itemKey = { it.id },
        contentInset = contentInset,
        entryRequester = entryRequester,
        upRequester = upRequester,
        downRequester = downRequester,
        modifier = modifier,
    ) { member, itemModifier, aspect ->
        IglooPosterCard(
            title = member.name,
            subtitle = member.character,
            detail = member.episodeCountText,
            imageUrl = member.photoUrl,
            onClick = null,
            aspect = aspect,
            fallbackIcon = IglooIcons.Person,
            modifier = itemModifier.testTag("cast_card_${member.id}"),
        )
    }
}

/** §8.2, §11.8.1: "Play {title}" is the honest verb where the default "Open" promises a page. */
@Composable
internal fun ExtraVideosSection(
    videos: List<ExtraVideoUi>,
    contentInset: PaddingValues,
    entryRequester: FocusRequester,
    upRequester: FocusRequester?,
    downRequester: FocusRequester?,
    returnRequester: FocusRequester?,
    onPlayExtra: ((ExtraVideoUi) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    DetailsRailSection(
        title = "Extra Videos",
        state = IglooRailState.Loaded(videos),
        itemKey = { it.id },
        contentInset = contentInset,
        entryRequester = entryRequester,
        upRequester = upRequester,
        downRequester = downRequester,
        modifier = modifier,
        returnRequester = returnRequester,
        cardAspect = IglooTheme.layout.wideAspect,
        cardWidth = IglooTheme.layout.wideCardWidth,
    ) { video, itemModifier, aspect ->
        IglooPosterCard(
            title = video.title,
            subtitle = video.typeLabel,
            imageUrl = video.thumbnailUrl,
            onClick = onPlayExtra?.let { play -> { play(video) } },
            actionLabel = "Play ${video.title}",
            aspect = aspect,
            width = IglooTheme.layout.wideCardWidth,
            modifier = itemModifier.testTag("extra_card_${video.id}"),
        )
    }
}

@Composable
internal fun AboutSection(
    title: String,
    facts: List<FactUi>,
    requester: FocusRequester,
    upRequester: FocusRequester?,
    modifier: Modifier = Modifier,
) {
    FactsSection(
        heading = "About $title",
        tag = "details_about",
        facts = facts,
        description = "About $title. " + facts.joinToString(". ") { "${it.label}: ${it.value}" },
        requester = requester,
        upRequester = upRequester,
        valueMaxLines = 2,
        modifier = modifier,
    )
}

/** Readable measure for bodyMedium prose — roughly 70 characters a line. */
private val SECTION_PROSE_MAX_WIDTH = 620.dp

/** About one bodyMedium line, so the fade dissolves the last visible line's descenders. */
private val PROSE_FADE_HEIGHT = 22.dp

private const val OVERVIEW_MAX_LINES = 6
private const val CREW_COLUMNS = 3
