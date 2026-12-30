package com.igloo.blindpenguincoder.feature.movies

import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.map
import com.igloo.blindpenguincoder.data.model.AudioStream
import com.igloo.blindpenguincoder.data.model.Chapter
import com.igloo.blindpenguincoder.data.model.SqlNullFloat64
import com.igloo.blindpenguincoder.data.model.Subtitle
import com.igloo.blindpenguincoder.data.model.VideoStream
import com.igloo.blindpenguincoder.data.model.WatchProgress
import com.igloo.blindpenguincoder.data.repository.MovieRepository
import com.igloo.blindpenguincoder.data.repository.ShowRepository
import com.igloo.blindpenguincoder.playback.model.PlayableAudioTrack
import com.igloo.blindpenguincoder.playback.model.PlayableSubtitleTrack
import com.igloo.blindpenguincoder.playback.model.PlaybackChapter
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import com.igloo.blindpenguincoder.playback.progress.COMPLETION_RATIO
import com.igloo.blindpenguincoder.playback.progress.MIN_POSITION_SEC

/** Tracks resolve through [playbackSettingsUi], so what the dialog showed and what plays agree. */
internal fun buildVideoPlayRequest(
    media: PlaybackMediaRef,
    title: String,
    posterUrl: String?,
    mimeType: String,
    videoStreams: List<VideoStream>,
    audioStreams: List<AudioStream>,
    subtitles: List<Subtitle>,
    chapters: List<Chapter>,
    progress: WatchProgress?,
    fileDurationSec: Double?,
    selection: PlaybackSelection,
): VideoPlayRequest {
    val settings = playbackSettingsUi(
        audioStreams = audioStreams,
        subtitles = subtitles,
        selection = selection,
    )

    // `stream_index` is the one ordering every consumer shares; the wire lists may be unsorted.
    val orderedAudio = audioStreams.sortedBy { it.streamIndex }
    val orderedSubtitles = subtitles.sortedBy { it.streamIndex }

    return VideoPlayRequest(
        media = media,
        title = title,
        posterUrl = posterUrl,
        mimeType = mimeType,
        mode = settings.selectedMode,
        videoCodec = primaryVideoStream(videoStreams)?.codec,
        audioTypeIndex = typeIndexOf(settings.selectedAudioId, orderedAudio.map { it.id }),
        subtitleTypeIndex = typeIndexOf(settings.selectedSubtitleId, orderedSubtitles.map { it.id }),
        audioTracks = orderedAudio.mapIndexed { index, stream ->
            PlayableAudioTrack(
                label = audioTrackLabel(stream, index),
                codec = stream.codec,
                codecProfile = stream.codecProfile?.orNull(),
                channels = stream.channels.toInt(),
                isDefault = stream.isDefault,
            )
        },
        subtitleTracks = orderedSubtitles.mapIndexed { index, subtitle ->
            PlayableSubtitleTrack(label = subtitleTrackLabel(subtitle, index))
        },
        resumeAtSec = resumePositionSec(progress),
        durationSec = progress?.durationSec ?: fileDurationSec,
        // The player's chapter scan and "Chapter N" numbering assume ascending start times.
        chapters = chapters
            .sortedBy { it.startTime }
            .map { PlaybackChapter(title = it.title, startTimeSec = it.startTime.toDouble()) },
    )
}

/** For the file the server has now. A chosen track stays chosen if that file has it too. */
internal suspend fun VideoPlayRequest.rereadFile(
    movies: MovieRepository,
    shows: ShowRepository,
): ApiResult<VideoPlayRequest> = when (media) {
    is PlaybackMediaRef.Movie -> movies.movieTechnicalDetails(media.id).map {
        onFile(it.movie.mimeType, it.movie.duration, it.videoStreams, it.audioStreams, it.subtitles, it.chapters)
    }
    is PlaybackMediaRef.Episode -> shows.episodeTechnicalDetails(media.id).map {
        onFile(it.file.mimeType, it.file.duration, it.videoStreams, it.audioStreams, it.subtitles, it.chapters)
    }
}

private fun VideoPlayRequest.onFile(
    mimeType: String,
    duration: SqlNullFloat64?,
    videoStreams: List<VideoStream>,
    audioStreams: List<AudioStream>,
    subtitles: List<Subtitle>,
    chapters: List<Chapter>,
): VideoPlayRequest {
    val orderedAudio = audioStreams.sortedBy { it.streamIndex }
    val orderedSubtitles = subtitles.sortedBy { it.streamIndex }
    val audio = sameTrack(
        effectiveAudioTypeIndex,
        audioTracks.map { it.label },
        orderedAudio.mapIndexed { index, stream -> audioTrackLabel(stream, index) },
    )
    val subtitle = sameTrack(
        subtitleTypeIndex,
        subtitleTracks.map { it.label },
        orderedSubtitles.mapIndexed { index, track -> subtitleTrackLabel(track, index) },
    )
    return buildVideoPlayRequest(
        media = media,
        title = title,
        posterUrl = posterUrl,
        mimeType = mimeType,
        videoStreams = videoStreams,
        audioStreams = audioStreams,
        subtitles = subtitles,
        chapters = chapters,
        progress = null,
        fileDurationSec = duration?.orNull(),
        selection = PlaybackSelection(
            mode = mode,
            audioStreamId = audio?.let { orderedAudio[it].id },
            subtitle = when {
                subtitleTypeIndex == null -> SubtitleChoice.Off
                subtitle == null -> SubtitleChoice.Default
                else -> SubtitleChoice.Track(orderedSubtitles[subtitle].id)
            },
        ),
    ).copy(resumeAtSec = resumeAtSec, episode = episode, promptForResume = promptForResume)
}

/** Another file has other stream ids, so a track is known by its label, at its old place first. */
private fun sameTrack(index: Int?, before: List<String>, now: List<String>): Int? {
    val label = index?.let(before::getOrNull) ?: return null
    return if (now.getOrNull(index) == label) index else now.indexOf(label).takeIf { it >= 0 }
}

/**
 * Position among [orderedIds] in `stream_index` order, which survives demuxing: ExoPlayer exposes
 * the same streams as the Nth track group of the type.
 */
internal fun typeIndexOf(selectedId: Long?, orderedIds: List<Long>): Int? =
    selectedId?.let { orderedIds.indexOf(it) }?.takeIf { it >= 0 }

/** The widest video stream, so an embedded cover-art thumbnail never stands in for it. */
internal fun primaryVideoStream(videoStreams: List<VideoStream>): VideoStream? =
    videoStreams.maxByOrNull { it.width }

/** Null below [MIN_POSITION_SEC] or past [COMPLETION_RATIO], the progress writer's own bounds. */
internal fun resumePositionSec(progress: WatchProgress?): Double? =
    resumePositionSec(progress?.progressSec, progress?.durationSec)

internal fun resumePositionSec(progressSec: Double?, durationSec: Double?): Double? {
    if (progressSec == null || durationSec == null) return null
    if (!progressSec.isFinite() || !durationSec.isFinite()) return null
    if (progressSec < MIN_POSITION_SEC || durationSec <= 0) return null
    if (progressSec / durationSec >= COMPLETION_RATIO) return null
    return progressSec
}
