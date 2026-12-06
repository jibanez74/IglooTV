package com.igloo.blindpenguincoder.feature.movies

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.feature.shared.AboutSection
import com.igloo.blindpenguincoder.feature.shared.CastSection
import com.igloo.blindpenguincoder.feature.shared.ExtraVideoUi
import com.igloo.blindpenguincoder.feature.shared.ExtraVideosSection
import com.igloo.blindpenguincoder.feature.shared.KeyCrewSection
import com.igloo.blindpenguincoder.feature.shared.OverviewSection

@Composable
internal fun MovieDetailsSections(
    movie: MovieDetailsUi,
    spokenAccessibilityEnabled: Boolean,
    overviewRequester: FocusRequester,
    keyCrewRequester: FocusRequester,
    castEntryRequester: FocusRequester,
    extrasEntryRequester: FocusRequester,
    extrasReturnRequester: FocusRequester,
    aboutRequester: FocusRequester,
    // Null on an in-theaters page with no trailer: no action row to go up to (§11.4.2).
    upFromSections: FocusRequester?,
    onPlayExtra: (ExtraVideoUi) -> Unit,
    /** Applied per section so the rails can bleed past it while the prose stays inside (§8.3). */
    contentInset: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val hasCast = movie.cast.isNotEmpty()
    val hasExtras = movie.extraVideos.isNotEmpty()
    val hasAbout = movie.about.isNotEmpty()

    val chain = listOfNotNull(
        overviewRequester.takeIf { spokenAccessibilityEnabled },
        keyCrewRequester.takeIf { spokenAccessibilityEnabled && movie.keyCrew.isNotEmpty() },
        castEntryRequester.takeIf { hasCast },
        extrasEntryRequester.takeIf { hasExtras },
        aboutRequester.takeIf { hasAbout },
    )
    fun above(requester: FocusRequester): FocusRequester? =
        chain.getOrNull(chain.indexOf(requester) - 1) ?: upFromSections
    fun below(requester: FocusRequester): FocusRequester? =
        chain.getOrNull(chain.indexOf(requester) + 1)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.lg),
    ) {
        OverviewSection(
            overview = movie.overview,
            readingStop = spokenAccessibilityEnabled,
            requester = overviewRequester,
            upRequester = above(overviewRequester),
            downRequester = below(overviewRequester),
            modifier = Modifier.padding(contentInset),
        )
        if (movie.keyCrew.isNotEmpty()) {
            KeyCrewSection(
                crew = movie.keyCrew,
                readingStop = spokenAccessibilityEnabled,
                requester = keyCrewRequester,
                upRequester = above(keyCrewRequester),
                downRequester = below(keyCrewRequester),
                modifier = Modifier.padding(contentInset),
            )
        }
        if (hasCast) {
            CastSection(
                cast = movie.cast,
                contentInset = contentInset,
                entryRequester = castEntryRequester,
                upRequester = above(castEntryRequester),
                downRequester = below(castEntryRequester),
            )
        }
        if (hasExtras) {
            ExtraVideosSection(
                videos = movie.extraVideos,
                contentInset = contentInset,
                entryRequester = extrasEntryRequester,
                // The cast rail's entry requester rides its last-focused card.
                upRequester = above(extrasEntryRequester),
                downRequester = below(extrasEntryRequester),
                returnRequester = extrasReturnRequester,
                onPlayExtra = onPlayExtra,
            )
        }
        if (hasAbout) {
            AboutSection(
                title = movie.title,
                facts = movie.about,
                modifier = Modifier.padding(contentInset),
                requester = aboutRequester,
                upRequester = above(aboutRequester),
            )
        }
    }
}
