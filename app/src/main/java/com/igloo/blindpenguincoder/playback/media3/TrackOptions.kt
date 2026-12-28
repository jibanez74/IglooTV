package com.igloo.blindpenguincoder.playback.media3

import androidx.media3.common.C
import androidx.media3.common.Tracks
import com.igloo.blindpenguincoder.playback.model.PlayableAudioTrack
import com.igloo.blindpenguincoder.playback.model.PlayableSubtitleTrack
import com.igloo.blindpenguincoder.playback.model.TrackOption
import com.igloo.blindpenguincoder.playback.model.describeAudioTrack
import com.igloo.blindpenguincoder.playback.model.describeChannelLayout
import com.igloo.blindpenguincoder.playback.model.describeSubtitleTrack

// Option ids are "group:track" over the *global* group index.

internal fun audioTrackOptions(tracks: Tracks): List<TrackOption> =
    typeGroups(tracks, C.TRACK_TYPE_AUDIO).mapIndexed { ordinal, (groupIndex, group) ->
        val format = group.getTrackFormat(0)
        val channels = format.channelCount.takeIf { it > 0 }
            ?.let { describeChannelLayout(null, it.toLong()) }
        TrackOption(
            id = groupOptionId(groupIndex),
            label = describeAudioTrack(format.language, channels, ordinal),
            selected = group.isTrackSelected(0),
        )
    }

internal fun subtitleTrackOptions(tracks: Tracks): List<TrackOption> =
    typeGroups(tracks, C.TRACK_TYPE_TEXT).mapIndexed { ordinal, (groupIndex, group) ->
        val format = group.getTrackFormat(0)
        TrackOption(
            id = groupOptionId(groupIndex),
            label = describeSubtitleTrack(
                languageCode = format.language,
                title = format.label,
                forced = format.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
                isDefault = format.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0,
                ordinal = ordinal,
            ),
            selected = group.isTrackSelected(0),
        )
    }

/**
 * An HLS mux carries one audio track, so [Tracks] can't list the alternatives. `audio:<typeIndex>`
 * ids differ from "group:track" so the engine can tell a restart from an override.
 */
internal fun hlsAudioTrackOptions(
    tracks: List<PlayableAudioTrack>,
    selectedTypeIndex: Int?,
): List<TrackOption> =
    wireTrackOptions(tracks.map { it.label }, selectedTypeIndex, HLS_AUDIO_OPTION_PREFIX)

internal fun parseHlsAudioOptionId(optionId: String): Int? =
    parsePrefixedOrdinal(optionId, HLS_AUDIO_OPTION_PREFIX)

/**
 * HLS streams only the chosen subtitle; the wire list is never filtered (positions are
 * `trackIndex`).
 */
internal fun hlsSubtitleTrackOptions(
    wireTracks: List<PlayableSubtitleTrack>,
    chosenTypeIndex: Int?,
): List<TrackOption> =
    wireTrackOptions(wireTracks.map { it.label }, chosenTypeIndex, HLS_SUBTITLE_OPTION_PREFIX)

internal fun parseHlsSubtitleOptionId(optionId: String): Int? =
    parsePrefixedOrdinal(optionId, HLS_SUBTITLE_OPTION_PREFIX)

private fun wireTrackOptions(labels: List<String>, selectedIndex: Int?, prefix: String) =
    labels.mapIndexed { index, label ->
        TrackOption("$prefix$index", label, selected = index == selectedIndex)
    }

private fun parsePrefixedOrdinal(optionId: String, prefix: String): Int? =
    optionId.removePrefix(prefix).takeIf { it != optionId }?.toIntOrNull()

private const val HLS_AUDIO_OPTION_PREFIX = "audio:"
private const val HLS_SUBTITLE_OPTION_PREFIX = "sub:"

/**
 * A merged source prefixes format ids with its child's index; the session's media is child 0 and
 * its [ordinal]th subtitle stream follows.
 */
internal fun subtitleStreamOptionId(tracks: Tracks, ordinal: Int = 0): String? =
    typeGroups(tracks, C.TRACK_TYPE_TEXT)
        .firstOrNull { (_, group) -> group.getTrackFormat(0).id?.startsWith("${ordinal + 1}:") == true }
        ?.let { (groupIndex, _) -> groupOptionId(groupIndex) }

/** ffprobe's Nth stream of a type is the container's Nth track group of that type. */
internal fun trackOptionId(tracks: Tracks, trackType: Int, typeIndex: Int): String? =
    typeGroups(tracks, trackType).getOrNull(typeIndex)
        ?.let { (groupIndex, _) -> groupOptionId(groupIndex) }

internal fun resolveTrackOption(tracks: Tracks, optionId: String): Pair<Tracks.Group, Int>? {
    val (groupIndex, trackIndex) = parseTrackOptionId(optionId) ?: return null
    val group = tracks.groups.getOrNull(groupIndex) ?: return null
    return (group to trackIndex).takeIf { trackIndex < group.length }
}

internal fun typeIndexForOptionId(tracks: Tracks, trackType: Int, optionId: String): Int? {
    val (groupIndex, _) = parseTrackOptionId(optionId) ?: return null
    return typeGroups(tracks, trackType)
        .indexOfFirst { (index, _) -> index == groupIndex }
        .takeIf { it >= 0 }
}

internal fun parseTrackOptionId(id: String): Pair<Int, Int>? {
    val (group, track) = id.split(':').takeIf { it.size == 2 } ?: return null
    return (group.toIntOrNull() ?: return null) to (track.toIntOrNull() ?: return null)
}

private fun groupOptionId(groupIndex: Int): String = "$groupIndex:0"

private fun typeGroups(tracks: Tracks, trackType: Int): List<Pair<Int, Tracks.Group>> =
    tracks.groups.withIndex()
        .filter { (_, group) -> group.type == trackType && group.length > 0 }
        .map { (index, group) -> index to group }
