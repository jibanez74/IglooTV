package com.igloo.blindpenguincoder.feature.shared

import com.igloo.blindpenguincoder.core.ui.countPhrase
import com.igloo.blindpenguincoder.core.ui.formatRemainingTime
import com.igloo.blindpenguincoder.core.ui.formatSpokenRemainingTime
import com.igloo.blindpenguincoder.core.ui.formatSpokenTimeThroughSeconds
import com.igloo.blindpenguincoder.core.ui.progressFraction
import com.igloo.blindpenguincoder.data.model.ExtraVideo
import com.igloo.blindpenguincoder.images.TmdbImageSize
import com.igloo.blindpenguincoder.images.tmdbImageUrl
import com.igloo.blindpenguincoder.images.youtubeThumbnailUrl
import java.util.Locale

data class CrewEntry(val job: String, val name: String)

data class CastMemberUi(
    val id: Long,
    val name: String,
    val character: String?,
    val photoUrl: String?,
    val episodeCountText: String? = null,
)

/** [key] is the YouTube video id the trailer player plays. */
data class ExtraVideoUi(
    val id: Long,
    val title: String,
    val typeLabel: String,
    val thumbnailUrl: String?,
    val key: String,
)

/**
 * [resumeStateDescription] rides Play's state: TV TalkBack never reaches the caption's plain text.
 */
data class ProgressUi(
    val fraction: Float,
    val remainingTimeLabel: String,
    val resumeStateDescription: String,
)

internal fun resumeProgressUi(progressSec: Double, durationSec: Double): ProgressUi = ProgressUi(
    fraction = progressFraction(progressSec, durationSec),
    remainingTimeLabel = formatRemainingTime(progressSec, durationSec),
    resumeStateDescription = "Resume from ${formatSpokenTimeThroughSeconds(progressSec)}; " +
        formatSpokenRemainingTime(progressSec, durationSec),
)

internal data class CastCredit(
    val id: Long,
    val name: String,
    val character: String,
    val profilePath: String?,
    val order: Long,
    val episodeCount: Long? = null,
)

internal data class VideoSource(
    val id: Long,
    val title: String,
    val type: String,
    val site: String,
    val key: String,
)

internal fun List<ExtraVideo>.toVideoSources(): List<VideoSource> =
    map { VideoSource(id = it.id, title = it.title, type = it.type, site = it.site, key = it.key) }

internal fun castMembers(cast: List<CastCredit>, apiBaseUrl: String): List<CastMemberUi> = cast
    .sortedBy { it.order }
    .take(CAST_LIMIT)
    .map {
        CastMemberUi(
            id = it.id,
            name = it.name,
            character = it.character.takeIf { character -> character.isNotBlank() },
            photoUrl = tmdbImageUrl(apiBaseUrl, TmdbImageSize.W185, it.profilePath),
            episodeCountText = it.episodeCount?.takeIf { count -> count > 0 }
                ?.let { count -> countPhrase(count, "episode") },
        )
    }

/**
 * YouTube only: the backend proxies no other site's thumbnails (web parity). The API's
 * `ORDER BY type, title` puts trailers last, so the rail re-sorts them first.
 */
internal fun youTubeExtraVideos(
    videos: List<VideoSource>,
    apiBaseUrl: String,
): List<ExtraVideoUi> = videos
    .filter { normalizedVideoValue(it.site) == "youtube" }
    .sortedWith(
        compareBy<VideoSource> { extraVideoSortRank(it.type) }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
    )
    .map {
        ExtraVideoUi(
            id = it.id,
            title = it.title,
            typeLabel = extraVideoTypeLabel(it.type),
            thumbnailUrl = youtubeThumbnailUrl(apiBaseUrl, it.key),
            key = it.key,
        )
    }

internal fun normalizedVideoValue(value: String): String =
    value.trim().lowercase(Locale.US).replace('-', '_')

private fun extraVideoSortRank(type: String): Int = when (normalizedVideoValue(type)) {
    "trailer" -> 0
    "special_feature" -> 1
    "other" -> 2
    else -> 3
}

/**
 * The DB allows only the three known values; anything else is TMDB's free-form type, which arrives
 * already titled, so nothing is lower-cased.
 */
private fun extraVideoTypeLabel(type: String): String = when (normalizedVideoValue(type)) {
    "trailer" -> "Trailer"
    "special_feature" -> "Special feature"
    "other" -> "Other"
    else -> type.trim()
        .split('_')
        .filter { it.isNotBlank() }
        .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase(Locale.US) } }
}

/**
 * "·" is a pause the eye takes and a symbol a screen reader stumbles over; each part sheds its
 * trailing period so the join doesn't double it.
 */
internal fun heroInfoDescription(
    title: String,
    tagline: String?,
    metadataDescription: String,
    genresLine: String?,
): String = listOfNotNull(
    title,
    tagline,
    metadataDescription.takeIf { it.isNotBlank() },
    genresLine?.replace(" · ", ", "),
).joinToString(". ") { it.trimEnd('.', ' ') }

/** Ten cast members: the same cap the web client's cast section uses. */
private const val CAST_LIMIT = 10
