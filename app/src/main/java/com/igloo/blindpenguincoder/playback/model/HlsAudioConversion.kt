package com.igloo.blindpenguincoder.playback.model

/** The server 400s a lone `audio_codec`/`audio_channels` half; `audioChannels` is a ceiling. */
enum class HlsAudioProfile(val audioCodec: String, val audioChannels: Int) {
    DolbyDigital("ac3", 6),
    DolbyDigitalPlus("eac3", 6),
}

/**
 * DTS and multichannel AAC arrive as 2.0 PCM on the target TV/eARC chain. Nothing else:
 * TrueHD/Atmos
 * pass through, and guessing at unknown AAC channels would reach the server's channel-metadata 422.
 */
fun isUnreliableHlsAudio(codec: String?, channels: Int?): Boolean {
    val name = codec?.let(::normalizedCodec) ?: return false
    return name == "dts" || (name == "aac" && channels != null && channels > 2)
}

fun hlsAudioConversionFor(track: PlayableAudioTrack?): HlsAudioProfile? {
    if (track == null || !isUnreliableHlsAudio(track.codec, track.channels)) return null
    return when (normalizedCodec(track.codec)) {
        "dts" -> HlsAudioProfile.DolbyDigitalPlus
        else -> HlsAudioProfile.DolbyDigital
    }
}
