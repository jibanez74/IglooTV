package com.igloo.blindpenguincoder.feature.shows

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.ui.IglooMenu
import com.igloo.blindpenguincoder.core.ui.IglooMenuItem
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.ui.announcedSection
import com.igloo.blindpenguincoder.core.ui.rememberAnnouncedSectionColumn
import com.igloo.blindpenguincoder.core.ui.rememberRefocusAfterSwap
import com.igloo.blindpenguincoder.core.ui.rememberSpokenAccessibilityEnabled
import com.igloo.blindpenguincoder.core.ui.requestFocusSafely
import com.igloo.blindpenguincoder.feature.shared.AboutSection
import com.igloo.blindpenguincoder.feature.shared.CastSection
import com.igloo.blindpenguincoder.feature.shared.DetailsHero
import com.igloo.blindpenguincoder.feature.shared.DetailsHeroSkeleton
import com.igloo.blindpenguincoder.feature.shared.DetailsScreenFrame
import com.igloo.blindpenguincoder.feature.shared.DetailsScrollColumn
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.ExtraVideosSection
import com.igloo.blindpenguincoder.feature.shared.HERO_ACTION_STUB_WIDTH
import com.igloo.blindpenguincoder.feature.shared.KeyCrewSection
import com.igloo.blindpenguincoder.feature.shared.MissingBackdrop
import com.igloo.blindpenguincoder.feature.shared.OverviewSection
import com.igloo.blindpenguincoder.feature.shared.ResumeProgress
import com.igloo.blindpenguincoder.feature.shared.detailsSections
import com.igloo.blindpenguincoder.feature.shared.heroHeaderModifier

enum class EpisodeLaunchSite { Hero, EpisodesRail }

data class ShowDetailsActions(
    val onRetry: () -> Unit,
    val onSelectSeason: (Long) -> Unit,
    val onRetrySeason: () -> Unit,
    val onSetEpisodeWatched: (episodeId: Long, watched: Boolean) -> Unit,
)

private data class EpisodeMenuRequest(val episode: EpisodeUi, val anchorBounds: Rect)

// §11.4.3. The episode menu's Back handler is composed after the host's, so the dispatcher reaches
// it exactly while the menu is up.
@Composable
fun ShowDetailsScreen(
    state: ShowDetailsUiState,
    actions: ShowDetailsActions,
    onPlayEpisode: (episodeId: Long, site: EpisodeLaunchSite) -> Unit,
    playReturnRequester: FocusRequester,
    episodeReturnRequester: FocusRequester,
    modifier: Modifier = Modifier,
    progressSyncError: String? = null,
    onRetryProgressSync: () -> Unit = {},
    // Parameterized so tests can force both states; TalkBack on a test device would pin it open.
    spokenAccessibilityEnabled: Boolean = rememberSpokenAccessibilityEnabled(),
) {
    var episodeMenu by remember { mutableStateOf<EpisodeMenuRequest?>(null) }

    DetailsScreenFrame(
        state = state.details,
        // §12 pane rule.
        paneTitle = (state.details as? DetailsState.Loaded)?.value?.title ?: "Show details",
        tag = "show_details",
        covered = episodeMenu != null,
        retrySemanticLabel = "Retry loading show details",
        onRetry = actions.onRetry,
        spokenAccessibilityEnabled = spokenAccessibilityEnabled,
        modifier = modifier,
        // Geometry-matched to the hero, so the focused anchor sits where Play/Resume lands.
        skeleton = { entryRequester ->
            DetailsHeroSkeleton(
                artworkAspect = IglooTheme.layout.posterAspect,
                artworkShape = RoundedCornerShape(IglooTheme.radius.lg),
                anchorWidth = HERO_ACTION_STUB_WIDTH.scaled(),
                loadingLabel = "Loading show details",
                anchorRequester = entryRequester,
                trailingStubWidths = emptyList(),
                belowAnchor = { ResumeProgress(progress = null, overMedia = false) },
            )
        },
        // Restore focus in the callback, not an effect (§9.3).
        overlays = {
            episodeMenu?.let { menu ->
                val episode = (state.episodes as? IglooRailState.Loaded)?.items
                    ?.firstOrNull { it.id == menu.episode.id }
                    ?: menu.episode
                val dismiss: () -> Unit = {
                    episodeMenu = null
                    episodeReturnRequester.requestFocusSafely()
                }
                IglooMenu(
                    title = "Episode options",
                    items = listOf(
                        IglooMenuItem(
                            label = episode.watchedToggleLabel,
                            onSelect = {
                                actions.onSetEpisodeWatched(episode.id, !episode.watched)
                                dismiss()
                            },
                        ),
                    ),
                    anchorBounds = menu.anchorBounds,
                    onDismiss = dismiss,
                )
            }
        },
    ) { show, entryRequester ->
        ShowDetailsContent(
            show = show,
            state = state,
            actions = actions,
            onPlayEpisode = onPlayEpisode,
            onOpenEpisodeMenu = { episode, bounds -> episodeMenu = EpisodeMenuRequest(episode, bounds) },
            playReturnRequester = playReturnRequester,
            episodeReturnRequester = episodeReturnRequester,
            progressSyncError = progressSyncError,
            onRetryProgressSync = onRetryProgressSync,
            spokenAccessibilityEnabled = spokenAccessibilityEnabled,
            entryRequester = entryRequester,
        )
    }
}

// §12: HeroInfo, Overview and Key Crew are focus targets only while a screen reader runs.
private enum class ShowSection {
    HeroInfo,
    Action,
    ProgressRetry,
    Overview,
    Seasons,
    Episodes,
    KeyCrew,
    Cast,
    Extras,
    About,
}

@Composable
private fun ShowDetailsContent(
    show: ShowDetailsUi,
    state: ShowDetailsUiState,
    actions: ShowDetailsActions,
    onPlayEpisode: (Long, EpisodeLaunchSite) -> Unit,
    onOpenEpisodeMenu: (EpisodeUi, Rect) -> Unit,
    playReturnRequester: FocusRequester,
    episodeReturnRequester: FocusRequester,
    progressSyncError: String?,
    onRetryProgressSync: () -> Unit,
    spokenAccessibilityEnabled: Boolean,
    entryRequester: FocusRequester,
) {
    val layout = IglooTheme.layout
    val stops = spokenAccessibilityEnabled
    // Hand-wired end to end: the shell composed underneath would be a candidate for a spatial
    // search.
    val present = buildList {
        if (stops) add(ShowSection.HeroInfo)
        if (state.playTarget != null) add(ShowSection.Action)
        if (progressSyncError != null) add(ShowSection.ProgressRetry)
        if (stops) add(ShowSection.Overview)
        if (show.seasons.size >= 2) add(ShowSection.Seasons)
        if (show.seasons.isNotEmpty()) add(ShowSection.Episodes)
        if (stops && show.keyCrew.isNotEmpty()) add(ShowSection.KeyCrew)
        if (show.cast.isNotEmpty()) add(ShowSection.Cast)
        if (show.extraVideos.isNotEmpty()) add(ShowSection.Extras)
        if (show.about.isNotEmpty()) add(ShowSection.About)
    }
    // Under a screen reader entry is the summary: Android hands dropped focus to the first
    // focusable and TalkBack ignores a later move to Play. §11.4.2
    val entrySection = present.firstOrNull()
    val scrollState = rememberScrollState()
    // Announced so a screen reader hears moves to sections still below the fold at 540dp.
    val sectionColumn = rememberAnnouncedSectionColumn(
        scrollState = scrollState,
        screenReader = spokenAccessibilityEnabled,
        order = present,
        requesterFor = { column, key ->
            if (key == entrySection) entryRequester else column.section(key).entry
        },
    )
    fun requesterOf(section: ShowSection): FocusRequester =
        if (section == entrySection) entryRequester else sectionColumn.section(section).entry
    fun above(section: ShowSection): FocusRequester? {
        val index = present.indexOf(section)
        return if (index <= 0) null else requesterOf(present[index - 1])
    }
    fun below(section: ShowSection): FocusRequester? {
        val index = present.indexOf(section)
        return if (index < 0) null else present.getOrNull(index + 1)?.let(::requesterOf)
    }
    fun tracked(section: ShowSection): Modifier =
        Modifier.announcedSection(sectionColumn.section(section))

    // Focus moves down after the selected rail composes, never inside the press, while the entry
    // requester still rides the outgoing season's card.
    var pendingSeason by remember { mutableStateOf<Long?>(null) }
    var handoffToken by remember { mutableIntStateOf(0) }
    LaunchedEffect(handoffToken, state.selectedSeason) {
        val pending = pendingSeason ?: return@LaunchedEffect
        if (pending != state.selectedSeason) return@LaunchedEffect
        pendingSeason = null
        withFrameNanos { }
        if (sectionColumn.section(ShowSection.Seasons).hasFocus) {
            sectionColumn.handOff(ShowSection.Episodes)
        }
    }
    val onPressSeason: (Long) -> Unit = { seasonNumber ->
        pendingSeason = seasonNumber
        handoffToken += 1
        if (seasonNumber != state.selectedSeason) actions.onSelectSeason(seasonNumber)
    }
    // §11.4.3. The handled sequence is saved so a recreation does not land twice.
    var landedSequence by rememberSaveable { mutableIntStateOf(0) }
    val railLoading = state.episodes is IglooRailState.Loading
    LaunchedEffect(state.landing, railLoading) {
        val landing = state.landing ?: return@LaunchedEffect
        if (railLoading || landing.sequence <= landedSequence) return@LaunchedEffect
        landedSequence = landing.sequence
        withFrameNanos { }
        sectionColumn.handOff(
            when (landing.site) {
                EpisodeLaunchSite.Hero -> ShowSection.Action
                EpisodeLaunchSite.EpisodesRail -> ShowSection.Episodes
            },
        )
    }
    // Focus on a node a state change disposes is dropped; these re-land it.
    val screenReader = spokenAccessibilityEnabled
    val onActionFocus = rememberRefocusAfterSwap(state.playTarget != null, screenReader) {
        entryRequester.requestFocusSafely()
    }
    val onEpisodesFocus = rememberRefocusAfterSwap(state.selectedSeason, screenReader) {
        requesterOf(ShowSection.Episodes).requestFocusSafely()
    }
    // A successful Retry disposes its card under focus; focus goes where Up from the card went.
    val aboveProgressRetry = listOf(ShowSection.Action, ShowSection.HeroInfo)
        .firstOrNull { it in present }
        ?.let(::requesterOf)
        ?: entryRequester
    val onProgressRetryFocus = rememberRefocusAfterSwap(progressSyncError != null, screenReader) {
        aboveProgressRetry.requestFocusSafely()
    }

    val contentInset = PaddingValues(horizontal = layout.safeAreaHorizontal)

    DetailsScrollColumn(
        scrollState = scrollState,
        modifier = sectionColumn.modifier,
        hero = {
            DetailsHero(
                imageUrl = show.backdropUrl,
                backdropTag = "details_backdrop",
                missingBackdrop = MissingBackdrop.Poster(show.posterUrl),
            ) { overMedia ->
                ShowDetailsHeader(
                    show = show,
                    episodes = state.episodes,
                    playTarget = state.playTarget,
                    playbackNotice = state.playbackNotice,
                    progressSyncError = progressSyncError,
                    overMedia = overMedia,
                    spokenAccessibilityEnabled = stops,
                    onPlay = {
                        state.playTarget?.let { onPlayEpisode(it.episodeId, EpisodeLaunchSite.Hero) }
                    },
                    onRetryProgressSync = onRetryProgressSync,
                    heroInfoRequester = requesterOf(ShowSection.HeroInfo),
                    heroInfoDownRequester = below(ShowSection.HeroInfo),
                    actionRequester = requesterOf(ShowSection.Action),
                    actionUpRequester = above(ShowSection.Action),
                    actionDownRequester = below(ShowSection.Action),
                    playReturnRequester = playReturnRequester,
                    progressRetryRequester = requesterOf(ShowSection.ProgressRetry),
                    progressRetryUpRequester = above(ShowSection.ProgressRetry),
                    progressRetryDownRequester = below(ShowSection.ProgressRetry),
                    heroInfoSection = sectionColumn.section(ShowSection.HeroInfo),
                    actionSection = sectionColumn.section(ShowSection.Action),
                    progressRetrySection = sectionColumn.section(ShowSection.ProgressRetry),
                    onActionFocusChanged = onActionFocus,
                    onProgressRetryFocusChanged = onProgressRetryFocus,
                    modifier = Modifier.heroHeaderModifier(this),
                )
            }
        },
    ) {
        Column(
            modifier = Modifier.detailsSections(),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.lg),
        ) {
            OverviewSection(
                overview = show.overview,
                readingStop = stops,
                requester = requesterOf(ShowSection.Overview),
                upRequester = above(ShowSection.Overview),
                downRequester = below(ShowSection.Overview),
                modifier = tracked(ShowSection.Overview).padding(contentInset),
            )
            ShowSeasonsSection(
                seasons = show.seasons,
                selectedSeason = state.selectedSeason,
                episodes = state.episodes,
                contentInset = contentInset,
                screenReader = spokenAccessibilityEnabled,
                chipsRequester = requesterOf(ShowSection.Seasons),
                chipsUpRequester = above(ShowSection.Seasons),
                chipsDownRequester = below(ShowSection.Seasons),
                episodesRequester = requesterOf(ShowSection.Episodes),
                episodesUpRequester = above(ShowSection.Episodes),
                episodesDownRequester = below(ShowSection.Episodes),
                episodesReturnRequester = episodeReturnRequester,
                chipsSection = sectionColumn.section(ShowSection.Seasons),
                episodesSection = sectionColumn.section(ShowSection.Episodes),
                onEpisodesFocusChanged = onEpisodesFocus,
                onPressSeason = onPressSeason,
                onRetrySeason = actions.onRetrySeason,
                onPlayEpisode = { episodeId -> onPlayEpisode(episodeId, EpisodeLaunchSite.EpisodesRail) },
                onOpenEpisodeMenu = onOpenEpisodeMenu,
                onSetEpisodeWatched = actions.onSetEpisodeWatched,
                landing = state.landing,
                watchedNotice = state.watchedNotice,
            )
            if (show.keyCrew.isNotEmpty()) {
                KeyCrewSection(
                    crew = show.keyCrew,
                    readingStop = stops,
                    requester = requesterOf(ShowSection.KeyCrew),
                    upRequester = above(ShowSection.KeyCrew),
                    downRequester = below(ShowSection.KeyCrew),
                    modifier = tracked(ShowSection.KeyCrew).padding(contentInset),
                )
            }
            if (show.cast.isNotEmpty()) {
                CastSection(
                    cast = show.cast,
                    contentInset = contentInset,
                    entryRequester = requesterOf(ShowSection.Cast),
                    upRequester = above(ShowSection.Cast),
                    downRequester = below(ShowSection.Cast),
                    modifier = tracked(ShowSection.Cast),
                )
            }
            if (show.extraVideos.isNotEmpty()) {
                ExtraVideosSection(
                    videos = show.extraVideos,
                    contentInset = contentInset,
                    entryRequester = requesterOf(ShowSection.Extras),
                    upRequester = above(ShowSection.Extras),
                    downRequester = below(ShowSection.Extras),
                    returnRequester = null,
                    onPlayExtra = null,
                    modifier = tracked(ShowSection.Extras),
                )
            }
            if (show.about.isNotEmpty()) {
                AboutSection(
                    title = show.title,
                    facts = show.about,
                    requester = requesterOf(ShowSection.About),
                    upRequester = above(ShowSection.About),
                    modifier = tracked(ShowSection.About).padding(contentInset),
                )
            }
        }
    }
}
