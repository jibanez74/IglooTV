package com.igloo.blindpenguincoder.feature.movies

import com.igloo.blindpenguincoder.data.model.AudioStream
import com.igloo.blindpenguincoder.data.model.MovieTechnicalDetailsData
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.model.VideoStream
import com.igloo.blindpenguincoder.playback.model.playbackModeLabel

/** §11.10.3. Tracks are positions in the movie's lists, as the server takes them. */
data class WatchRoomPresets(
    val mode: PlaybackMode,
    val audioTrack: Long,
    val subtitleTrack: Long?,
    val settingsLine: String,
)

/** Direct becomes Remux where the server refuses a direct room, as the web client does. */
internal fun watchRoomPresets(
    technical: MovieTechnicalDetailsData,
    settings: PlaybackSettingsUi,
): WatchRoomPresets {
    // Positions in stream_index order, which is what the server counts.
    val audio = technical.audioStreams.sortedBy { it.streamIndex }
    val subtitles = technical.subtitles.sortedBy { it.streamIndex }
    val audioIndex = typeIndexOf(settings.selectedAudioId, audio.map { it.id }) ?: 0
    val subtitleIndex = typeIndexOf(settings.selectedSubtitleId, subtitles.map { it.id })
    val mode = settings.selectedMode.takeUnless {
        it == PlaybackMode.Direct && !roomDirectAllowed(technical.movie.mimeType, technical.videoStreams, audio, audioIndex)
    } ?: PlaybackMode.Remux
    return WatchRoomPresets(
        mode = mode,
        audioTrack = audioIndex.toLong(),
        subtitleTrack = subtitleIndex?.toLong(),
        settingsLine = roomSettingsLine(
            mode = mode,
            audio = audio.getOrNull(audioIndex)?.let { audioTrackLabel(it, audioIndex) },
            subtitle = subtitleIndex?.let { subtitleTrackLabel(subtitles[it], it) },
        ),
    )
}

/**
 * §11.10.1. Direct is offered only where the server allows a direct room, with the first audio track.
 */
internal fun roomPlaybackSettings(
    technical: MovieTechnicalDetailsData,
    selection: PlaybackSelection,
): PlaybackSettingsUi {
    val audio = technical.audioStreams.sortedBy { it.streamIndex }
    val directAllowed =
        roomDirectAllowed(technical.movie.mimeType, technical.videoStreams, audio, audioIndex = 0)
    val settings = playbackSettingsUi(
        audioStreams = audio,
        subtitles = technical.subtitles,
        // The file may have been replaced since the room was made.
        selection = if (directAllowed || selection.mode != PlaybackMode.Direct) {
            selection
        } else {
            selection.copy(mode = PlaybackMode.Remux)
        },
        adjustsDirectAudio = false,
    )
    return settings.copy(modes = settings.modes.filter { it.mode != PlaybackMode.Direct || directAllowed })
}

/** Mirrors the server's direct-room rule (`watch_room_handler.go`) so it is never refused. */
internal fun roomDirectAllowed(
    mimeType: String,
    videoStreams: List<VideoStream>,
    orderedAudio: List<AudioStream>,
    audioIndex: Int,
): Boolean {
    if (audioIndex != 0 || mimeType != MP4_MIME_TYPE) return false
    if (!audioChoiceUnambiguous(orderedAudio)) return false
    if (orderedAudio.firstOrNull()?.codec?.normalized()?.let { it !in DIRECT_AUDIO_CODECS } == true) return false
    val video = primaryVideoStream(videoStreams) ?: return false
    return video.codec.normalized() in H264_CODECS &&
        (video.bitDepth?.orNull() ?: 0) <= MAX_DIRECT_BIT_DEPTH &&
        video.pixelFormat?.orNull()?.normalized()?.let { it.isEmpty() || it in DIRECT_PIXEL_FORMATS } != false &&
        video.codecProfile?.orNull()?.normalized()?.let { profile ->
            NON_BROWSER_PROFILE_MARKERS.none { it in profile }
        } != false &&
        video.fieldOrder?.orNull()?.normalized() !in INTERLACED_FIELD_ORDERS
}

internal fun roomSettingsLine(
    mode: PlaybackMode?,
    audio: String?,
    subtitle: String?,
    subtitlesOn: Boolean = subtitle != null,
): String =
    listOfNotNull(
        mode?.let(::playbackModeLabel),
        audio ?: AUDIO_DEFAULT_LABEL,
        subtitle?.let { "Subtitles: $it" } ?: if (subtitlesOn) "Subtitles on" else "Subtitles off",
    ).joinToString(" · ")

/** No default flags means the container's order decides. */
private fun audioChoiceUnambiguous(orderedAudio: List<AudioStream>): Boolean {
    if (orderedAudio.size <= 1) return true
    val defaults = orderedAudio.count { it.isDefault }
    return defaults == 0 || (defaults == 1 && orderedAudio.first().isDefault)
}

private fun String.normalized() = trim().lowercase()

private const val MP4_MIME_TYPE = "video/mp4"
private const val MAX_DIRECT_BIT_DEPTH = 8L
private val H264_CODECS = setOf("h264", "h.264", "avc", "avc1")
private val DIRECT_AUDIO_CODECS = setOf("", "aac", "mp3", "opus", "vorbis", "flac")
private val DIRECT_PIXEL_FORMATS = setOf("yuv420p", "yuvj420p", "nv12", "nv21")
private val NON_BROWSER_PROFILE_MARKERS = listOf("10", "4:2:2", "422", "4:4:4", "444")
private val INTERLACED_FIELD_ORDERS = setOf("tt", "bb", "tb", "bt")
