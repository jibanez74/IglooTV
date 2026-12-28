@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SubRipHardSpacesTest {
    private class RecordingParserFactory : SubtitleParser.Factory, SubtitleParser {
        var text: String? = null

        override fun supportsFormat(format: Format): Boolean = true

        override fun getCueReplacementBehavior(format: Format): Int = cueReplacementBehavior

        override fun create(format: Format): SubtitleParser = this

        override fun getCueReplacementBehavior(): Int = Format.CUE_REPLACEMENT_BEHAVIOR_MERGE

        override fun parse(
            data: ByteArray,
            offset: Int,
            length: Int,
            outputOptions: SubtitleParser.OutputOptions,
            output: Consumer<CuesWithTiming>,
        ) {
            text = String(data, offset, length)
        }
    }

    private fun parsed(mimeType: String, data: ByteArray, offset: Int = 0, length: Int = data.size): String? {
        val inner = RecordingParserFactory()
        SubRipHardSpaceParserFactory(inner)
            .create(Format.Builder().setSampleMimeType(mimeType).build())
            .parse(data, offset, length, SubtitleParser.OutputOptions.allCues()) {}
        return inner.text
    }

    // Media3 hands over a window of a buffer it reuses.
    @Test
    fun everyHardSpaceInTheSampleIsReplacedAndTheBufferIsLeftAlone() {
        val buffer = """\h\hé\n\\h\h\h""".toByteArray()
        val before = buffer.copyOf()

        assertEquals(
            "\u00A0é\\n\\\u00A0\u00A0",
            parsed(MimeTypes.APPLICATION_SUBRIP, buffer, offset = 2, length = buffer.size - 4),
        )
        assertArrayEquals(before, buffer)
    }

    @Test
    fun otherFormatsKeepTheirText() {
        listOf(MimeTypes.TEXT_VTT, MimeTypes.TEXT_SSA).forEach { mimeType ->
            assertEquals(mimeType, """10\h000""", parsed(mimeType, """10\h000""".toByteArray()))
        }
    }
}
