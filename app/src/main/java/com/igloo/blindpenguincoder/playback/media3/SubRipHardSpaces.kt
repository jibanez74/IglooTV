@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser

/**
 * Some SubRip files spell a hard space as ASS does, `\h`, which Media3 shows as those two
 * characters. The server replaces it in the tracks it streams; direct play reads the file itself.
 */
internal class SubRipHardSpaceParserFactory(
    private val inner: SubtitleParser.Factory = DefaultSubtitleParserFactory(),
) : SubtitleParser.Factory by inner {
    override fun create(format: Format): SubtitleParser {
        val parser = inner.create(format)
        return if (format.sampleMimeType == MimeTypes.APPLICATION_SUBRIP) SubRipHardSpaceParser(parser) else parser
    }
}

private class SubRipHardSpaceParser(private val inner: SubtitleParser) : SubtitleParser by inner {
    override fun parse(
        data: ByteArray,
        offset: Int,
        length: Int,
        outputOptions: SubtitleParser.OutputOptions,
        output: Consumer<CuesWithTiming>,
    ) = inner.parse(withHardSpaces(data.copyOfRange(offset, offset + length)), 0, length, outputOptions, output)
}

/** Matroska text is UTF-8, where U+00A0 takes two bytes as `\h` does. */
private fun withHardSpaces(text: ByteArray): ByteArray {
    for (at in 0 until text.lastIndex) {
        if (text[at] == '\\'.code.toByte() && text[at + 1] == 'h'.code.toByte()) {
            text[at] = 0xC2.toByte()
            text[at + 1] = 0xA0.toByte()
        }
    }
    return text
}
