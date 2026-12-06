package com.igloo.blindpenguincoder.playback.model

import com.igloo.blindpenguincoder.data.model.PlaybackMode
import java.util.Locale

/**
 * Only Direct can be refused: Media3 plays an undecodable video track as a black screen, and can't
 * software-decode TrueHD/DTS without passthrough. [isUnreliableHlsAudio] tracks get Remux instead.
 */
sealed interface PlaybackGateResult {
    data object Proceed : PlaybackGateResult
    data class Blocked(val message: String) : PlaybackGateResult
}

fun evaluatePlaybackGate(
    request: VideoPlayRequest,
    canPlayVideoMime: (mimeType: String) -> Boolean,
    canPlayAudioMime: (mimeType: String, channels: Int?) -> Boolean,
    mode: PlaybackMode = request.mode,
    track: PlayableAudioTrack? = request.selectedAudioTrack,
): PlaybackGateResult = evaluatePlaybackGate(
    mode = mode,
    videoCodec = request.videoCodec,
    audioCodec = track?.codec,
    audioCodecProfile = track?.codecProfile,
    audioChannels = track?.channels,
    audioLabel = track?.label,
    canPlayVideoMime = canPlayVideoMime,
    canPlayAudioMime = { mime -> canPlayAudioMime(mime, track?.channels) },
)

fun evaluatePlaybackGate(
    mode: PlaybackMode,
    videoCodec: String?,
    audioCodec: String?,
    audioCodecProfile: String?,
    audioChannels: Int?,
    audioLabel: String?,
    canPlayVideoMime: (String) -> Boolean,
    canPlayAudioMime: (String) -> Boolean,
): PlaybackGateResult {
    if (mode != PlaybackMode.Direct) return PlaybackGateResult.Proceed
    // Unknown codecs proceed: the gate refuses only what it can prove unplayable.
    val videoMimeType = videoCodec?.let(::videoCodecToMimeType)
    if (videoMimeType != null && !canPlayVideoMime(videoMimeType)) {
        return PlaybackGateResult.Blocked(
            "This TV can't play this title's ${videoCodecDisplayName(videoCodec)} video — it " +
                "has no decoder for it. Switch Playback Settings to one of the converted " +
                "qualities.",
        )
    }
    if (isUnreliableHlsAudio(audioCodec, audioChannels)) return PlaybackGateResult.Proceed
    val mimeType = audioCodecToMimeType(audioCodec ?: return PlaybackGateResult.Proceed, audioCodecProfile)
        ?: return PlaybackGateResult.Proceed
    if (canPlayAudioMime(mimeType)) return PlaybackGateResult.Proceed
    val track = audioLabel?.let { " ($it)" }.orEmpty()
    return PlaybackGateResult.Blocked(
        "This TV can't play this title's ${audioCodecDisplayName(audioCodec, audioCodecProfile)} " +
            "audio track$track — it has no decoder for it and no compatible sound system is " +
            "connected. Try a different audio track, or switch Playback Settings to " +
            "\"${playbackModeLabel(PlaybackMode.Remux)}\".",
    )
}

internal fun normalizedCodec(codec: String): String = codec.trim().lowercase(Locale.US)

private class CodecNames(val mimeType: String, val displayName: String)

/**
 * The MS-MPEG-4 variants (old DivX 3 AVIs): Media3 extracts them, but no Android device decodes
 * them.
 */
private val VIDEO_CODECS = mapOf(
    "hevc" to CodecNames("video/hevc", "HEVC"),
    "vp9" to CodecNames("video/x-vnd.on2.vp9", "VP9"),
    "av1" to CodecNames("video/av01", "AV1"),
    "mpeg2video" to CodecNames("video/mpeg2", "MPEG-2"),
    "mpeg4" to CodecNames("video/mp4v-es", "MPEG-4 Part 2"),
    "msmpeg4v2" to CodecNames("video/mp42", "DivX 2 (MS-MPEG-4)"),
    "msmpeg4v3" to CodecNames("video/mp43", "DivX 3 (MS-MPEG-4)"),
    "vc1" to CodecNames("video/wvc1", "VC-1"),
)

internal fun videoCodecToMimeType(codec: String): String? =
    VIDEO_CODECS[normalizedCodec(codec)]?.mimeType

internal fun videoCodecDisplayName(codec: String): String {
    val name = normalizedCodec(codec)
    return VIDEO_CODECS[name]?.displayName ?: name.uppercase(Locale.US)
}

private fun audioCodecNames(codec: String, profile: String?): CodecNames? {
    val profileName = profile?.lowercase(Locale.US).orEmpty()
    return when (val name = normalizedCodec(codec)) {
        "truehd" -> CodecNames("audio/true-hd", "Dolby TrueHD")
        "ac3" -> CodecNames("audio/ac3", "Dolby Digital")
        "eac3" ->
            if (profileName.contains("joc") || profileName.contains("atmos")) {
                CodecNames("audio/eac3-joc", "Dolby Digital Plus with Atmos")
            } else {
                CodecNames("audio/eac3", "Dolby Digital Plus")
            }
        "dts" -> when {
            profileName.contains("dts:x") -> CodecNames("audio/vnd.dts.uhd;profile=p2", "DTS:X")
            profileName.contains("hd") -> CodecNames("audio/vnd.dts.hd", "DTS-HD")
            else -> CodecNames("audio/vnd.dts", "DTS")
        }
        "aac" -> CodecNames("audio/mp4a-latm", "AAC")
        "mp3" -> CodecNames("audio/mpeg", "MP3")
        "mp2" -> CodecNames("audio/mpeg-L2", "MP2")
        "flac" -> CodecNames("audio/flac", "FLAC")
        "opus" -> CodecNames("audio/opus", "OPUS")
        "vorbis" -> CodecNames("audio/vorbis", "VORBIS")
        else -> name.takeIf { it.startsWith("pcm_") }
            ?.let { CodecNames("audio/raw", it.uppercase(Locale.US)) }
    }
}

internal fun audioCodecToMimeType(codec: String, profile: String?): String? =
    audioCodecNames(codec, profile)?.mimeType

internal fun audioCodecDisplayName(codec: String, profile: String?): String =
    audioCodecNames(codec, profile)?.displayName ?: normalizedCodec(codec).uppercase(Locale.US)
