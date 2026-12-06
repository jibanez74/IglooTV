package com.igloo.blindpenguincoder.feature.shows

import com.igloo.blindpenguincoder.core.ui.RatingBadgeSpec
import com.igloo.blindpenguincoder.core.ui.countNoun
import com.igloo.blindpenguincoder.core.ui.formatCount
import com.igloo.blindpenguincoder.core.ui.formatEpisodeCode
import com.igloo.blindpenguincoder.core.ui.formatReleaseDate
import com.igloo.blindpenguincoder.core.ui.formatRemainingTime
import com.igloo.blindpenguincoder.core.ui.formatRuntime
import com.igloo.blindpenguincoder.core.ui.formatSpokenRemainingTime
import com.igloo.blindpenguincoder.core.ui.formatSpokenTime
import com.igloo.blindpenguincoder.core.ui.joinedLine
import com.igloo.blindpenguincoder.core.ui.progressFraction
import com.igloo.blindpenguincoder.core.ui.ratingBadgeSpecOrNull
import com.igloo.blindpenguincoder.core.ui.spoken
import com.igloo.blindpenguincoder.core.ui.spokenSeason
import com.igloo.blindpenguincoder.core.ui.yearOf
import com.igloo.blindpenguincoder.core.ui.yearText
import com.igloo.blindpenguincoder.data.model.ShowDetailsData
import com.igloo.blindpenguincoder.data.model.ShowEpisode
import com.igloo.blindpenguincoder.data.model.ShowSeasonSummary
import com.igloo.blindpenguincoder.data.model.SqlNullFloat64
import com.igloo.blindpenguincoder.feature.movies.resumePositionSec
import com.igloo.blindpenguincoder.feature.shared.CastCredit
import com.igloo.blindpenguincoder.feature.shared.CrewEntry
import com.igloo.blindpenguincoder.feature.shared.FactUi
import com.igloo.blindpenguincoder.feature.shared.castMembers
import com.igloo.blindpenguincoder.feature.shared.resumeProgressUi
import com.igloo.blindpenguincoder.feature.shared.toVideoSources
import com.igloo.blindpenguincoder.feature.shared.youTubeExtraVideos
import com.igloo.blindpenguincoder.images.TmdbImageSize
import com.igloo.blindpenguincoder.images.tmdbImageUrl
import com.igloo.blindpenguincoder.playback.model.languageDisplayName

// §11.4.3. Spoken forms spell out what a screen reader would stumble over ("S1 E3").

internal fun ShowDetailsData.toUi(apiBaseUrl: String): ShowDetailsUi {
    // Zero-guarded: the scraper writes TMDB's "no data" as a valid 0.
    val ratingBadge = ratingBadgeSpecOrNull(show.voteAverage.orNull())
    val certification = show.certification.orNullIfBlank()
    val status = show.status.orNullIfBlank()
    val numbered = seasons.numberedSeasons()
    val seasonCount = numbered.size.toLong()
    val episodeCount = numbered.sumOf { it.availableEpisodeCount }
    val tmdbSeasons = show.tmdbSeasonCount.orNull()?.takeIf { it > seasonCount }
    val tmdbEpisodes = show.tmdbEpisodeCount.orNull()?.takeIf { it > episodeCount }
    val firstYear = yearOf(show.firstAirDate.orNullIfBlank()) ?: yearText(show.premiereYear.orNull())
    val lastYear = yearOf(show.lastAirDate.orNullIfBlank())
    val years = when {
        firstYear == null -> null
        lastYear == null || lastYear == firstYear -> firstYear
        else -> "$firstYear–$lastYear"
    }
    val extentLine = joinedLine(
        listOfNotNull(
            seasonCount.takeIf { it > 0 }?.let { formatSeasonCount(it, tmdbSeasons) },
            episodeCount.takeIf { it > 0 }?.let { countLine(it, tmdbEpisodes, "Episode") },
            years,
        ),
        " · ",
    )
    val genresLine = joinedLine(genres.map { it.tag }, " · ")
    return ShowDetailsUi(
        id = show.id,
        title = show.name,
        tagline = show.tagline.orNullIfBlank(),
        backdropUrl = tmdbImageUrl(apiBaseUrl, TmdbImageSize.W1280, show.backdropPath.orNull()),
        posterUrl = tmdbImageUrl(apiBaseUrl, TmdbImageSize.W500, show.posterPath.orNull()),
        ratingBadge = ratingBadge,
        certification = certification,
        status = status,
        extentLine = extentLine,
        metadataDescription = showMetadataDescription(
            ratingBadge = ratingBadge,
            certification = certification,
            status = status,
            spokenSeasons = seasonCount.takeIf { it > 0 }
                ?.let { formatSpokenSeasonCount(it, tmdbSeasons) },
            spokenEpisodes = episodeCount.takeIf { it > 0 }
                ?.let { countLine(it, tmdbEpisodes, "episode") },
            spokenYears = years?.let { "aired " + it.replace("–", " to ") },
        ),
        genresLine = genresLine,
        overview = show.overview.orNullIfBlank(),
        seasons = seasons.map { it.toUi() },
        keyCrew = creators.map { CrewEntry(job = "Creator", name = it.name) }.distinct(),
        // Positional ids before the billing sort: one artist can hold several roles, and keys must
        // be unique.
        cast = castMembers(
            cast.mapIndexed { index, credit ->
                CastCredit(
                    id = index.toLong(),
                    name = credit.artistName,
                    character = credit.character,
                    profilePath = credit.artistProfile.orNull(),
                    order = credit.castOrder,
                    episodeCount = credit.episodeCount,
                )
            },
            apiBaseUrl,
        ),
        extraVideos = youTubeExtraVideos(extraVideos.toVideoSources(), apiBaseUrl),
        about = aboutFacts(),
    )
}

internal fun showMetadataDescription(
    ratingBadge: RatingBadgeSpec?,
    certification: String?,
    status: String?,
    spokenSeasons: String?,
    spokenEpisodes: String?,
    spokenYears: String?,
): String = listOfNotNull(
    ratingBadge?.spoken(),
    certification,
    status,
    spokenSeasons,
    spokenEpisodes,
    spokenYears,
).joinToString(", ")

// Specials (season 0) don't count, the way every catalogue counts.
internal fun List<ShowSeasonSummary>.numberedSeasons(): List<ShowSeasonSummary> =
    filter { it.seasonNumber > 0 }

internal fun formatSeasonCount(count: Long, ofTotal: Long? = null): String =
    countLine(count, ofTotal, "Season")

internal fun formatSpokenSeasonCount(count: Long, ofTotal: Long? = null): String =
    countLine(count, ofTotal, "season")

private fun countLine(count: Long, ofTotal: Long?, singular: String): String {
    val noun = countNoun(ofTotal ?: count, singular)
    return if (ofTotal != null) {
        "${formatCount(count)} of ${formatCount(ofTotal)} $noun"
    } else {
        "${formatCount(count)} $noun"
    }
}

internal fun seasonLabel(seasonNumber: Long): String =
    if (seasonNumber == 0L) "Specials" else "Season $seasonNumber"

private fun ShowSeasonSummary.toUi(): SeasonUi {
    val label = seasonLabel(seasonNumber)
    val count = formatCount(availableEpisodeCount)
    return SeasonUi(
        number = seasonNumber,
        label = label,
        chipText = "$label · $count",
        chipDescription = "$label, $count ${countNoun(availableEpisodeCount, "episode")}",
    )
}

private fun ShowDetailsData.aboutFacts(): List<FactUi> = listOfNotNull(
    show.originalName.orNullIfBlank()?.takeIf { it != show.name }
        ?.let { FactUi("Original name", it) },
    joinedLine(networks.map { it.name }, ", ")?.let {
        FactUi(if (networks.size == 1) "Network" else "Networks", it)
    },
    joinedLine(productionCompanies.map { it.name }, ", ")?.let { FactUi("Production", it) },
    show.status.orNullIfBlank()?.let { FactUi("Status", it) },
    show.type.orNullIfBlank()?.let { FactUi("Type", it) },
    languageDisplayName(show.language.orNullIfBlank())?.let { FactUi("Original language", it) },
    show.firstAirDate.orNullIfBlank()?.let(::formatReleaseDate)?.let { FactUi("First aired", it) },
    show.lastAirDate.orNullIfBlank()?.let(::formatReleaseDate)?.let { FactUi("Last aired", it) },
)

internal fun ShowEpisode.toUi(apiBaseUrl: String): EpisodeUi {
    val runtimeMinutes = tmdbRuntime.orNull()?.takeIf { it > 0 }
    val airDate = airDate.orNullIfBlank()?.let(::formatReleaseDate)
    val resume = resumeSpan()
    val overview = overview.orNullIfBlank()
    return EpisodeUi(
        id = id,
        title = "$episodeNumber. $name",
        stillUrl = tmdbImageUrl(apiBaseUrl, TmdbImageSize.W500, stillPath.orNull()),
        metaLine = joinedLine(
            listOfNotNull(
                runtimeMinutes?.let(::formatRuntime),
                airDate,
                resume?.let { formatRemainingTime(it.progressSec, it.durationSec) },
            ),
            " · ",
        ),
        overview = overview,
        watched = watched,
        progressFraction = resume?.let { progressFraction(it.progressSec, it.durationSec) },
        description = listOfNotNull(
            "Episode $episodeNumber, $name",
            joinedLine(
                listOfNotNull(
                    runtimeMinutes?.let { formatSpokenTime(it * 60.0) },
                    airDate?.let { "aired $it" },
                ),
                ", ",
            ),
            if (watched) {
                "Watched"
            } else {
                resume?.let { formatSpokenRemainingTime(it.progressSec, it.durationSec) }
            },
            overview,
        ).joinToString(". ") { it.trimEnd('.', ' ') },
    )
}

private class ResumeSpan(val progressSec: Double, val durationSec: Double)

// Web parity.
private fun ShowEpisode.resumeSpan(): ResumeSpan? {
    if (watched) return null
    val progress = progressSec.orNull() ?: return null
    val duration = durationSec.orNull() ?: return null
    return ResumeSpan(progress, duration).takeIf { resumePositionSec(progress, duration) != null }
}

internal fun ShowEpisode.isResumable(): Boolean = resumeSpan() != null

// Web parity: the server clears the position on watched, keeps it on unwatched.
internal fun ShowEpisode.markedWatched(watched: Boolean): ShowEpisode = copy(
    watched = watched,
    progressSec = if (watched) SqlNullFloat64(0.0, valid = false) else progressSec,
)

internal val EpisodeUi.watchedToggleLabel: String
    get() = if (watched) "Mark unwatched" else "Mark watched"

// Web parity. TalkBack is offered the verb alone, so "double-tap to" doesn't repeat the sentence.
internal fun seasonPlayTarget(seasonNumber: Long, episodes: List<ShowEpisode>): PlayTargetUi? {
    val resumable = episodes.firstOrNull { it.isResumable() }
    val target = resumable
        ?: episodes.firstOrNull { !it.watched }
        ?: episodes.firstOrNull()
        ?: return null
    val verb = if (resumable != null) "Resume" else "Play"
    return PlayTargetUi(
        episodeId = target.id,
        label = "$verb ${formatEpisodeCode(seasonNumber, target.episodeNumber)}",
        spokenLabel = "$verb ${spokenSeason(seasonNumber)}, episode ${target.episodeNumber}, ${target.name}",
        actionLabel = verb,
        progress = target.resumeSpan()?.let { resumeProgressUi(it.progressSec, it.durationSec) },
    )
}
