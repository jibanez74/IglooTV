package com.igloo.blindpenguincoder.playback.model

const val HLS_VIDEO_CODEC_HEVC = "hevc"

data class HevcDecoderInfo(
    /** Software HEVC cannot keep up with a 4K copy on a TV. */
    val hardware: Boolean,
    val main10: Boolean,
    val uhd: Boolean,
)

/**
 * Strict, unlike the Direct gate: the server then copies any HEVC source untouched, so a false
 * positive
 * is a stuttering or washed-out 4K HDR stream, while a false negative only keeps the H.264
 * transcode.
 */
fun canDeclareHevcCopy(decoders: List<HevcDecoderInfo>, displaySupportsHdr10: Boolean): Boolean =
    displaySupportsHdr10 && decoders.any { it.hardware && it.main10 && it.uhd }
