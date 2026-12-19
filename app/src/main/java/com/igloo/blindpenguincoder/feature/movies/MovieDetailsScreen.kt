package com.igloo.blindpenguincoder.feature.movies

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.ui.IglooMenu
import com.igloo.blindpenguincoder.core.ui.IglooMenuItem
import com.igloo.blindpenguincoder.core.ui.rememberRefocusAfterSwap
import com.igloo.blindpenguincoder.core.ui.rememberSpokenAccessibilityEnabled
import com.igloo.blindpenguincoder.core.ui.requestFocusSafely
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.feature.shared.DetailsHeroSkeleton
import com.igloo.blindpenguincoder.feature.shared.DetailsScreenFrame
import com.igloo.blindpenguincoder.feature.shared.DetailsScrollColumn
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.ExtraVideoUi
import com.igloo.blindpenguincoder.feature.shared.ResumeProgress
import com.igloo.blindpenguincoder.feature.shared.SectionFocus
import com.igloo.blindpenguincoder.feature.shared.VideoFocus
import com.igloo.blindpenguincoder.feature.shared.VideoSection
import com.igloo.blindpenguincoder.feature.shared.VideoSections

/** The variant passed is also what tells the screen which detail page it is rendering. */
sealed interface MovieDetailsActions {
    val onRetry: () -> Unit

    /** §11.4.1. Play is a screen parameter: it opens the host-owned player. */
    data class Library(
        val onToggleWatched: () -> Unit,
        val onToggleLike: () -> Unit,
        val onSelectPlaybackMode: (PlaybackMode) -> Unit,
        val onSelectAudioTrack: (Long) -> Unit,
        val onSelectSubtitle: (Long?) -> Unit,
        override val onRetry: () -> Unit,
    ) : MovieDetailsActions

    /** No hero row at all when TMDB lists no trailer (§11.4.2). */
    data class Theater(
        override val onRetry: () -> Unit,
    ) : MovieDetailsActions
}

/** Lets the host restore focus to the control that led away when the player closes (§6.3). */
enum class VideoLaunchSite { ExtrasRail, Hero }

/**
 * §11.4, §11.4.2. Back, focus restore, the More menu's open state and the dialogs belong to the
 * host; the backdrop opts out of the safe area (§2.5).
 */
@Composable
fun MovieDetailsScreen(
    state: DetailsState<MovieDetailsUi>,
    actions: MovieDetailsActions,
    isAdmin: Boolean,
    onPlay: () -> Unit,
    playReturnRequester: FocusRequester,
    onPlayVideo: (ExtraVideoUi, VideoLaunchSite) -> Unit,
    extrasReturnRequester: FocusRequester,
    heroTrailerReturnRequester: FocusRequester,
    moreMenuOpen: Boolean,
    onOpenMoreMenu: () -> Unit,
    onDismissMoreMenu: () -> Unit,
    moreRequester: FocusRequester,
    playbackSettingsOpen: Boolean,
    onOpenPlaybackSettings: () -> Unit,
    onDismissPlaybackSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenWatchTogether: () -> Unit = {},
    watchTogetherDialog: (@Composable () -> Unit)? = null,
    mutationNotice: String? = null,
    playbackNotice: String? = null,
    progressSyncError: String? = null,
    onRetryProgressSync: () -> Unit = {},
    // Parameterized so tests can force both states: a test device with TalkBack running would
    // otherwise pin the gate open.
    spokenAccessibilityEnabled: Boolean = rememberSpokenAccessibilityEnabled(),
) {
    // Root coordinates are this screen's, as the overlay fills the window; focus is trapped in
    // the open menu, so scrolling cannot leave the anchor stale.
    var moreAnchor by remember { mutableStateOf<Rect?>(null) }
    val library = actions is MovieDetailsActions.Library

    DetailsScreenFrame(
        state = state,
        // The loaded pane names the film rather than a generic frame (§12's pane rule).
        paneTitle = (state as? DetailsState.Loaded)?.value?.title ?: "Movie details",
        tag = "movie_details",
        bodyTag = "details_body",
        covered = moreMenuOpen || playbackSettingsOpen || watchTogetherDialog != null,
        retrySemanticLabel = "Retry loading movie details",
        onRetry = actions.onRetry,
        spokenAccessibilityEnabled = spokenAccessibilityEnabled,
        modifier = modifier,
        // Geometry-matched so the anchored focus does not move when the real row lands.
        skeleton = { entryRequester ->
            val playStub = PLAY_STUB_WIDTH.scaled()
            DetailsHeroSkeleton(
                artworkAspect = IglooTheme.layout.posterAspect,
                artworkShape = RoundedCornerShape(IglooTheme.radius.lg),
                anchorWidth = playStub,
                loadingLabel = "Loading movie details",
                anchorRequester = entryRequester,
                trailingStubWidths = if (library) {
                    listOf(playStub, playStub, IglooTheme.sizes.controlHeight)
                } else {
                    emptyList()
                },
                belowAnchor = { if (library) ResumeProgress(progress = null, overMedia = false) },
            )
        },
        overlays = {
            val menuAnchor = moreAnchor
            if (moreMenuOpen && library && menuAnchor != null) {
                IglooMenu(
                    title = "More options",
                    items = buildList {
                        add(menuItem("Playback Settings", onOpenPlaybackSettings, onDismissMoreMenu))
                        add(menuItem("Watch Together", onOpenWatchTogether, onDismissMoreMenu))
                        add(menuItem("Technical Details", {}, onDismissMoreMenu))
                        if (isAdmin) {
                            add(menuItem("Identify Movie", {}, onDismissMoreMenu))
                            add(
                                menuItem(
                                    "Delete Movie",
                                    {},
                                    onDismissMoreMenu,
                                ).copy(destructive = true, separatorBefore = true),
                            )
                        }
                    },
                    anchorBounds = menuAnchor,
                    onDismiss = onDismissMoreMenu,
                )
            }

            // Loaded guard: a state swap must decompose the dialog rather than crash a cast.
            if (playbackSettingsOpen && library && state is DetailsState.Loaded) {
                state.value.playbackSettings?.let { settings ->
                    PlaybackSettingsDialog(
                        settings = settings,
                        onSelectMode = actions.onSelectPlaybackMode,
                        onSelectAudio = actions.onSelectAudioTrack,
                        onSelectSubtitle = actions.onSelectSubtitle,
                        onDismiss = onDismissPlaybackSettings,
                    )
                }
            }

            watchTogetherDialog?.invoke()
        },
    ) { movie, entryRequester ->
        // In-theaters has Play Trailer only while TMDB lists one (§11.4.2).
        val onPlayTrailer: (() -> Unit)? = movie.heroTrailer
            ?.takeIf { actions is MovieDetailsActions.Theater }
            ?.let { trailer -> { onPlayVideo(trailer, VideoLaunchSite.Hero) } }
        val hasHeroActions = library || onPlayTrailer != null

        // The vertical chain is hand-wired end to end: a spatial search would find the shell
        // composed underneath.
        val sections = VideoSections(
            title = movie.title,
            overview = movie.overview,
            keyCrew = movie.keyCrew,
            cast = movie.cast,
            extraVideos = movie.extraVideos,
            about = movie.about,
            readingStops = spokenAccessibilityEnabled,
        )
        val requesters = remember { VideoSection.entries.associateWith { FocusRequester() } }
        // Under a screen reader the summary stop owns the entry anchor (§11.4.1): Android hands
        // focus to it as the skeleton goes, and TalkBack for TV ignores a later move to Play.
        val heroInfoRequester = if (spokenAccessibilityEnabled) entryRequester else requesters.getValue(VideoSection.HeroInfo)
        val primaryRequester = if (spokenAccessibilityEnabled) requesters.getValue(VideoSection.Action) else entryRequester
        val progressRetryRequester = requesters.getValue(VideoSection.ProgressRetry)
        // With no action row and no reading stops the first section owns the anchor. On a prose-only
        // page it attaches to nothing, which is why the entry request is made safely.
        val entrySection = sections.order.firstOrNull()?.takeIf { !hasHeroActions && !spokenAccessibilityEnabled }
        fun requesterOf(section: VideoSection) =
            if (section == entrySection) entryRequester else requesters.getValue(section)
        // Null with no actions and no stops, so up from the first section stays on the screen
        // instead of pointing at a requester attached to nothing.
        var lastFocusedAction by remember(hasHeroActions, spokenAccessibilityEnabled) {
            mutableStateOf(primaryRequester.takeIf { hasHeroActions })
        }
        val belowProgressError = sections.order.firstOrNull()?.let(::requesterOf)
        val belowActions = if (progressSyncError != null) progressRetryRequester else belowProgressError
        val upFromSections = when {
            progressSyncError != null -> progressRetryRequester
            hasHeroActions -> lastFocusedAction
            spokenAccessibilityEnabled -> heroInfoRequester
            else -> null
        }
        val onProgressRetryFocus = rememberRefocusAfterSwap(progressSyncError, spokenAccessibilityEnabled) {
            if (progressSyncError == null) lastFocusedAction?.requestFocusSafely()
        }
        DetailsScrollColumn(
            scrollState = rememberScrollState(),
            hero = {
                MovieDetailsHeader(
                    movie = movie,
                    actions = actions,
                    onPlay = onPlay,
                    playReturnRequester = playReturnRequester,
                    onPlayTrailer = onPlayTrailer,
                    spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                    heroInfoRequester = heroInfoRequester,
                    primaryRequester = primaryRequester,
                    heroTrailerReturnRequester = heroTrailerReturnRequester,
                    moreRequester = moreRequester,
                    downRequester = belowActions,
                    onActionFocused = { lastFocusedAction = it },
                    onOpenMoreMenu = onOpenMoreMenu,
                    onMoreAnchorPositioned = { moreAnchor = it },
                    mutationNotice = mutationNotice,
                    playbackNotice = playbackNotice,
                    progressSyncError = progressSyncError,
                    onRetryProgressSync = onRetryProgressSync,
                    retry = SectionFocus(
                        entry = progressRetryRequester,
                        up = lastFocusedAction,
                        down = belowProgressError,
                    ),
                    onProgressRetryFocusChanged = onProgressRetryFocus,
                )
            },
        ) {
            sections.Content(
                focus = VideoFocus(sections.order, upFromSections, requester = ::requesterOf),
                extrasReturnRequester = extrasReturnRequester,
                onPlayExtra = { video -> onPlayVideo(video, VideoLaunchSite.ExtrasRail) },
            )
        }
    }
}

private fun menuItem(
    label: String,
    action: () -> Unit,
    dismiss: () -> Unit,
): IglooMenuItem = IglooMenuItem(
    label = label,
    onSelect = {
        // Action before dismiss, load-bearing: onDismissMoreMenu skips its focus restore when an
        // action just opened the Playback Settings dialog, which it only sees if written first.
        action()
        dismiss()
    },
)

/** The Play button's approximate footprint, so focus taken while loading does not jump. */
private val PLAY_STUB_WIDTH = 120.dp

