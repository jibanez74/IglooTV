package com.igloo.blindpenguincoder.feature.shared

import com.igloo.blindpenguincoder.core.ui.formatSpokenTime
import com.igloo.blindpenguincoder.core.ui.joinedLine

/**
 * [spokenInfo] is composed at mapping time so a list header can fold into the first row under it.
 */
data class TrackRowUi(
    val id: Long,
    val title: String,
    val subtitle: String?,
    val indexText: String?,
    val durationText: String,
    val durationSec: Double,
    /** Where More can go; null when the row already sits on that page or the wire has none. */
    val albumId: Long?,
    val musicianId: Long?,
    val spokenInfo: String,
    /**
     * Null on an album row, which sits under its cover, or where the wire has none (placeholder).
     */
    val coverUrl: String? = null,
)

/**
 * Exactly as the server orders the track list. No trimming: the server does none, and a header
 * that disagreed with the sort would appear twice, which crashes the list. SQLite's `UPPER` only
 * knows ASCII, while Kotlin's turns `ı` into `I`.
 */
fun letterBucket(title: String): String {
    val first = title.firstOrNull() ?: return "#"
    return if (first in 'A'..'Z' || first in 'a'..'z') first.uppercase() else "#"
}

fun spokenLetterHeader(letter: String): String =
    if (letter == "#") "Tracks starting with a number or symbol" else "Tracks starting with $letter"

fun trackSubtitle(artistName: String?, albumTitle: String?): String? =
    joinedLine(listOfNotNull(artistName, albumTitle), " · ")

/** Each part ends in a period so TalkBack pauses between them. */
fun trackSpokenInfo(
    prefix: String?,
    title: String,
    subtitle: String?,
    durationSec: Double,
): String = listOfNotNull(
    prefix,
    title,
    subtitle,
    durationSec.takeIf { it > 0 }?.let(::formatSpokenTime),
).joinToString(". ") + "."
