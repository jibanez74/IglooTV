package com.igloo.blindpenguincoder.feature.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooNotice

// §12: HeroInfo, Overview and Key Crew are focus targets only while a screen reader runs.
internal enum class VideoSection {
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

internal class SectionFocus(
    val entry: FocusRequester,
    val up: FocusRequester?,
    val down: FocusRequester?,
    val modifier: Modifier = Modifier,
)

/** Hand-wired end to end: spatial search could land on the shell underneath the overlay. */
internal class VideoFocus(
    private val order: List<VideoSection>,
    private val aboveFirst: FocusRequester? = null,
    private val modifier: (VideoSection) -> Modifier = { Modifier },
    private val requester: (VideoSection) -> FocusRequester,
) {
    operator fun get(section: VideoSection): SectionFocus {
        val index = order.indexOf(section)
        return SectionFocus(
            entry = requester(section),
            up = order.getOrNull(index - 1)?.let(requester) ?: aboveFirst,
            down = if (index < 0) null else order.getOrNull(index + 1)?.let(requester),
            modifier = modifier(section),
        )
    }
}

internal class VideoSections(
    private val title: String,
    private val overview: String?,
    private val keyCrew: List<CrewEntry>,
    private val cast: List<CastMemberUi>,
    private val extraVideos: List<ExtraVideoUi>,
    private val about: List<FactUi>,
    private val readingStops: Boolean,
    seasonCount: Int = 0,
) {
    val order = buildList {
        if (readingStops) add(VideoSection.Overview)
        if (seasonCount >= 2) add(VideoSection.Seasons)
        if (seasonCount > 0) add(VideoSection.Episodes)
        if (readingStops && keyCrew.isNotEmpty()) add(VideoSection.KeyCrew)
        if (cast.isNotEmpty()) add(VideoSection.Cast)
        if (extraVideos.isNotEmpty()) add(VideoSection.Extras)
        if (about.isNotEmpty()) add(VideoSection.About)
    }

    @Composable
    fun Content(
        focus: VideoFocus,
        extrasReturnRequester: FocusRequester? = null,
        onPlayExtra: ((ExtraVideoUi) -> Unit)? = null,
        seasons: @Composable (PaddingValues) -> Unit = {},
    ) {
        // Applied per section so the rails bleed past the gutter while prose stays inside (§8.3).
        val inset = PaddingValues(horizontal = IglooTheme.layout.safeAreaHorizontal)
        Column(
            modifier = Modifier.detailsSections(),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.lg),
        ) {
            OverviewSection(overview, readingStops, focus[VideoSection.Overview], inset)
            seasons(inset)
            if (keyCrew.isNotEmpty()) {
                KeyCrewSection(keyCrew, readingStops, focus[VideoSection.KeyCrew], inset)
            }
            if (cast.isNotEmpty()) CastSection(cast, inset, focus[VideoSection.Cast])
            if (extraVideos.isNotEmpty()) {
                ExtraVideosSection(
                    videos = extraVideos,
                    contentInset = inset,
                    focus = focus[VideoSection.Extras],
                    returnRequester = extrasReturnRequester,
                    onPlayExtra = onPlayExtra,
                )
            }
            if (about.isNotEmpty()) AboutSection(title, about, focus[VideoSection.About], inset)
        }
    }
}

/** Movie and show actions differ, but both sit above the same playback notices and retry. */
@Composable
internal fun VideoDetailsHero(
    backdropUrl: String?,
    posterUrl: String?,
    fallbackIcon: ImageVector,
    playbackNotice: String?,
    progressSyncError: String?,
    onRetryProgressSync: () -> Unit,
    retry: SectionFocus,
    onProgressRetryFocusChanged: (Boolean) -> Unit,
    header: @Composable (overMedia: Boolean) -> Unit,
) {
    DetailsHero(
        imageUrl = backdropUrl,
        backdropTag = "details_backdrop",
        missingBackdrop = MissingBackdrop.Poster(posterUrl),
    ) { overMedia ->
        HeroArtworkRow(
            imageUrl = posterUrl,
            aspect = IglooTheme.layout.posterAspect,
            radius = IglooTheme.radius.lg,
            fallbackIcon = fallbackIcon,
            modifier = Modifier.heroHeaderModifier(this),
        ) {
            header(overMedia)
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
                    requester = retry.entry,
                    upRequester = retry.up,
                    downRequester = retry.down,
                    onFocusChanged = onProgressRetryFocusChanged,
                    modifier = retry.modifier,
                )
            }
        }
    }
}
