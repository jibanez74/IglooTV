package com.igloo.blindpenguincoder.feature.music

import com.igloo.blindpenguincoder.core.ui.countNoun
import com.igloo.blindpenguincoder.core.ui.formatTimecode
import com.igloo.blindpenguincoder.core.ui.hms
import com.igloo.blindpenguincoder.feature.shared.FactUi
import com.igloo.blindpenguincoder.feature.shared.TrackRowUi
import com.igloo.blindpenguincoder.feature.shared.trackSpokenInfo
import com.igloo.blindpenguincoder.playback.model.millisToSeconds

// Wire durations on the music routes are milliseconds.

// Web `formatDuration` parity.
internal fun formatAlbumDuration(ms: Long): String {
    val (hours, minutes, seconds) = hms(ms / 1000.0)
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m ${seconds}s"
}

// Web `formatTrackDuration` parity.
internal fun formatTrackDuration(ms: Long): String =
    if (ms > 0) formatTimecode(ms / 1000.0) else ""

// The contract requires a title but not a non-blank one.
internal const val UNTITLED_ALBUM = "Untitled album"
internal const val UNKNOWN_ARTIST = "Unknown artist"

// [durationMs] is the wire's milliseconds.
internal fun musicTrackRow(
    id: Long,
    title: String,
    subtitle: String?,
    durationMs: Long,
    albumId: Long?,
    musicianId: Long?,
    indexText: String? = null,
    spokenPrefix: String? = null,
    coverUrl: String? = null,
): TrackRowUi {
    val durationSec = millisToSeconds(durationMs)
    return TrackRowUi(
        id = id,
        title = title,
        subtitle = subtitle,
        indexText = indexText,
        durationText = formatTrackDuration(durationMs),
        durationSec = durationSec,
        albumId = albumId,
        musicianId = musicianId,
        spokenInfo = trackSpokenInfo(spokenPrefix, title, subtitle, durationSec),
        coverUrl = coverUrl,
    )
}

internal fun countLine(count: Long, singular: String): String = "$count ${countNoun(count, singular)}"

// §11.4.1
internal fun factsDescription(heading: String, facts: List<FactUi>): String =
    "$heading. " + facts.joinToString(". ") { "${it.label}: ${it.value}" } + "."
