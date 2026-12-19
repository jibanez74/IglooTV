@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import android.content.Context
import android.media.MediaCodecList
import android.media.MediaFormat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.exoplayer.audio.AudioCapabilities

internal val videoPlaybackAudioAttributes: AudioAttributes = AudioAttributes.Builder()
    .setUsage(C.USAGE_MEDIA)
    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
    .build()

internal val musicPlaybackAudioAttributes: AudioAttributes = AudioAttributes.Builder()
    .setUsage(C.USAGE_MEDIA)
    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
    .build()

/** Pre-flight gate only: playback lets `DefaultAudioSink` negotiate passthrough itself. */
fun deviceCanPlayAudioMime(context: Context, mimeType: String, channelCount: Int?): Boolean {
    if (mimeType == "audio/raw") return true
    val channels = channelCount?.takeIf { it > 0 } ?: 6
    val format = Format.Builder()
        .setSampleMimeType(mimeType)
        .setChannelCount(channels)
        .setSampleRate(48_000)
        .build()
    val passthrough = AudioCapabilities
        .getCapabilities(context, videoPlaybackAudioAttributes, null, emptyList())
        .isPassthroughPlaybackSupported(format, videoPlaybackAudioAttributes)
    return passthrough || hasDecoder(mimeType, channels)
}

private fun hasDecoder(mimeType: String, channels: Int): Boolean {
    // MediaFormat wants the bare type; Media3's DTS:X constant carries a ;profile suffix.
    val bareMime = mimeType.substringBefore(';')
    val mediaFormat = MediaFormat.createAudioFormat(bareMime, 48_000, channels)
    return runCatching {
        MediaCodecList(MediaCodecList.ALL_CODECS).findDecoderForFormat(mediaFormat) != null
    }.getOrDefault(false)
}
