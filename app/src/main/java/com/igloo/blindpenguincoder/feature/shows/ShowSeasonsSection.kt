package com.igloo.blindpenguincoder.feature.shows

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequester.Companion.Cancel
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.AnnouncedSection
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooNotice
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.ui.SectionHeading
import com.igloo.blindpenguincoder.core.ui.announcedSection
import com.igloo.blindpenguincoder.core.ui.insetHorizontally
import com.igloo.blindpenguincoder.feature.shared.ChipSpec
import com.igloo.blindpenguincoder.feature.shared.DetailsRailSection
import com.igloo.blindpenguincoder.feature.shared.SelectableChipRow

// §11.4.3. The rail is keyed by season and by [landing], so a rebuild finds the landed card as its
// entry even when it had scrolled off.
@Composable
internal fun ShowSeasonsSection(
    seasons: List<SeasonUi>,
    selectedSeason: Long?,
    episodes: IglooRailState<EpisodeUi>,
    contentInset: PaddingValues,
    screenReader: Boolean,
    chipsRequester: FocusRequester,
    chipsUpRequester: FocusRequester?,
    chipsDownRequester: FocusRequester?,
    episodesRequester: FocusRequester,
    episodesUpRequester: FocusRequester?,
    episodesDownRequester: FocusRequester?,
    episodesReturnRequester: FocusRequester,
    chipsSection: AnnouncedSection,
    episodesSection: AnnouncedSection,
    onEpisodesFocusChanged: (Boolean) -> Unit,
    onPressSeason: (Long) -> Unit,
    onRetrySeason: () -> Unit,
    onPlayEpisode: (Long) -> Unit,
    onOpenEpisodeMenu: (EpisodeUi, Rect) -> Unit,
    onSetEpisodeWatched: (episodeId: Long, watched: Boolean) -> Unit,
    landing: EpisodeLanding? = null,
    watchedNotice: String? = null,
) {
    if (seasons.size >= 2) {
        val chips = remember(seasons) {
            seasons.map { season ->
                ChipSpec(
                    key = season.number,
                    text = season.chipText,
                    semanticLabel = season.chipDescription,
                    actionLabel = "Show ${season.label}",
                    testTag = "show_season_${season.number}",
                )
            }
        }
        Column(
            modifier = Modifier.announcedSection(chipsSection),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
        ) {
            SectionHeading("Seasons", Modifier.insetHorizontally(contentInset))
            SelectableChipRow(
                chips = chips,
                selectedKey = selectedSeason,
                anchorRequester = chipsRequester,
                upRequester = chipsUpRequester ?: Cancel,
                downRequester = chipsDownRequester ?: Cancel,
                leftRequester = Cancel,
                contentInset = contentInset,
                rowTag = "show_season_row",
                onPress = onPressSeason,
            )
        }
    }

    val season = seasons.firstOrNull { it.number == selectedSeason } ?: return
    key(season.number, landing) {
        DetailsRailSection(
            title = season.label,
            state = episodes,
            itemKey = { it.id },
            contentInset = contentInset,
            entryRequester = episodesRequester,
            upRequester = episodesUpRequester,
            downRequester = episodesDownRequester,
            returnRequester = episodesReturnRequester,
            initialFocusedId = landing?.episodeId,
            modifier = Modifier
                .announcedSection(episodesSection)
                .onFocusChanged { onEpisodesFocusChanged(it.hasFocus) },
            cardAspect = IglooTheme.layout.wideAspect,
            cardWidth = IglooTheme.layout.wideCardWidth,
            screenReader = screenReader,
            announceSectionTitle = true,
            loadingLabel = "Loading ${season.label}",
            emptyIcon = IglooIcons.TvShows,
            emptyText = "No episodes of ${season.label} are in this library.",
            onRetry = onRetrySeason,
        ) { episode, itemModifier, _ ->
            EpisodeCard(
                episode = episode,
                onClick = { onPlayEpisode(episode.id) },
                onOpenMenu = { bounds -> onOpenEpisodeMenu(episode, bounds) },
                onToggleWatched = { onSetEpisodeWatched(episode.id, !episode.watched) },
                modifier = itemModifier.testTag("episode_card_${episode.id}"),
            )
        }
    }
    if (watchedNotice != null) {
        IglooNotice(
            text = watchedNotice,
            modifier = Modifier
                .insetHorizontally(contentInset)
                .testTag("episode_watched_notice"),
        )
    }
}
