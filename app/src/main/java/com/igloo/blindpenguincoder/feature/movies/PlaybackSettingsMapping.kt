package com.igloo.blindpenguincoder.feature.movies

import com.igloo.blindpenguincoder.data.model.AudioStream
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.model.Subtitle
import com.igloo.blindpenguincoder.playback.model.PlaybackGateResult
import com.igloo.blindpenguincoder.playback.model.audioCodecDisplayName
import com.igloo.blindpenguincoder.playback.model.describeAudioTrack
import com.igloo.blindpenguincoder.playback.model.describeChannelLayout
import com.igloo.blindpenguincoder.playback.model.describeSubtitleTrack
import com.igloo.blindpenguincoder.playback.model.evaluatePlaybackGate
import com.igloo.blindpenguincoder.playback.model.isUnreliableHlsAudio
import com.igloo.blindpenguincoder.playback.model.normalizedLanguageCode
import com.igloo.blindpenguincoder.playback.model.playbackModeLabel

/** §11.4.1, ported from the web client's `web/src/lib/playback.ts` so both use the same words. */

/** Session-only, never persisted. A null audio id means the file's default track. */
internal data class PlaybackSelection(
    val mode: PlaybackMode = PlaybackMode.Direct,
    val audioStreamId: Long? = null,
    val subtitle: SubtitleChoice = SubtitleChoice.Default,
)

internal sealed interface SubtitleChoice {
    data object Default : SubtitleChoice
    data object Off : SubtitleChoice
    data class Track(val streamId: Long) : SubtitleChoice
}

data class PlaybackModeOptionUi(val mode: PlaybackMode, val label: String)

/** A null [id] is the "Default"/"None" row; audio "Default" is inert, "None" a real choice. */
data class PlaybackTrackOptionUi(
    val id: Long?,
    val label: String,
)

/** The `selected*` fields are the effective choice, defaults resolved, and are what Play reads. */
data class PlaybackSettingsUi(
    val modes: List<PlaybackModeOptionUi>,
    val selectedMode: PlaybackMode,
    val audioTracks: List<PlaybackTrackOptionUi>,
    val selectedAudioId: Long?,
    val subtitleTracks: List<PlaybackTrackOptionUi>,
    val selectedSubtitleId: Long?,
    val explanation: String,
)

/**
 * Direct stays selectable even when it can't play here: offers may be filtered, a user's choice
 * never overridden. Unlike the web client any audio track works under Direct, as ExoPlayer
 * demuxes the container itself. Selections match by id, so a changed track list degrades to the
 * default.
 */
internal fun playbackSettingsUi(
    audioStreams: List<AudioStream>?,
    subtitles: List<Subtitle>?,
    selection: PlaybackSelection,
    videoCodec: String? = null,
    canPlayVideoMime: (mimeType: String) -> Boolean = { true },
    canPlayAudioMime: (mimeType: String, channels: Int?) -> Boolean = { _, _ -> true },
    /** A watch room's Direct is never adjusted: every member gets the same file. */
    adjustsDirectAudio: Boolean = true,
): PlaybackSettingsUi {
    val modes = PlaybackMode.entries
        .map { PlaybackModeOptionUi(it, playbackModeLabel(it)) }

    // `stream_index` order, as the play request uses: the "Track N" labels must match the
    // in-player menus even if the wire list arrives unsorted.
    val audio = audioStreams.orEmpty().sortedBy { it.streamIndex }
    val effectiveAudioIndex = audio.indexOfFirst { it.id == selection.audioStreamId }
        .takeIf { it >= 0 }
        ?: audio.indexOfFirst { it.isDefault }.takeIf { it >= 0 }
        ?: 0
    val effectiveAudio = audio.getOrNull(effectiveAudioIndex)
    val audioTracks = if (effectiveAudio == null) {
        listOf(PlaybackTrackOptionUi(id = null, label = AUDIO_DEFAULT_LABEL))
    } else {
        audio.mapIndexed { index, stream ->
            PlaybackTrackOptionUi(id = stream.id, label = audioTrackLabel(stream, index))
        }
    }

    val subtitleList = subtitles.orEmpty().sortedBy { it.streamIndex }
    val subtitleTracks = buildList {
        add(PlaybackTrackOptionUi(id = null, label = SUBTITLES_NONE_LABEL))
        subtitleList.forEachIndexed { index, subtitle ->
            add(PlaybackTrackOptionUi(id = subtitle.id, label = subtitleTrackLabel(subtitle, index)))
        }
    }
    val effectiveSubtitle = when (val choice = selection.subtitle) {
        SubtitleChoice.Off -> null
        SubtitleChoice.Default -> defaultSubtitle(subtitleList, effectiveAudio)
        is SubtitleChoice.Track -> subtitleList.firstOrNull { it.id == choice.streamId }
            ?: defaultSubtitle(subtitleList, effectiveAudio)
    }

    // The same check, in the same words, that will refuse Play.
    val directCaution = evaluatePlaybackGate(
        mode = selection.mode,
        videoCodec = videoCodec,
        audioCodec = effectiveAudio?.codec,
        audioCodecProfile = effectiveAudio?.codecProfile?.orNull(),
        audioChannels = effectiveAudio?.channels?.toInt(),
        audioLabel = effectiveAudio?.let { audioTrackLabel(it, effectiveAudioIndex) },
        canPlayVideoMime = canPlayVideoMime,
        canPlayAudioMime = { mime -> canPlayAudioMime(mime, effectiveAudio?.channels?.toInt()) },
    ) as? PlaybackGateResult.Blocked

    // The engine's Remux substitution predicate, announced so the switch never surprises.
    val conversionNote = effectiveAudio
        ?.takeIf {
            adjustsDirectAudio && selection.mode == PlaybackMode.Direct &&
                isUnreliableHlsAudio(it.codec, it.channels.toInt())
        }
        ?.let {
            " This track's ${audioCodecDisplayName(it.codec, it.codecProfile?.orNull())} audio " +
                "will be adjusted automatically for reliable playback."
        }
        .orEmpty()

    return PlaybackSettingsUi(
        modes = modes,
        selectedMode = selection.mode,
        audioTracks = audioTracks,
        selectedAudioId = effectiveAudio?.id,
        subtitleTracks = subtitleTracks,
        selectedSubtitleId = effectiveSubtitle?.id,
        explanation = playbackExplanation(
            mode = selection.mode,
            audioLabel = effectiveAudio?.let { audioTrackLabel(it, effectiveAudioIndex) },
            subtitleLabel = effectiveSubtitle?.let {
                subtitleTrackLabel(it, subtitleList.indexOf(it))
            },
        ) + conversionNote + directCaution?.let { " ${it.message}" }.orEmpty(),
    )
}

/**
 * A default-flagged track plays only when forced or in another language than [audio]: a default
 * English track on an English soundtrack is the rip's habit. An unknown language counts as other.
 */
internal fun defaultSubtitle(subtitles: List<Subtitle>, audio: AudioStream?): Subtitle? {
    val flagged = subtitles.firstOrNull { it.isDefault } ?: return null
    if (flagged.isForced) return flagged
    val subtitleLanguage = normalizedLanguageCode(flagged.language?.orNull())
    val audioLanguage = normalizedLanguageCode(audio?.language?.orNull())
    val sameLanguage = subtitleLanguage != null && subtitleLanguage == audioLanguage
    return flagged.takeUnless { sameLanguage }
}

/** TV-adapted from the web's `describePlaybackExperience`. */
internal fun playbackExplanation(
    mode: PlaybackMode,
    audioLabel: String?,
    subtitleLabel: String?,
): String = buildString {
    append(
        when (mode) {
            PlaybackMode.Direct ->
                "Your movie plays directly with no conversion — the best option when your " +
                    "file already matches what your TV can play."
            PlaybackMode.Remux ->
                "The picture stays the same; the soundtrack is adjusted so playback works " +
                    "reliably."
            else ->
                "Video is converted and streamed for smooth playback " +
                    "(${playbackModeLabel(mode)}). A steady internet connection helps."
        },
    )
    append(if (audioLabel != null) " You'll hear: $audioLabel." else " Default audio is used.")
    append(if (subtitleLabel != null) " Subtitles: $subtitleLabel." else " Subtitles are off.")
}

internal fun audioTrackLabel(stream: AudioStream, index: Int): String = describeAudioTrack(
    languageCode = stream.language?.orNull(),
    channels = describeChannelLayout(stream.channelLayout?.orNull(), stream.channels),
    ordinal = index,
)

internal fun subtitleTrackLabel(subtitle: Subtitle, index: Int): String = describeSubtitleTrack(
    languageCode = subtitle.language?.orNull(),
    title = subtitle.title?.orNull(),
    forced = subtitle.isForced,
    isDefault = subtitle.isDefault,
    ordinal = index,
)

internal const val AUDIO_DEFAULT_LABEL = "Default"
internal const val SUBTITLES_NONE_LABEL = "None"
