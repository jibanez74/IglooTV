package com.igloo.blindpenguincoder.feature.shows

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequester.Companion.Cancel
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.feature.shared.DetailsHeroInfo
import com.igloo.blindpenguincoder.feature.shared.HERO_ACTION_STUB_WIDTH
import com.igloo.blindpenguincoder.feature.shared.HeroSingleActionRow
import com.igloo.blindpenguincoder.feature.shared.ResumeProgress
import com.igloo.blindpenguincoder.feature.shared.VideoDetailsHero
import com.igloo.blindpenguincoder.feature.shared.VideoFocus
import com.igloo.blindpenguincoder.feature.shared.VideoSection

// §11.4.3. The action slot keeps one footprint in every state, so the bottom-anchored hero never
// reflows when a season switch retargets it.
@Composable
internal fun ShowDetailsHeader(
    show: ShowDetailsUi,
    state: ShowDetailsUiState,
    progressSyncError: String?,
    spokenAccessibilityEnabled: Boolean,
    onPlay: () -> Unit,
    onRetryProgressSync: () -> Unit,
    focus: VideoFocus,
    playReturnRequester: FocusRequester,
    onActionFocusChanged: (Boolean) -> Unit,
    onProgressRetryFocusChanged: (Boolean) -> Unit,
) {
    val playTarget = state.playTarget
    val info = focus[VideoSection.HeroInfo]
    val action = focus[VideoSection.Action]
    val retry = focus[VideoSection.ProgressRetry]
    VideoDetailsHero(
        backdropUrl = show.backdropUrl,
        posterUrl = show.posterUrl,
        fallbackIcon = IglooIcons.TvShows,
        playbackNotice = state.playbackNotice,
        progressSyncError = progressSyncError,
        onRetryProgressSync = onRetryProgressSync,
        retry = retry,
        onProgressRetryFocusChanged = onProgressRetryFocusChanged,
    ) { overMedia ->
        DetailsHeroInfo(
            title = show.title,
            tagline = show.tagline,
            ratingBadge = show.ratingBadge,
            chips = listOfNotNull(show.certification, show.status),
            plainLine = show.extentLine,
            metadataDescription = show.metadataDescription,
            genresLine = show.genresLine,
            readingStopDescription = show.heroInfoDescription,
            overMedia = overMedia,
            readingStop = spokenAccessibilityEnabled,
            requester = info.entry,
            downRequester = info.down ?: Cancel,
            modifier = info.modifier,
        )
        if (show.seasons.isNotEmpty()) {
            Box(
                modifier = action.modifier
                    .onFocusChanged { onActionFocusChanged(it.hasFocus) }
                    .padding(top = IglooTheme.spacing.sm),
            ) {
                if (playTarget != null) {
                    HeroSingleActionRow(
                        text = playTarget.label,
                        semanticLabel = playTarget.spokenLabel,
                        onClick = onPlay,
                        tag = "details_play",
                        requester = action.entry,
                        returnRequester = playReturnRequester,
                        upRequester = action.up ?: Cancel,
                        downRequester = action.down,
                        stateDescription = playTarget.progress?.resumeStateDescription,
                        actionLabel = playTarget.actionLabel,
                        belowButton = {
                            ResumeProgress(progress = playTarget.progress, overMedia = overMedia)
                        },
                    )
                } else {
                    Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                        Box(
                            modifier = Modifier
                                .width(HERO_ACTION_STUB_WIDTH.scaled())
                                .heightIn(min = IglooTheme.sizes.controlHeight)
                                .then(
                                    if (state.episodes is IglooRailState.Loading) {
                                        Modifier
                                            .testTag("details_play_stub")
                                            .background(
                                                IglooTheme.colors.muted,
                                                RoundedCornerShape(IglooTheme.radius.lg),
                                            )
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                        ResumeProgress(progress = null, overMedia = overMedia)
                    }
                }
            }
        }
    }
}
