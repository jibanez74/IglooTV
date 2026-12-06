package com.igloo.blindpenguincoder.feature.movies

import androidx.compose.foundation.layout.PaddingValues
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
import com.igloo.blindpenguincoder.feature.shared.DetailsHero
import com.igloo.blindpenguincoder.feature.shared.DetailsHeroSkeleton
import com.igloo.blindpenguincoder.feature.shared.DetailsScreenFrame
import com.igloo.blindpenguincoder.feature.shared.DetailsScrollColumn
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.ExtraVideoUi
import com.igloo.blindpenguincoder.feature.shared.MissingBackdrop
import com.igloo.blindpenguincoder.feature.shared.ResumeProgress
import com.igloo.blindpenguincoder.feature.shared.detailsSections
import com.igloo.blindpenguincoder.feature.shared.heroHeaderModifier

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
            if (moreMenuOpen && actions is MovieDetailsActions.Library && menuAnchor != null) {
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
            if (playbackSettingsOpen && actions is MovieDetailsActions.Library &&
                state is DetailsState.Loaded
            ) {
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
        DetailsContent(
            movie = movie,
            mutationNotice = mutationNotice,
            playbackNotice = playbackNotice,
            progressSyncError = progressSyncError,
            onRetryProgressSync = onRetryProgressSync,
            spokenAccessibilityEnabled = spokenAccessibilityEnabled,
            entryRequester = entryRequester,
            actions = actions,
            onPlay = onPlay,
            playReturnRequester = playReturnRequester,
            onPlayVideo = onPlayVideo,
            extrasReturnRequester = extrasReturnRequester,
            heroTrailerReturnRequester = heroTrailerReturnRequester,
            moreRequester = moreRequester,
            onOpenMoreMenu = onOpenMoreMenu,
            onMoreAnchorPositioned = { moreAnchor = it },
        )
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

@Composable
private fun DetailsContent(
    movie: MovieDetailsUi,
    mutationNotice: String?,
    playbackNotice: String?,
    progressSyncError: String?,
    onRetryProgressSync: () -> Unit,
    spokenAccessibilityEnabled: Boolean,
    entryRequester: FocusRequester,
    actions: MovieDetailsActions,
    onPlay: () -> Unit,
    playReturnRequester: FocusRequester,
    onPlayVideo: (ExtraVideoUi, VideoLaunchSite) -> Unit,
    extrasReturnRequester: FocusRequester,
    heroTrailerReturnRequester: FocusRequester,
    moreRequester: FocusRequester,
    onOpenMoreMenu: () -> Unit,
    onMoreAnchorPositioned: (Rect) -> Unit,
) {
    val layout = IglooTheme.layout
    // In-theaters has Play Trailer only while TMDB lists one (§11.4.2).
    val onPlayTrailer: (() -> Unit)? = movie.heroTrailer
        ?.takeIf { actions is MovieDetailsActions.Theater }
        ?.let { trailer -> { onPlayVideo(trailer, VideoLaunchSite.Hero) } }
    val hasHeroActions = actions is MovieDetailsActions.Library || onPlayTrailer != null

    // The vertical chain is hand-wired end to end: a spatial search would find the shell
    // composed underneath.
    val watchedRequester = remember { FocusRequester() }
    val likeRequester = remember { FocusRequester() }
    val heroInfoStop = remember { FocusRequester() }
    val primaryAction = remember { FocusRequester() }
    val overviewStop = remember { FocusRequester() }
    val keyCrewStop = remember { FocusRequester() }
    val castEntry = remember { FocusRequester() }
    val extrasEntry = remember { FocusRequester() }
    val about = remember { FocusRequester() }
    val progressRetryRequester = remember { FocusRequester() }
    val hasCast = movie.cast.isNotEmpty()
    val hasExtras = movie.extraVideos.isNotEmpty()
    val hasAbout = movie.about.isNotEmpty()
    val stops = spokenAccessibilityEnabled
    // Under a screen reader the summary stop owns the entry anchor (§11.4.1): Android hands
    // focus to it as the skeleton goes, and TalkBack for TV ignores a later move to Play.
    val heroInfoRequester = if (stops) entryRequester else heroInfoStop
    val primaryRequester = if (stops) primaryAction else entryRequester
    // With no action row and no reading stops the first section owns the anchor. On a prose-only
    // page it attaches to nothing, which is why the entry request is made safely.
    val sectionAnchor = entryRequester.takeIf { !hasHeroActions && !stops }
    val castEntryRequester = if (sectionAnchor != null && hasCast) sectionAnchor else castEntry
    val extrasEntryRequester =
        if (sectionAnchor != null && !hasCast && hasExtras) sectionAnchor else extrasEntry
    val aboutRequester =
        if (sectionAnchor != null && !hasCast && !hasExtras) sectionAnchor else about
    // Null with no actions and no stops, so up from the first section stays on the screen
    // instead of pointing at a requester attached to nothing.
    var lastFocusedAction by remember(hasHeroActions, stops) {
        mutableStateOf(primaryRequester.takeIf { hasHeroActions })
    }
    val belowProgressError = when {
        stops -> overviewStop
        hasCast -> castEntryRequester
        hasExtras -> extrasEntryRequester
        hasAbout -> aboutRequester
        else -> null
    }
    val belowActions = if (progressSyncError != null) {
        progressRetryRequester
    } else {
        belowProgressError
    }
    val upFromSections = when {
        progressSyncError != null -> progressRetryRequester
        hasHeroActions -> lastFocusedAction
        stops -> heroInfoRequester
        else -> null
    }
    val onProgressRetryFocus = rememberRefocusAfterSwap(progressSyncError, spokenAccessibilityEnabled) {
        if (progressSyncError == null) lastFocusedAction?.requestFocusSafely()
    }
    DetailsScrollColumn(
        scrollState = rememberScrollState(),
        hero = {
            DetailsHero(
                imageUrl = movie.backdropUrl,
                backdropTag = "details_backdrop",
                missingBackdrop = MissingBackdrop.Poster(movie.posterUrl),
            ) { overMedia ->
                MovieDetailsHeader(
                    movie = movie,
                    overMedia = overMedia,
                    actions = actions,
                    onPlay = onPlay,
                    playReturnRequester = playReturnRequester,
                    onPlayTrailer = onPlayTrailer,
                    spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                    heroInfoRequester = heroInfoRequester,
                    primaryRequester = primaryRequester,
                    heroTrailerReturnRequester = heroTrailerReturnRequester,
                    watchedRequester = watchedRequester,
                    likeRequester = likeRequester,
                    moreRequester = moreRequester,
                    downRequester = belowActions,
                    onActionFocused = { lastFocusedAction = it },
                    onOpenMoreMenu = onOpenMoreMenu,
                    onMoreAnchorPositioned = onMoreAnchorPositioned,
                    mutationNotice = mutationNotice,
                    playbackNotice = playbackNotice,
                    progressSyncError = progressSyncError,
                    onRetryProgressSync = onRetryProgressSync,
                    progressRetryRequester = progressRetryRequester,
                    progressRetryUpRequester = lastFocusedAction,
                    progressRetryDownRequester = belowProgressError,
                    onProgressRetryFocusChanged = onProgressRetryFocus,
                    modifier = Modifier.heroHeaderModifier(this),
                )
            }
        },
    ) {
        MovieDetailsSections(
            movie = movie,
            spokenAccessibilityEnabled = spokenAccessibilityEnabled,
            overviewRequester = overviewStop,
            keyCrewRequester = keyCrewStop,
            castEntryRequester = castEntryRequester,
            extrasEntryRequester = extrasEntryRequester,
            extrasReturnRequester = extrasReturnRequester,
            aboutRequester = aboutRequester,
            upFromSections = upFromSections,
            onPlayExtra = { video -> onPlayVideo(video, VideoLaunchSite.ExtrasRail) },
            // Handed down, not applied: the rails carry it as scroll padding so their cards run
            // off the panel's edge (§8.3).
            contentInset = PaddingValues(horizontal = layout.safeAreaHorizontal),
            modifier = Modifier.detailsSections(),
        )
    }
}

/** The Play button's approximate footprint, so focus taken while loading does not jump. */
private val PLAY_STUB_WIDTH = 120.dp

