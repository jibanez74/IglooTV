package com.igloo.blindpenguincoder.feature.shows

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
import com.igloo.blindpenguincoder.feature.shared.DetailsHeroSkeleton
import com.igloo.blindpenguincoder.feature.shared.DetailsScreenFrame
import com.igloo.blindpenguincoder.feature.shared.DetailsScrollColumn
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.HERO_ACTION_STUB_WIDTH
import com.igloo.blindpenguincoder.feature.shared.ResumeProgress
import com.igloo.blindpenguincoder.feature.shared.VideoFocus
import com.igloo.blindpenguincoder.feature.shared.VideoSection
import com.igloo.blindpenguincoder.feature.shared.VideoSections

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
    val sections = VideoSections(
        title = show.title,
        overview = show.overview,
        keyCrew = show.keyCrew,
        cast = show.cast,
        extraVideos = show.extraVideos,
        about = show.about,
        readingStops = spokenAccessibilityEnabled,
        seasonCount = show.seasons.size,
    )
    val present = buildList {
        if (spokenAccessibilityEnabled) add(VideoSection.HeroInfo)
        if (state.playTarget != null) add(VideoSection.Action)
        if (progressSyncError != null) add(VideoSection.ProgressRetry)
        addAll(sections.order)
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
    fun requesterOf(section: VideoSection): FocusRequester =
        if (section == entrySection) entryRequester else sectionColumn.section(section).entry
    val focus = VideoFocus(
        order = present,
        modifier = { Modifier.announcedSection(sectionColumn.section(it)) },
        requester = ::requesterOf,
    )

    // Focus moves down after the selected rail composes, never inside the press, while the entry
    // requester still rides the outgoing season's card.
    var pendingSeason by remember { mutableStateOf<Long?>(null) }
    var handoffToken by remember { mutableIntStateOf(0) }
    LaunchedEffect(handoffToken, state.selectedSeason) {
        val pending = pendingSeason ?: return@LaunchedEffect
        if (pending != state.selectedSeason) return@LaunchedEffect
        pendingSeason = null
        withFrameNanos { }
        if (sectionColumn.section(VideoSection.Seasons).hasFocus) {
            sectionColumn.handOff(VideoSection.Episodes)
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
                EpisodeLaunchSite.Hero -> VideoSection.Action
                EpisodeLaunchSite.EpisodesRail -> VideoSection.Episodes
            },
        )
    }
    // Focus on a node a state change disposes is dropped; these re-land it.
    val screenReader = spokenAccessibilityEnabled
    val onActionFocus = rememberRefocusAfterSwap(state.playTarget != null, screenReader) {
        entryRequester.requestFocusSafely()
    }
    val onEpisodesFocus = rememberRefocusAfterSwap(state.selectedSeason, screenReader) {
        requesterOf(VideoSection.Episodes).requestFocusSafely()
    }
    // A successful Retry disposes its card under focus; focus goes where Up from the card went.
    val aboveProgressRetry = listOf(VideoSection.Action, VideoSection.HeroInfo)
        .firstOrNull { it in present }
        ?.let(::requesterOf)
        ?: entryRequester
    val onProgressRetryFocus = rememberRefocusAfterSwap(progressSyncError != null, screenReader) {
        aboveProgressRetry.requestFocusSafely()
    }

    DetailsScrollColumn(
        scrollState = scrollState,
        modifier = sectionColumn.modifier,
        hero = {
            ShowDetailsHeader(
                show = show,
                state = state,
                progressSyncError = progressSyncError,
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                onPlay = {
                    state.playTarget?.let { onPlayEpisode(it.episodeId, EpisodeLaunchSite.Hero) }
                },
                onRetryProgressSync = onRetryProgressSync,
                focus = focus,
                playReturnRequester = playReturnRequester,
                onActionFocusChanged = onActionFocus,
                onProgressRetryFocusChanged = onProgressRetryFocus,
            )
        },
    ) {
        sections.Content(focus) { contentInset ->
            ShowSeasonsSection(
                seasons = show.seasons,
                state = state,
                contentInset = contentInset,
                screenReader = spokenAccessibilityEnabled,
                focus = focus,
                episodesReturnRequester = episodeReturnRequester,
                onEpisodesFocusChanged = onEpisodesFocus,
                onPressSeason = onPressSeason,
                onRetrySeason = actions.onRetrySeason,
                onPlayEpisode = { episodeId -> onPlayEpisode(episodeId, EpisodeLaunchSite.EpisodesRail) },
                onOpenEpisodeMenu = onOpenEpisodeMenu,
                onSetEpisodeWatched = actions.onSetEpisodeWatched,
            )
        }
    }
}
