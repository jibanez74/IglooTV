package com.igloo.blindpenguincoder.feature.shows

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.CustomAccessibilityAction
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_TRACK
import com.igloo.blindpenguincoder.core.ui.ArtworkOrGlyph
import com.igloo.blindpenguincoder.core.ui.IglooGlyph
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.ProgressTrack
import com.igloo.blindpenguincoder.core.ui.cardWidth
import com.igloo.blindpenguincoder.core.ui.focusRing
import com.igloo.blindpenguincoder.core.ui.mediaCardInteraction
import com.igloo.blindpenguincoder.core.ui.mediaSectionDescription
import com.igloo.blindpenguincoder.core.ui.overMediaPill
import com.igloo.blindpenguincoder.core.ui.rememberArtworkState
import com.igloo.blindpenguincoder.feature.shared.FadeClampedText

// §11.4.3
@Composable
internal fun EpisodeCard(
    episode: EpisodeUi,
    onClick: () -> Unit,
    onOpenMenu: (anchorBounds: Rect) -> Unit,
    onToggleWatched: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    var focused by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val still = rememberArtworkState(episode.stillUrl)

    Column(
        modifier = modifier
            .cardWidth(IglooTheme.layout.wideCardWidth)
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .mediaCardInteraction(
                onFocusChanged = { focused = it },
                onClick = onClick,
                description = mediaSectionDescription(episode.description),
                actionLabel = "Play ${episode.title}",
                onLongClick = { bounds?.let(onOpenMenu) },
                customActions = listOf(
                    CustomAccessibilityAction(episode.watchedToggleLabel) {
                        onToggleWatched()
                        true
                    },
                ),
            ),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(IglooTheme.layout.wideAspect)
                // focusRing owns the clip, so nothing here may clip over the muted fill.
                .focusRing(focused = focused, radius = IglooTheme.radius.lg, fill = colors.muted),
            contentAlignment = Alignment.Center,
        ) {
            ArtworkOrGlyph(
                imageUrl = episode.stillUrl,
                fallbackIcon = IglooIcons.TvShows,
                state = still,
            )
            if (episode.progressFraction != null) {
                ProgressTrack(
                    fraction = episode.progressFraction,
                    ground = OVER_MEDIA_TRACK,
                    fill = colors.primary,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
            if (episode.watched) {
                WatchedCheck(
                    overMedia = still.showsArtwork,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(IglooTheme.spacing.sm),
                )
            }
        }
        // Two lines reserved, so a wrapping title doesn't push its row below its neighbours'.
        IglooText(
            text = episode.title,
            style = IglooTheme.typography.bodyLarge,
            color = colors.foreground,
            maxLines = EPISODE_TITLE_LINES,
            minLines = EPISODE_TITLE_LINES,
        )
        if (episode.metaLine != null) {
            IglooText(
                text = episode.metaLine,
                style = IglooTheme.typography.label,
                color = colors.mutedForeground,
                maxLines = 1,
            )
        }
        if (episode.overview != null) {
            // Not mutedForeground: body prose has to clear the §12 contrast target.
            FadeClampedText(
                text = episode.overview,
                color = colors.foreground,
                maxLines = EPISODE_OVERVIEW_MAX_LINES,
            )
        }
    }
}

@Composable
private fun WatchedCheck(overMedia: Boolean, modifier: Modifier = Modifier) {
    val colors = IglooTheme.colors
    Box(
        modifier = modifier.overMediaPill(overMedia),
        contentAlignment = Alignment.Center,
    ) {
        IglooGlyph(
            icon = IglooIcons.Check,
            tint = if (overMedia) Color.White else colors.foreground,
            modifier = Modifier.padding(IglooTheme.spacing.xs),
        )
    }
}

// §4.1
private const val EPISODE_OVERVIEW_MAX_LINES = 3

private const val EPISODE_TITLE_LINES = 2
