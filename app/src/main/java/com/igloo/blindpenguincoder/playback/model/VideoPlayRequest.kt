package com.igloo.blindpenguincoder.playback.model

import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.model.PrerollTrailer
import kotlinx.serialization.Serializable

/**
 * Track choices are type-relative indexes (Nth audio/subtitle stream in `stream_index` order): the
 * container's group order under Direct and the backend's `audio_track`/`trackIndex` ordinal for
 * HLS.
 */
@Serializable
data class VideoPlayRequest(
    val media: PlaybackMediaRef,
    val title: String,
    val posterUrl: String?,
    val mimeType: String,
    val mode: PlaybackMode,
    val videoCodec: String? = null,
    val audioTypeIndex: Int?,
    /** Null = subtitles off; the launching screen has already resolved the file's default. */
    val subtitleTypeIndex: Int?,
    val audioTracks: List<PlayableAudioTrack> = emptyList(),
    /**
     * Position is the backend's `trackIndex` ordinal; filtering would shift every URL after them.
     */
    val subtitleTracks: List<PlayableSubtitleTrack> = emptyList(),
    val resumeAtSec: Double?,
    val durationSec: Double?,
    val chapters: List<PlaybackChapter> = emptyList(),
    val episode: EpisodeContext? = null,
    val promptForResume: Boolean = true,
    /** A room fixes its stream on the server (mode, audio, start). */
    val watchRoomId: Long? = null,
    /** §11.8.3. Trailers still to play before this movie. */
    val preroll: List<PrerollTrailer> = emptyList(),
) {
    /** A saved position means the Resume prompt comes first, and resuming skips the trailers. */
    val prerollDue: Boolean
        get() = preroll.isNotEmpty() && resumeAtSec == null

    val resumePromptSec: Double?
        get() = resumeAtSec.takeIf { promptForResume }

    /** HLS sessions must name a concrete `audio_track` whenever the movie has audio. */
    val effectiveAudioTypeIndex: Int?
        get() = audioTypeIndex
            ?: audioTracks.indexOfFirst { it.isDefault }.takeIf { it >= 0 }
            ?: if (audioTracks.isNotEmpty()) 0 else null

    val selectedAudioTrack: PlayableAudioTrack?
        get() = effectiveAudioTypeIndex?.let(audioTracks::getOrNull)

    val subtitleIsBitmap: Boolean
        get() = subtitleTypeIndex?.let(subtitleTracks::getOrNull)?.isBitmap == true
}

@Serializable
data class EpisodeContext(
    val seasonNumber: Long,
    val upNext: UpNextEpisode? = null,
)

@Serializable
data class UpNextEpisode(
    val id: Long,
    val seasonNumber: Long,
    val episodeNumber: Long,
    val name: String,
    val stillUrl: String?,
    val resumable: Boolean,
)

@Serializable
data class PlayableAudioTrack(
    val label: String,
    val codec: String,
    val codecProfile: String? = null,
    val channels: Int? = null,
    val isDefault: Boolean = false,
)

@Serializable
data class PlayableSubtitleTrack(
    val label: String,
    /** A picture replaces the one before it; cues of text may overlap. */
    val isBitmap: Boolean = false,
)

/** Title travels raw: the "Chapter N" fallback is display logic. */
@Serializable
data class PlaybackChapter(
    val title: String,
    val startTimeSec: Double,
)
