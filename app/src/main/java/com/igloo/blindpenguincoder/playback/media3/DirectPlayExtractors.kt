@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser

/** Media3's own extractors, except that Matroska also gives the WebVTT tracks FFmpeg writes. */
internal class DirectPlayExtractorsFactory(
    private val subtitleParsers: SubtitleParser.Factory,
) : ExtractorsFactory {
    private val media3 = DefaultExtractorsFactory().setSubtitleParserFactory(subtitleParsers)

    override fun createExtractors(): Array<Extractor> = createExtractors(Uri.EMPTY, emptyMap())

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        media3.createExtractors(uri, responseHeaders)
            .map { if (it is MatroskaExtractor) WebVttMatroskaExtractor(WebmCueParserFactory(subtitleParsers)) else it }
            .toTypedArray()
}

/**
 * Media3 skips a track whose codec id is WebM's `D_WEBVTT/…`. ffprobe counts every one of them as a
 * subtitle, also the metadata kinds, so a skipped track also shifts the server's `trackIndex` of
 * the tracks after it.
 */
private class WebVttMatroskaExtractor(
    private val parsers: WebmCueParserFactory,
) : MatroskaExtractor(parsers) {
    override fun endMasterElement(id: Int) {
        if (id == ID_TRACK_ENTRY) {
            val track = getCurrentTrack(id)
            // Null in a broken file, which super refuses; Kotlin reads the field as never null.
            val codecId: String? = track.codecId
            if (codecId?.startsWith(WEBM_WEBVTT_PREFIX) == true) {
                track.codecId = MATROSKA_WEBVTT
                track.type = C.TRACK_TYPE_TEXT
                parsers.webmTrackIds += track.number.toString()
            }
        }
        super.endMasterElement(id)
    }

    private companion object {
        const val ID_TRACK_ENTRY = 0xAE
        const val WEBM_WEBVTT_PREFIX = "D_WEBVTT/"
        const val MATROSKA_WEBVTT = "S_TEXT/WEBVTT"
    }
}

private class WebmCueParserFactory(
    private val inner: SubtitleParser.Factory,
) : SubtitleParser.Factory by inner {
    val webmTrackIds = mutableSetOf<String>()

    override fun create(format: Format): SubtitleParser {
        val parser = inner.create(format)
        return if (format.id in webmTrackIds) WebmCueParser(parser) else parser
    }
}

private class WebmCueParser(private val webVtt: SubtitleParser) : SubtitleParser by webVtt {
    override fun parse(
        data: ByteArray,
        offset: Int,
        length: Int,
        outputOptions: SubtitleParser.OutputOptions,
        output: Consumer<CuesWithTiming>,
    ) {
        val cue = webmCueToWebVtt(String(data, offset, length, Charsets.UTF_8)) ?: return
        webVtt.parse(cue.toByteArray(), outputOptions, output)
    }
}

/**
 * A `D_WEBVTT` block is the cue's identifier, its settings and its text, one after the other, and
 * [sample] has them below the "WEBVTT", blank and timing lines Media3 puts there. The settings are
 * dropped, as they are for `S_TEXT/WEBVTT` tracks and in the server's SubRip. FFmpeg leaves a hard
 * space as ASS's `\h` in WebVTT it makes from SubRip or ASS, which the server replaces too.
 */
internal fun webmCueToWebVtt(sample: String): String? {
    val lines = sample.split("\n", limit = 6)
    val text = lines.getOrNull(5) ?: return null
    return (lines.take(3) + text.replace("\\h", "\u00A0")).joinToString("\n")
}
