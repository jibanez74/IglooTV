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
import com.igloo.blindpenguincoder.core.ui.AnnouncedSection
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooNotice
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.ui.announcedSection
import com.igloo.blindpenguincoder.feature.shared.DetailsHeroInfo
import com.igloo.blindpenguincoder.feature.shared.DetailsProgressSyncRetry
import com.igloo.blindpenguincoder.feature.shared.HERO_ACTION_STUB_WIDTH
import com.igloo.blindpenguincoder.feature.shared.HeroArtworkRow
import com.igloo.blindpenguincoder.feature.shared.HeroSingleActionRow
import com.igloo.blindpenguincoder.feature.shared.ResumeProgress

// §11.4.3. The action slot keeps one footprint in every state, so the bottom-anchored hero never
// reflows when a season switch retargets it.
@Composable
internal fun ShowDetailsHeader(
    show: ShowDetailsUi,
    episodes: IglooRailState<EpisodeUi>,
    playTarget: PlayTargetUi?,
    playbackNotice: String?,
    progressSyncError: String?,
    overMedia: Boolean,
    spokenAccessibilityEnabled: Boolean,
    onPlay: () -> Unit,
    onRetryProgressSync: () -> Unit,
    heroInfoRequester: FocusRequester,
    heroInfoDownRequester: FocusRequester?,
    actionRequester: FocusRequester,
    actionUpRequester: FocusRequester?,
    actionDownRequester: FocusRequester?,
    playReturnRequester: FocusRequester,
    progressRetryRequester: FocusRequester,
    progressRetryUpRequester: FocusRequester?,
    progressRetryDownRequester: FocusRequester?,
    heroInfoSection: AnnouncedSection,
    actionSection: AnnouncedSection,
    progressRetrySection: AnnouncedSection,
    onActionFocusChanged: (Boolean) -> Unit,
    onProgressRetryFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    HeroArtworkRow(
        imageUrl = show.posterUrl,
        aspect = IglooTheme.layout.posterAspect,
        radius = IglooTheme.radius.lg,
        fallbackIcon = IglooIcons.TvShows,
        modifier = modifier,
    ) {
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
            requester = heroInfoRequester,
            downRequester = heroInfoDownRequester ?: Cancel,
            modifier = Modifier.announcedSection(heroInfoSection),
        )
        if (show.seasons.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .announcedSection(actionSection)
                    .onFocusChanged { onActionFocusChanged(it.hasFocus) }
                    .padding(top = IglooTheme.spacing.sm),
            ) {
                if (playTarget != null) {
                    HeroSingleActionRow(
                        text = playTarget.label,
                        semanticLabel = playTarget.spokenLabel,
                        onClick = onPlay,
                        tag = "details_play",
                        requester = actionRequester,
                        returnRequester = playReturnRequester,
                        upRequester = actionUpRequester ?: Cancel,
                        downRequester = actionDownRequester,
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
                                    if (episodes is IglooRailState.Loading) {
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
        if (playbackNotice != null) {
            IglooNotice(
                text = playbackNotice,
                modifier = Modifier.testTag("details_playback_notice"),
            )
        }
        if (progressSyncError != null) {
            DetailsProgressSyncRetry(
                message = progressSyncError,
                onRetry = onRetryProgressSync,
                requester = progressRetryRequester,
                upRequester = progressRetryUpRequester,
                downRequester = progressRetryDownRequester,
                onFocusChanged = onProgressRetryFocusChanged,
                modifier = Modifier.announcedSection(progressRetrySection),
            )
        }
    }
}
