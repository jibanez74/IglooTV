package com.igloo.blindpenguincoder.feature.movies

import com.igloo.blindpenguincoder.core.ui.RatingBadgeSpec
import com.igloo.blindpenguincoder.core.ui.formatSpokenTime
import com.igloo.blindpenguincoder.core.ui.spoken
import com.igloo.blindpenguincoder.feature.shared.CrewEntry
import java.text.NumberFormat
import java.util.Locale

internal data class CrewCredit(
    val job: String,
    val department: String,
    val name: String,
)

/** Director(s) first, then up to three writing credits under their actual jobs (web parity). */
internal fun keyCrew(crew: List<CrewCredit>): List<CrewEntry> {
    val directors = crew
        .filter { it.job == "Director" }
        .map { CrewEntry(job = it.job, name = it.name) }
    val writers = crew
        .filter { it.department == "Writing" }
        .map { CrewEntry(job = it.job, name = it.name) }
        .distinct()
        .take(WRITER_LIMIT)
    return (directors + writers).distinct()
}

/** §11.4.1: one sentence, as eight consecutive two-character chip announcements would be noise. */
internal fun metadataDescription(
    ratingBadge: RatingBadgeSpec?,
    certification: String?,
    mediaBadges: List<String>,
    runtimeMinutes: Long?,
    releaseDateText: String?,
): String = listOfNotNull(
    ratingBadge?.spoken(),
    certification,
    *mediaBadges.map { spokenBadge(it) }.toTypedArray(),
    runtimeMinutes?.let { formatSpokenTime(it * 60.0) },
    releaseDateText?.let { "released $it" },
).joinToString(", ")

private fun spokenBadge(badge: String): String = when (badge) {
    "CC" -> "subtitles available"
    "5.1", "7.1" -> "$badge surround sound"
    "Surround" -> "surround sound"
    else -> badge
}

internal fun formatUsd(amount: Double): String =
    NumberFormat.getCurrencyInstance(Locale.US)
        .apply { maximumFractionDigits = 0 }
        .format(amount)

private const val WRITER_LIMIT = 3
