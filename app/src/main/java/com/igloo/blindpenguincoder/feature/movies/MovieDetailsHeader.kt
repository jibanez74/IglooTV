package com.igloo.blindpenguincoder.feature.movies

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequester.Companion.Cancel
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.overMedia
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.core.ui.IglooIconButton
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooNotice
import com.igloo.blindpenguincoder.core.ui.joinedLine
import com.igloo.blindpenguincoder.feature.shared.DetailsHeroInfo
import com.igloo.blindpenguincoder.feature.shared.DetailsProgressSyncRetry
import com.igloo.blindpenguincoder.feature.shared.HeroArtworkRow
import com.igloo.blindpenguincoder.feature.shared.HeroSingleActionRow
import com.igloo.blindpenguincoder.feature.shared.ResumeProgress

/** §11.4. The §3.2 over-media treatment is gated on [overMedia], like the home hero. */
@Composable
internal fun MovieDetailsHeader(
    movie: MovieDetailsUi,
    overMedia: Boolean,
    actions: MovieDetailsActions,
    onPlay: () -> Unit,
    playReturnRequester: FocusRequester,
    onPlayTrailer: (() -> Unit)?,
    spokenAccessibilityEnabled: Boolean,
    heroInfoRequester: FocusRequester,
    primaryRequester: FocusRequester,
    heroTrailerReturnRequester: FocusRequester,
    watchedRequester: FocusRequester,
    likeRequester: FocusRequester,
    moreRequester: FocusRequester,
    downRequester: FocusRequester?,
    onActionFocused: (FocusRequester) -> Unit,
    onOpenMoreMenu: () -> Unit,
    onMoreAnchorPositioned: (Rect) -> Unit,
    mutationNotice: String?,
    playbackNotice: String?,
    progressSyncError: String?,
    onRetryProgressSync: () -> Unit,
    progressRetryRequester: FocusRequester,
    progressRetryUpRequester: FocusRequester?,
    progressRetryDownRequester: FocusRequester?,
    onProgressRetryFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val actionUpRequester = if (spokenAccessibilityEnabled) heroInfoRequester else Cancel
    val hasActionRow = actions is MovieDetailsActions.Library || onPlayTrailer != null

    HeroArtworkRow(
        imageUrl = movie.posterUrl,
        aspect = IglooTheme.layout.posterAspect,
        radius = IglooTheme.radius.lg,
        fallbackIcon = IglooIcons.Movies,
        modifier = modifier,
    ) {
        DetailsHeroInfo(
            title = movie.title,
            tagline = movie.tagline,
            ratingBadge = movie.ratingBadge,
            chips = listOfNotNull(movie.certification) + movie.mediaBadges,
            plainLine = joinedLine(listOfNotNull(movie.runtimeText, movie.releaseDateText), " · "),
            metadataDescription = movie.metadataDescription,
            genresLine = movie.genresLine,
            readingStopDescription = movie.heroInfoDescription,
            overMedia = overMedia,
            readingStop = spokenAccessibilityEnabled,
            requester = heroInfoRequester,
            downRequester = if (hasActionRow) primaryRequester else downRequester ?: Cancel,
        )
        val actionRowModifier = Modifier.padding(top = IglooTheme.spacing.sm)
        when (actions) {
            is MovieDetailsActions.Library -> LibraryActionRow(
                movie = movie,
                overMedia = overMedia,
                actions = actions,
                onPlay = onPlay,
                playReturnRequester = playReturnRequester,
                playRequester = primaryRequester,
                watchedRequester = watchedRequester,
                likeRequester = likeRequester,
                moreRequester = moreRequester,
                upRequester = actionUpRequester,
                downRequester = downRequester,
                onActionFocused = onActionFocused,
                onOpenMoreMenu = onOpenMoreMenu,
                onMoreAnchorPositioned = onMoreAnchorPositioned,
                modifier = actionRowModifier,
            )

            // Composed only when TMDB lists a trailer (§11.4.2). "Play", not "Open": the
            // announced action has to say what pressing does (§12).
            is MovieDetailsActions.Theater -> if (onPlayTrailer != null) {
                HeroSingleActionRow(
                    text = "Play Trailer",
                    semanticLabel = "Play Trailer",
                    onClick = onPlayTrailer,
                    tag = "details_play_trailer",
                    requester = primaryRequester,
                    returnRequester = heroTrailerReturnRequester,
                    upRequester = actionUpRequester,
                    downRequester = downRequester,
                    onFocused = { onActionFocused(primaryRequester) },
                    modifier = actionRowModifier,
                )
            }
        }
        if (mutationNotice != null) {
            IglooNotice(
                text = mutationNotice,
                modifier = Modifier.testTag("details_mutation_notice"),
            )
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
            )
        }
    }
}

@Composable
private fun LibraryActionRow(
    movie: MovieDetailsUi,
    overMedia: Boolean,
    actions: MovieDetailsActions.Library,
    onPlay: () -> Unit,
    playReturnRequester: FocusRequester,
    playRequester: FocusRequester,
    watchedRequester: FocusRequester,
    likeRequester: FocusRequester,
    moreRequester: FocusRequester,
    upRequester: FocusRequester,
    downRequester: FocusRequester?,
    onActionFocused: (FocusRequester) -> Unit,
    onOpenMoreMenu: () -> Unit,
    onMoreAnchorPositioned: (Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    val watched = movie.watched == true
    val liked = movie.liked == true
    // Its POST toggles whatever the server holds, so without a known base state there is no
    // press to make (§11.4.1).
    val likeEnabled = movie.liked != null
    // Every edge is pinned: the shell is still composed under this overlay, so an unpinned edge
    // lets a spatial search land on a card the user cannot see.
    val rowFocus = Modifier.focusProperties {
        up = upRequester
        down = downRequester ?: Cancel
    }
    // `ring` and `primary` are the same value, so a resting Play outshines the focused sibling;
    // Play steps back while a sibling holds focus.
    var rowHasFocus by remember { mutableStateOf(false) }
    var playFocused by remember { mutableStateOf(false) }

    Row(
        modifier = modifier.onFocusChanged { rowHasFocus = it.hasFocus },
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
    ) {
        // One intrinsic-width column so a late progress response cannot resize the row; a fixed
        // width would drift under localisation.
        Column(modifier = Modifier.width(IntrinsicSize.Max)) {
            IglooButton(
                text = "Play",
                onClick = onPlay,
                icon = IglooIcons.Play,
                // The resume caption is plain text a TV screen reader can never reach, so Play
                // carries the resume point as state.
                semanticLabel = if (movie.progress != null) "Play" else "Play ${movie.title}",
                stateDescription = movie.progress?.resumeStateDescription,
                actionLabel = "Play",
                recessed = rowHasFocus && !playFocused,
                modifier = Modifier
                    .testTag("details_play")
                    .focusRequester(playRequester)
                    // The node the movie player restores focus to on close.
                    .focusRequester(playReturnRequester)
                    .fillMaxWidth()
                    .then(rowFocus)
                    .focusProperties { left = Cancel }
                    .onFocusChanged {
                        playFocused = it.isFocused
                        if (it.isFocused) onActionFocused(playRequester)
                    },
            )
            ResumeProgress(progress = movie.progress, overMedia = overMedia)
        }
        IglooButton(
            text = if (watched) "Watched" else "Watch",
            labelVariants = TOGGLE_WATCHED_LABELS,
            onClick = actions.onToggleWatched,
            variant = IglooButtonVariant.Ghost,
            icon = IglooIcons.Check,
            iconTint = if (watched) colors.primary else null,
            overMedia = overMedia,
            // "Watch" until watched: a constant "Watched" against "Not watched" read as a
            // contradiction under TalkBack. Null until the status lands: nothing unknown is said.
            stateDescription = movie.watched?.let { if (it) "Marked as watched" else "Not watched" },
            actionLabel = if (watched) "Remove from watched" else "Mark as watched",
            modifier = Modifier
                .testTag("details_watched")
                .focusRequester(watchedRequester)
                .then(rowFocus)
                // A disabled Like is not focusable, so Right is hand-wired past the hole to More.
                .focusProperties { right = if (likeEnabled) likeRequester else moreRequester }
                .onFocusChanged { if (it.isFocused) onActionFocused(watchedRequester) },
        )
        IglooButton(
            text = if (liked) "Liked" else "Like",
            labelVariants = TOGGLE_LIKE_LABELS,
            onClick = actions.onToggleLike,
            variant = IglooButtonVariant.Ghost,
            icon = if (liked) IglooIcons.HeartFilled else IglooIcons.Heart,
            iconTint = if (liked) colors.primary else null,
            overMedia = overMedia,
            semanticLabel = "Like",
            stateDescription = movie.liked?.let { if (it) "Liked" else "Not liked" },
            actionLabel = if (liked) "Remove like" else "Like this movie",
            enabled = likeEnabled,
            modifier = Modifier
                .testTag("details_like")
                .focusRequester(likeRequester)
                .then(rowFocus)
                .focusProperties { right = moreRequester }
                .onFocusChanged { if (it.isFocused) onActionFocused(likeRequester) },
        )
        IglooIconButton(
            icon = IglooIcons.MoreVertical,
            semanticLabel = "More options",
            onClick = onOpenMoreMenu,
            overMedia = overMedia,
            modifier = Modifier
                .testTag("details_more")
                .focusRequester(moreRequester)
                .then(rowFocus)
                .focusProperties { right = Cancel }
                .onGloballyPositioned { onMoreAnchorPositioned(it.boundsInRoot()) }
                .onFocusChanged { if (it.isFocused) onActionFocused(moreRequester) },
        )
    }
}

// The button reserves the wider label, so the flip is a repaint rather than a relayout.
private val TOGGLE_WATCHED_LABELS = listOf("Watch", "Watched")
private val TOGGLE_LIKE_LABELS = listOf("Like", "Liked")

